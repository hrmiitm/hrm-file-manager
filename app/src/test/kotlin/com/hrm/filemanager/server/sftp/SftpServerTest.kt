package com.hrm.filemanager.server.sftp

import org.apache.sshd.client.SshClient
import org.apache.sshd.client.channel.ClientChannelEvent
import org.apache.sshd.client.config.hosts.HostConfigEntryResolver
import org.apache.sshd.client.keyverifier.ServerKeyVerifier
import org.apache.sshd.client.session.ClientSession
import org.apache.sshd.common.config.keys.PublicKeyEntry
import org.apache.sshd.common.keyprovider.KeyIdentityProvider
import org.apache.sshd.common.util.buffer.Buffer
import org.apache.sshd.common.util.buffer.ByteArrayBuffer
import org.apache.sshd.common.util.net.SshdSocketAddress
import org.apache.sshd.core.CoreModuleProperties
import org.apache.sshd.sftp.client.RawSftpClient
import org.apache.sshd.sftp.client.SftpClient
import org.apache.sshd.sftp.client.SftpClient.OpenMode
import org.apache.sshd.sftp.client.SftpClientFactory
import org.apache.sshd.sftp.common.SftpConstants
import org.apache.sshd.sftp.common.SftpException
import org.junit.After
import org.junit.AfterClass
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.InetAddress
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.random.Random

/** Runs the server for real and talks to it with an SFTP client over a socket. */
class SftpServerTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var phone: File
    private lateinit var card: File
    private lateinit var server: SftpServer
    private val changed = CopyOnWriteArrayList<String>()
    private val sessions = mutableListOf<ClientSession>()

    @Before
    fun setUp() {
        phone = temp.newFolder("phone").canonicalFile
        card = temp.newFolder("card").canonicalFile
        server = SftpServer(
            port = 0,
            hostKey = hostKey,
            settings = SftpSettings(PASSWORD),
            volumes = listOf(SftpVolume("Internal storage", phone), SftpVolume("SD card", card)),
            onChanged = { changed += it.fileName.toString() }
        ).apply { start() }
    }

    @After
    fun tearDown() {
        sessions.forEach { it.close(true) }
        server.stop()
    }

    private fun session(user: String = "hrm", login: ClientSession.() -> Unit): ClientSession =
        client.connect(user, "127.0.0.1", server.boundPort).verify(TIMEOUT).session.also {
            sessions += it
            it.login()
            it.auth().verify(TIMEOUT)
        }

    private fun connect(): SftpClient =
        SftpClientFactory.instance().createSftpClient(session { addPasswordIdentity(PASSWORD) })

    private fun SftpClient.names(path: String) = readDir(path).map { it.filename }.filter { it != "." && it != ".." }.sorted()

    private fun SftpClient.put(path: String, content: ByteArray) = write(path).use { it.write(content) }

    private fun status(action: () -> Unit): Int = assertThrows(SftpException::class.java) { action() }.status

    /** Sends an extension request as is; returns the reply. */
    private fun SftpClient.extension(name: String, fill: Buffer.() -> Unit): Buffer {
        val raw = this as RawSftpClient
        val request = ByteArrayBuffer().apply {
            putString(name)
            fill()
        }
        return raw.receive(raw.send(SftpConstants.SSH_FXP_EXTENDED, request), TIMEOUT)
    }

    private fun Buffer.statusCode(): Int {
        getInt() // length
        assertEquals(SftpConstants.SSH_FXP_STATUS, uByte)
        getInt() // id
        return getInt()
    }

    @Test
    fun showsTheVolumesAndKeepsClientsInside() {
        File(temp.root, "secret.txt").writeText("secret")
        Files.createSymbolicLink(File(phone, "out").toPath(), temp.root.toPath())
        Files.createSymbolicLink(File(phone, "file").toPath(), File(temp.root, "secret.txt").toPath())
        File(phone, "Music").mkdir()
        connect().use { sftp ->
            assertEquals("/", sftp.canonicalPath("."))
            assertEquals(listOf("Internal storage", "SD card"), sftp.names("/"))
            assertEquals(listOf("Internal storage", "SD card"), sftp.names("/Internal storage/../../.."))
            assertEquals("links are hidden", listOf("Music"), sftp.names("/Internal storage"))
            for (path in listOf(
                "/etc/passwd", "/secret.txt", "/Internal storage/../secret.txt", "/Internal storage/../../secret.txt",
                "/Internal storage/out/secret.txt", "/Internal storage/file", File(temp.root, "secret.txt").path
            )) {
                assertEquals(path, SftpConstants.SSH_FX_NO_SUCH_FILE, status { sftp.read(path).use { it.read() } })
                assertEquals(path, SftpConstants.SSH_FX_NO_SUCH_FILE, status { sftp.stat(path) })
            }
            assertEquals(SftpConstants.SSH_FX_NO_SUCH_FILE, status { sftp.remove("/Internal storage/out/secret.txt") })
            assertEquals(SftpConstants.SSH_FX_OP_UNSUPPORTED, status { sftp.symLink("/Internal storage/l", "/etc") })
            assertEquals(SftpConstants.SSH_FX_PERMISSION_DENIED, status { sftp.mkdir("/new") })
            assertEquals(SftpConstants.SSH_FX_PERMISSION_DENIED, status { sftp.rename("/SD card", "/other") })
            assertEquals(SftpConstants.SSH_FX_PERMISSION_DENIED, status { sftp.rmdir("/SD card") })
        }
        assertEquals("secret", File(temp.root, "secret.txt").readText())
    }

    @Test
    fun copiesFilesBothWaysAndKeepsTheirDate() {
        val content = Random(1).nextBytes(3_000_000)
        connect().use { sftp ->
            sftp.mkdir("/SD card/Ünï 日本 😀")
            val path = "/SD card/Ünï 日本 😀/ä 1.bin.part"
            sftp.put(path, content)
            sftp.setStat(path, SftpClient.Attributes().perms(384).accessTime(1_000_000_000L).modifyTime(1_000_000_000L))
            sftp.rename(path, path.removeSuffix(".part"))
            val file = File(card, "Ünï 日本 😀/ä 1.bin")
            assertArrayEquals(content, file.readBytes())
            assertEquals(1_000_000_000_000L, file.lastModified())
            assertArrayEquals(content, sftp.read(path.removeSuffix(".part")).use { it.readBytes() })
            assertEquals(FileTime.fromMillis(1_000_000_000_000L), sftp.stat(path.removeSuffix(".part")).modifyTime)

            // KDE sends this before the file exists when it moves something to another volume.
            sftp.setStat("/SD card/later.txt", SftpClient.Attributes().perms(384))

            sftp.remove(path.removeSuffix(".part"))
            sftp.rmdir("/SD card/Ünï 日本 😀")
        }
        assertEquals(emptyList<String>(), card.list()!!.toList())
        assertTrue(changed.containsAll(listOf("ä 1.bin.part", "ä 1.bin")))
    }

    @Test
    fun readsAndWritesAnywhereInFilesOver4GB() {
        val offset = 5L shl 30
        RandomAccessFile(File(phone, "film.mkv"), "rw").use {
            it.setLength(offset + 1000)
            it.seek(offset)
            it.write("scene".toByteArray())
        }
        connect().use { sftp ->
            assertEquals(offset + 1000, sftp.stat("/Internal storage/film.mkv").size)
            sftp.open("/Internal storage/film.mkv", OpenMode.Read, OpenMode.Write).use { handle ->
                val part = ByteArray(5)
                assertEquals(5, sftp.read(handle, offset, part))
                assertEquals("scene", String(part))
                sftp.write(handle, offset + 995, "enden".toByteArray(), 0, 5) // also resumes at the end
            }
        }
        assertEquals(offset + 1000, File(phone, "film.mkv").length())
    }

    @Test
    fun renamingNeverReplacesAFileUnlessAskedTo() {
        File(phone, "old.txt").writeText("old")
        File(phone, "new.txt").writeText("new")
        File(phone, "full/inside").mkdirs()
        connect().use { sftp ->
            assertEquals(SftpConstants.SSH_FX_FAILURE, status { sftp.rename("/Internal storage/new.txt", "/Internal storage/old.txt") })
            assertEquals("old", File(phone, "old.txt").readText())

            fun replace(from: String, to: String) = sftp.extension("posix-rename@openssh.com") {
                putString("/Internal storage/$from")
                putString(to)
            }.statusCode()
            assertEquals(SftpConstants.SSH_FX_FAILURE, replace("new.txt", "/Internal storage/full"))
            assertEquals("another volume", SftpConstants.SSH_FX_OP_UNSUPPORTED, replace("new.txt", "/SD card/new.txt"))
            assertEquals(SftpConstants.SSH_FX_OK, replace("new.txt", "/Internal storage/old.txt"))
        }
        assertEquals("new", File(phone, "old.txt").readText())
        assertEquals(setOf("old.txt", "full"), phone.list()!!.toSet())
    }

    @Test
    fun readOnlyModeRefusesEveryChange() {
        File(phone, "a.txt").writeText("text")
        File(phone, "dir").mkdir()
        val a = "/Internal storage/a.txt"
        connect().use { sftp ->
            val open = sftp.open(a, OpenMode.Write)
            server.settings = server.settings.copy(readOnly = true) // also stops files that are already open
            val denied = SftpConstants.SSH_FX_PERMISSION_DENIED
            assertEquals(denied, status { sftp.write(open, 0, ByteArray(4), 0, 4) })
            for (mode in listOf(OpenMode.Write, OpenMode.Append, OpenMode.Truncate, OpenMode.Create)) {
                assertEquals("$mode", denied, status { sftp.open(a, OpenMode.Read, mode) })
            }
            assertEquals(denied, status { sftp.open("/Internal storage/new", OpenMode.Write, OpenMode.Create) })
            assertEquals(denied, status { sftp.remove(a) })
            assertEquals(denied, status { sftp.rmdir("/Internal storage/dir") })
            assertEquals(denied, status { sftp.mkdir("/Internal storage/new") })
            assertEquals(denied, status { sftp.rename(a, "/Internal storage/b.txt") })
            assertEquals(denied, status { sftp.setStat(a, SftpClient.Attributes().size(0)) })
            assertEquals(denied, status { sftp.setStat(open, SftpClient.Attributes().size(0)) })
            assertEquals(denied, sftp.extension("posix-rename@openssh.com") { putString(a); putString("$a.b") }.statusCode())
            for (name in listOf("hardlink@openssh.com", "copy-file", "copy-data", "lsetstat@openssh.com")) {
                val code = sftp.extension(name) { putString(a); putString("/Internal storage/b.txt"); putByte(1) }.statusCode()
                assertEquals(name, SftpConstants.SSH_FX_OP_UNSUPPORTED, code)
            }
            assertEquals("text", sftp.read(a).use { String(it.readBytes()) })
        }
        assertEquals("text", File(phone, "a.txt").readText())
        assertEquals(setOf("a.txt", "dir"), phone.list()!!.toSet())
    }

    @Test
    fun listsAFolderWithThousandsOfFilesQuickly() {
        repeat(5000) { File(phone, "IMG_$it.jpg").createNewFile() }
        connect().use { sftp ->
            val start = System.nanoTime()
            assertEquals(5000, sftp.names("/Internal storage").size)
            val ms = (System.nanoTime() - start) / 1_000_000
            assertTrue("took $ms ms", ms < 3000)
        }
    }

    @Test
    fun acceptsOnlyTheRightPasswordAndSlowsDownGuessing() {
        fun tryPassword(password: String, user: String = "hrm") = try {
            session(user) { addPasswordIdentity(password) }.close(true)
            true
        } catch (_: IOException) {
            false
        }
        assertTrue(tryPassword(PASSWORD))
        assertTrue("dashes and capitals do not matter", tryPassword("ABCD efgh jkmn"))
        assertFalse(tryPassword(PASSWORD, user = "root"))
        repeat(4) { assertFalse(tryPassword("wrong")) }
        assertFalse("has to wait now", tryPassword(PASSWORD))
    }

    @Test
    fun waitingTimeGrowsAndEnds() {
        var now = 0L
        val guard = LoginGuard { now }
        val address = InetAddress.getByName("192.168.1.5")
        val waits = List(20) {
            guard.failed(address)
            val start = now
            while (guard.isBlocked(address)) now += 1000
            now - start
        }
        assertEquals(listOf(0L, 0L, 0L, 0L, 1000L, 2000L, 4000L), waits.take(7))
        assertEquals(LoginGuard.MAX_WAIT_MS, waits.last())
        guard.failed(address)
        assertFalse(guard.isBlocked(InetAddress.getByName("192.168.1.6")))
    }

    @Test
    fun publicKeysWorkAndOnlyTheListedOnes() {
        val known = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val other = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val ed25519 = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl test"
        server.settings = server.settings.copy(authorizedKeys = "$ed25519\n\n${PublicKeyEntry.toString(known.public)} me@pc\n")
        assertEquals(2, server.settings.keys.size)
        assertTrue(session { addPublicKeyIdentity(known) }.isAuthenticated)
        assertThrows(IOException::class.java) { session { addPublicKeyIdentity(other) } }
        for (bad in listOf("hello", "ssh-ed25519 AAAA", "ssh-rsa !!!", "$ed25519\nnonsense")) {
            assertThrows(bad, IllegalArgumentException::class.java) { SftpSettings.parseKeys(bad) }
        }
    }

    @Test
    fun offersNothingButFiles() {
        val session = session { addPasswordIdentity(PASSWORD) }
        CoreModuleProperties.REQUEST_EXEC_REPLY.set(session, true)
        CoreModuleProperties.REQUEST_SHELL_REPLY.set(session, true)
        for (channel in listOf(session.createExecChannel("id"), session.createShellChannel())) {
            channel.open().verify(TIMEOUT)
            val events = channel.waitFor(setOf(ClientChannelEvent.CLOSED), TIMEOUT)
            assertTrue("$events", ClientChannelEvent.CLOSED in events)
            assertEquals("must not have run", null, channel.exitStatus)
        }
        assertThrows(IOException::class.java) {
            session.createDirectTcpipChannel(SshdSocketAddress("127.0.0.1", 0), SshdSocketAddress("127.0.0.1", server.boundPort))
                .open().verify(TIMEOUT)
        }
        assertThrows(IOException::class.java) {
            session.startRemotePortForwarding(SshdSocketAddress("127.0.0.1", 0), SshdSocketAddress("127.0.0.1", server.boundPort))
        }
    }

    @Test
    fun newPasswordEndsOldConnections() {
        val session = session { addPasswordIdentity(PASSWORD) }
        server.settings = server.settings.copy(password = SftpSettings.newPassword())
        server.disconnectAll()
        session.waitFor(setOf(ClientSession.ClientSessionEvent.CLOSED), TIMEOUT)
        assertFalse(session.isOpen)
        assertThrows(IOException::class.java) { connect() }
    }

    @Test
    fun reportsTheFreeSpaceAndChangesFileSizes() {
        File(phone, "a.txt").writeText("text")
        connect().use { sftp ->
            fun freeSpace(path: String) = sftp.extension("statvfs@openssh.com") { putString(path) }
            for (path in listOf("/", "/Internal storage", "/Internal storage/a.txt")) {
                val reply = freeSpace(path)
                reply.getInt() // length
                assertEquals(path, SftpConstants.SSH_FXP_EXTENDED_REPLY, reply.uByte)
                reply.getInt() // id
                val numbers = List(11) { reply.getLong() }
                assertEquals(phone.totalSpace, numbers[1] * numbers[2])
                assertTrue("${numbers[4]}", numbers[4] in 1..numbers[2])
            }
            assertEquals(SftpConstants.SSH_FX_NO_SUCH_FILE, freeSpace("/Internal storage/none").statusCode())

            sftp.setStat("/Internal storage/a.txt", SftpClient.Attributes().size(10_000))
            assertArrayEquals("text".toByteArray() + ByteArray(9_996), File(phone, "a.txt").readBytes())
            sftp.setStat("/Internal storage/a.txt", SftpClient.Attributes().size(2))
            assertEquals("te", File(phone, "a.txt").readText())
            sftp.setStat("/Internal storage/a.txt", SftpClient.Attributes().size(0))
            assertEquals(0L, File(phone, "a.txt").length())
        }
    }

    @Test
    fun countsConnectionsRightWhenSeveralEndAtOnce() {
        server.stop()
        val shown = AtomicInteger()
        server = SftpServer(0, hostKey, SftpSettings(PASSWORD), listOf(SftpVolume("Internal storage", phone)), onConnected = {
            Thread.sleep(it * 20L) // a thread can lose the processor here at any time
            shown.set(it)
        }).apply { start() }
        val open = List(6) { session { addPasswordIdentity(PASSWORD) } }
        open.map { thread { it.close(true) } }.forEach { it.join() }
        Thread.sleep(1500)
        assertEquals(0, shown.get())
    }

    @Test
    fun aFullStorageDoesNotStopTheSettingsFromLoading() {
        val missing = File(temp.root, "missing") // nothing can be written there
        val store = SftpSettingsStore(missing)
        assertTrue(store.settings.value.password.isNotEmpty())
        assertThrows(IOException::class.java) { store.update { it.copy(readOnly = true) } }
        assertFalse(store.settings.value.readOnly)
    }

    @Test
    fun settingsAndHostKeySurviveARestart() {
        val dir = temp.newFolder("private")
        val first = SftpSettingsStore(dir)
        first.update { it.copy(readOnly = true, port = 9000) }
        val second = SftpSettingsStore(dir)
        assertEquals(first.settings.value, second.settings.value)
        assertEquals(first.fingerprint, second.fingerprint)
        assertTrue(first.fingerprint.startsWith("SHA256:"))
        assertTrue(second.settings.value.password.matches(Regex("([a-hjkmnp-z2-9]{4}-){2}[a-hjkmnp-z2-9]{4}")))
        assertNotEquals(SftpSettings.newPassword(), SftpSettings.newPassword())
    }

    companion object {
        private const val PASSWORD = "abcd-efgh-jkmn"
        private val TIMEOUT = Duration.ofSeconds(10)
        private lateinit var client: SshClient
        private lateinit var hostKey: KeyPair

        @BeforeClass
        @JvmStatic
        fun startClient() {
            SftpServer.prepareLibrary()
            hostKey = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
            client = SshClient.setUpDefaultClient().apply {
                // Nothing from the developer's own ~/.ssh.
                hostConfigEntryResolver = HostConfigEntryResolver.EMPTY
                keyIdentityProvider = KeyIdentityProvider.EMPTY_KEYS_PROVIDER
                serverKeyVerifier = ServerKeyVerifier { _, _, key -> key == hostKey.public }
                start()
            }
        }

        @AfterClass
        @JvmStatic
        fun stopClient() = client.stop()
    }
}
