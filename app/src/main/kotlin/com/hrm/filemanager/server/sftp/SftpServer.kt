package com.hrm.filemanager.server.sftp

import org.apache.sshd.common.NamedFactory
import org.apache.sshd.common.cipher.BuiltinCiphers
import org.apache.sshd.common.file.FileSystemFactory
import org.apache.sshd.common.io.nio2.Nio2ServiceFactoryFactory
import org.apache.sshd.common.kex.BuiltinDHFactories
import org.apache.sshd.common.keyprovider.KeyPairProvider
import org.apache.sshd.common.mac.BuiltinMacs
import org.apache.sshd.common.session.Session
import org.apache.sshd.common.session.SessionContext
import org.apache.sshd.common.session.SessionHeartbeatController.HeartbeatType
import org.apache.sshd.common.session.SessionListener
import org.apache.sshd.common.signature.BuiltinSignatures
import org.apache.sshd.common.util.io.PathUtils
import org.apache.sshd.common.util.security.SecurityUtils
import org.apache.sshd.common.CommonModuleProperties
import org.apache.sshd.core.CoreModuleProperties
import org.apache.sshd.common.global.KeepAliveHandler
import org.apache.sshd.server.ServerBuilder
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.auth.password.UserAuthPasswordFactory
import org.apache.sshd.server.auth.pubkey.UserAuthPublicKeyFactory
import org.apache.sshd.server.channel.ChannelSession
import org.apache.sshd.server.command.Command
import org.apache.sshd.server.forward.RejectAllForwardingFilter
import org.apache.sshd.server.global.NoMoreSessionsHandler
import org.apache.sshd.server.session.ServerSession
import org.apache.sshd.server.session.ServerUserAuthServiceFactory
import org.apache.sshd.server.session.ServerConnectionServiceFactory
import org.apache.sshd.sftp.SftpModuleProperties
import org.apache.sshd.sftp.server.SftpFileSystemAccessor
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketAddress
import java.nio.file.FileSystem
import java.nio.file.Path
import java.nio.file.Paths
import java.security.KeyPair
import java.time.Duration

/**
 * Shares the storage volumes over SFTP and nothing else: no shell, no commands, no port forwarding.
 *
 * Plain JVM code without Android classes, so the tests run it for real.
 *
 * @param acceptsOn whether to serve a connection that arrived at this address of the phone
 * @param onChanged called with every file or folder that a computer wrote, moved or deleted
 * @param onConnected called with the number of signed-in connections whenever it changes
 */
class SftpServer(
    private val port: Int,
    private val hostKey: KeyPair,
    @Volatile var settings: SftpSettings,
    volumes: List<SftpVolume>,
    private val acceptsOn: (InetAddress) -> Boolean = { true },
    private val onChanged: (Path) -> Unit = {},
    private val onConnected: (Int) -> Unit = {}
) {
    private val files = PhoneFileSystemProvider { settings.readOnly }.also { it.volumes = volumes }
    private val gate = SftpGate({ settings.readOnly }) { path -> files.realOrNull(path)?.let(onChanged) }
    private val guard = LoginGuard()
    private var sshd: SshServer? = null

    /** The port in use; differs from the requested one only if that was 0. */
    val boundPort: Int get() = sshd?.port ?: 0

    var volumes: List<SftpVolume>
        get() = files.volumes
        set(value) {
            files.volumes = value
        }

    fun start() {
        val server = SshServer.setUpDefaultServer()
        server.port = port
        server.ioServiceFactoryFactory = Nio2ServiceFactoryFactory()
        server.keyPairProvider = KeyPairProvider.wrap(hostKey)

        server.keyExchangeFactories = NamedFactory.setUpTransformedFactories(true, KEY_EXCHANGES, ServerBuilder.DH2KEX)
        server.signatureFactories = NamedFactory.setUpBuiltinFactories(true, SIGNATURES)
        server.cipherFactories = NamedFactory.setUpBuiltinFactories(true, CIPHERS)
        server.macFactories = NamedFactory.setUpBuiltinFactories(true, MACS)

        server.serviceFactories = listOf(ServerUserAuthServiceFactory.INSTANCE, ServerConnectionServiceFactory.INSTANCE)
        server.userAuthFactories = listOf(UserAuthPublicKeyFactory.INSTANCE, UserAuthPasswordFactory.INSTANCE)
        server.setPasswordAuthenticator(::checkPassword)
        server.setPublickeyAuthenticator { user, key, _ -> user == USER && settings.keys.any { it == key } }

        server.fileSystemFactory = object : FileSystemFactory {
            override fun getUserHomeDir(session: SessionContext?): Path? = null
            override fun createFileSystem(session: SessionContext?): FileSystem = files.fileSystem
        }
        server.subsystemFactories = listOf(object : SftpSubsystemFactory() {
            override fun createSubsystem(channel: ChannelSession): Command =
                PhoneSftpSubsystem(channel, this, files) { settings.readOnly }.also { it.addSftpEventListener(gate) }
        }.apply { errorStatusDataHandler = SftpErrors })
        server.shellFactory = null
        server.commandFactory = null
        server.agentFactory = null
        server.forwardingFilter = RejectAllForwardingFilter.INSTANCE
        server.channelFactories = listOf(org.apache.sshd.server.channel.ChannelSessionFactory.INSTANCE)
        server.globalRequestHandlers = listOf(KeepAliveHandler.INSTANCE, NoMoreSessionsHandler.INSTANCE)

        setLimits(server)
        server.addSessionListener(Connections(server))
        sshd = server
        server.start()
    }

    fun stop() {
        sshd?.stop(true)
        sshd = null
    }

    /** For a changed password: whoever knew the old one has to sign in again. */
    fun disconnectAll() {
        sshd?.activeSessions?.forEach { it.close(true) }
    }

    private fun setLimits(server: SshServer) {
        CoreModuleProperties.SERVER_IDENTIFICATION.set(server, "HRM")
        CoreModuleProperties.TCP_NODELAY.set(server, true)
        CoreModuleProperties.NIO2_READ_BUFFER_SIZE.set(server, 64 * 1024)
        CoreModuleProperties.WINDOW_SIZE.set(server, 4L * 1024 * 1024)

        CoreModuleProperties.MAX_AUTH_REQUESTS.set(server, 10)
        CoreModuleProperties.MAX_CONCURRENT_SESSIONS.set(server, 30)
        CoreModuleProperties.MAX_CONCURRENT_CHANNELS.set(server, 10)
        CoreModuleProperties.AUTH_TIMEOUT.set(server, Duration.ofMinutes(2)) // time to type the password
        CoreModuleProperties.IDLE_TIMEOUT.set(server, Duration.ofHours(4))
        // Finds computers that went to sleep or left the network, long before the idle time is over.
        CommonModuleProperties.SESSION_HEARTBEAT_TYPE.set(server, HeartbeatType.IGNORE)
        CommonModuleProperties.SESSION_HEARTBEAT_INTERVAL.set(server, Duration.ofMinutes(1))

        SftpModuleProperties.SFTP_VERSION.set(server, 3) // the version that all clients use
        SftpModuleProperties.MAX_OPEN_HANDLES_PER_SESSION.set(server, 512)
        SftpModuleProperties.MAX_READDATA_PACKET_LENGTH.set(server, 255 * 1024)
        SftpModuleProperties.MAX_READDIR_DATA_SIZE.set(server, 64 * 1024)
        SftpModuleProperties.CLIENT_EXTENSIONS.set(server, "")
        SftpModuleProperties.ACL_SUPPORTED_MASK.set(server, "")
        SftpModuleProperties.OPENSSH_EXTENSIONS.set(server, SftpGate.EXTENSIONS.entries.joinToString(",") { "${it.key}=${it.value}" })
        // Forcing every file to the disk makes copying many small files several times slower.
        server.properties[SftpFileSystemAccessor.PROP_AUTO_SYNC_FILE_ON_CLOSE] = false
    }

    private fun checkPassword(user: String, password: String, session: ServerSession): Boolean {
        val address = session.clientAddress.host()
        if (guard.isBlocked(address)) return false
        // Both checks always run, so the time does not tell which one failed.
        val right = settings.isPassword(password) and (user == USER)
        if (right) guard.succeeded(address) else guard.failed(address)
        return right
    }

    private inner class Connections(private val server: SshServer) : SessionListener {
        private val signedIn = mutableSetOf<Session>()

        override fun sessionCreated(session: Session) {
            val address = session.ioSession.remoteAddress.host()
            val waiting = server.activeSessions.filter { it !== session && !it.isAuthenticated }
            val fromSame = waiting.count { it.ioSession.remoteAddress.host() == address }
            if (waiting.size >= MAX_WAITING || fromSame >= MAX_WAITING_PER_ADDRESS ||
                !acceptsOn(session.ioSession.localAddress.host())
            ) {
                session.close(true)
            }
        }

        override fun sessionEvent(session: Session, event: SessionListener.Event) {
            if (event == SessionListener.Event.Authenticated) report { signedIn.add(session) }
        }

        override fun sessionClosed(session: Session) = report { signedIn.remove(session) }

        /** Several connections can end at once; the lock makes sure that the last number reported is the right one. */
        private fun report(change: () -> Boolean) = synchronized(signedIn) {
            if (change()) onConnected(signedIn.size)
        }
    }

    companion object {
        const val USER = "hrm"
        const val DEFAULT_PORT = 8022
        private const val MAX_WAITING = 40
        private const val MAX_WAITING_PER_ADDRESS = 10

        private val KEY_EXCHANGES = listOf(
            BuiltinDHFactories.curve25519, BuiltinDHFactories.curve25519_libssh,
            BuiltinDHFactories.ecdhp256, BuiltinDHFactories.ecdhp384, BuiltinDHFactories.ecdhp521,
            BuiltinDHFactories.dhg16_512, BuiltinDHFactories.dhg14_256
        )
        private val SIGNATURES = listOf(
            BuiltinSignatures.ed25519,
            BuiltinSignatures.nistp256, BuiltinSignatures.nistp384, BuiltinSignatures.nistp521,
            BuiltinSignatures.rsaSHA512, BuiltinSignatures.rsaSHA256
        )

        // No ChaCha20: OpenSSH would choose it, and it runs in plain Java here while AES uses the processor's own instructions.
        private val CIPHERS = listOf(
            BuiltinCiphers.aes128gcm, BuiltinCiphers.aes256gcm,
            BuiltinCiphers.aes128ctr, BuiltinCiphers.aes192ctr, BuiltinCiphers.aes256ctr
        )
        private val MACS = listOf(
            BuiltinMacs.hmacsha256etm, BuiltinMacs.hmacsha512etm, BuiltinMacs.hmacsha256, BuiltinMacs.hmacsha512
        )

        init {
            prepareLibrary()
        }

        /** Must run before any other use of the SSH library. */
        internal fun prepareLibrary() {
            // Android has a cut-down BouncyCastle that the library would try to use and fail with.
            System.setProperty(
                SecurityUtils.SECURITY_PROVIDER_REGISTRARS,
                "org.apache.sshd.common.util.security.eddsa.EdDSASecurityProviderRegistrar"
            )
            // Android has no home folder, and the library fails without one.
            PathUtils.setUserHomeFolderResolver { Paths.get("/") }
        }

        private fun SocketAddress?.host(): InetAddress = (this as InetSocketAddress).address
    }
}

/** Slows down guessing: after a few wrong passwords an address has to wait, longer every time. */
internal class LoginGuard(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {

    private class Record(var failures: Int, var blockedUntil: Long)

    private val records = object : LinkedHashMap<InetAddress, Record>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<InetAddress, Record>) = size > 1000
    }

    @Synchronized
    fun isBlocked(address: InetAddress): Boolean = records[address]?.let { now() < it.blockedUntil } ?: false

    @Synchronized
    fun failed(address: InetAddress) {
        val record = records.getOrPut(address) { Record(0, 0) }
        record.failures++
        val wait = if (record.failures <= FREE_TRIES) 0 else 1000L shl (record.failures - FREE_TRIES - 1).coerceAtMost(9)
        record.blockedUntil = now() + wait.coerceAtMost(MAX_WAIT_MS)
    }

    @Synchronized
    fun succeeded(address: InetAddress) {
        records.remove(address)
    }

    companion object {
        const val FREE_TRIES = 4
        const val MAX_WAIT_MS = 5 * 60_000L
    }
}
