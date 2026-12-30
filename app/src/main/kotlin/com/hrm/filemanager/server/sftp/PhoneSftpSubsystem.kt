package com.hrm.filemanager.server.sftp

import org.apache.sshd.common.util.buffer.Buffer
import org.apache.sshd.common.util.io.IoUtils
import org.apache.sshd.server.channel.ChannelSession
import org.apache.sshd.server.session.ServerSession
import org.apache.sshd.sftp.common.SftpConstants
import org.apache.sshd.sftp.common.SftpHelper
import org.apache.sshd.sftp.server.FileHandle
import org.apache.sshd.sftp.server.Handle
import org.apache.sshd.sftp.server.SftpErrorStatusDataHandler
import org.apache.sshd.sftp.server.SftpEventListener
import org.apache.sshd.sftp.server.SftpSubsystem
import org.apache.sshd.sftp.server.SftpSubsystemConfigurator
import org.apache.sshd.sftp.server.SftpSubsystemEnvironment
import org.apache.sshd.sftp.server.UnixDateFormat
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.AccessDeniedException
import java.nio.file.FileSystemException
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.PosixFilePermission
import java.nio.file.attribute.PosixFilePermissions
import java.util.NavigableMap
import java.util.TreeMap

/** The SFTP side of one connection: [SftpSubsystem] with fewer disk accesses, free space and no lost writes. */
internal class PhoneSftpSubsystem(
    channel: ChannelSession,
    configurator: SftpSubsystemConfigurator,
    private val files: PhoneFileSystemProvider,
    private val isReadOnly: () -> Boolean
) : SftpSubsystem(channel, configurator) {

    /** The original asks the disk up to eight times for each file, also while listing a folder. */
    override fun resolveFileAttributes(
        path: Path, flags: Int, neverFollowSymLinks: Boolean, vararg options: LinkOption
    ): NavigableMap<String, Any> {
        val found = (path as PhonePath).listed ?: files.attributes(path)
        return TreeMap<String, Any>(String.CASE_INSENSITIVE_ORDER).apply {
            put(IoUtils.SIZE_VIEW_ATTR, found.size())
            put(IoUtils.DIRECTORY_VIEW_ATTR, found.isDirectory)
            put(IoUtils.REGFILE_VIEW_ATTR, found.isRegularFile)
            put(IoUtils.LASTMOD_TIME_VIEW_ATTR, found.lastModifiedTime())
            put(IoUtils.LASTACC_TIME_VIEW_ATTR, found.lastAccessTime())
            // Files stay "writable" in read-only mode, or every copy made on the computer would be write-protected.
            // The folder's permissions are what makes Dolphin disable Paste, Rename and Delete.
            put(
                IoUtils.PERMISSIONS_VIEW_ATTR, when {
                    found.isRegularFile -> FILE
                    !found.isDirectory -> emptySet()
                    isReadOnly() || path.nameCount == 0 -> READ_ONLY_FOLDER
                    else -> FOLDER
                }
            )
        }
    }

    override fun getLongName(f: Path, shortName: String, attributes: Map<String, *>): String {
        val folder = attributes[IoUtils.DIRECTORY_VIEW_ATTR] == true
        @Suppress("UNCHECKED_CAST")
        val permissions = attributes[IoUtils.PERMISSIONS_VIEW_ATTR] as? Set<PosixFilePermission> ?: emptySet()
        val size = (attributes[IoUtils.SIZE_VIEW_ATTR] ?: 0).toString().padStart(8)
        val date = UnixDateFormat.getUnixDate(attributes[IoUtils.LASTMOD_TIME_VIEW_ATTR] as? FileTime)
        return "${if (folder) 'd' else '-'}${PosixFilePermissions.toString(permissions)}   1 $USER      $USER      $size $date $shortName"
    }

    /**
     * Permissions are fixed on Android, so a request to change them is accepted and ignored. That includes a file
     * that does not exist yet: KDE sends one too early when it moves a file to another volume, and gives up on an error.
     * A date that cannot be set is no reason to report a good copy as failed.
     */
    override fun setFileAttributes(file: Path, attributes: Map<String, *>, vararg options: LinkOption) {
        (attributes[IoUtils.SIZE_VIEW_ATTR] as? Number)?.let { size ->
            files.newFileChannel(file, setOf(StandardOpenOption.WRITE)).use {
                it.truncate(size.toLong())
                // truncate() only makes files shorter.
                if (it.size() < size.toLong()) it.write(ByteBuffer.allocate(1), size.toLong() - 1)
            }
        }
        (attributes[IoUtils.LASTMOD_TIME_VIEW_ATTR] as? FileTime)?.let {
            files.attributes(file) // reports a missing file
            try {
                files.setModified(file, it)
            } catch (e: IOException) {
                log.debug("Could not set the time of {}", file, e)
            }
        }
    }

    /** The original ignores a write that stored only a part, which is how a full disk shows itself first. */
    override fun doWrite(id: Int, handle: String, offset: Long, length: Int, data: ByteArray, doff: Int, remaining: Int) {
        val open = validateHandle(handle, handles[handle], FileHandle::class.java)
        if (length < 0 || length > remaining) throw IOException("Bad write length")
        val source = ByteBuffer.wrap(data, doff, length)
        val channel = open.fileChannel
        channel.position(if (open.isOpenAppend) channel.size() else offset)
        while (source.hasRemaining()) channel.write(source)
    }

    /** The original trims spaces off the name. */
    override fun doRealPath(buffer: Buffer, id: Int) {
        val path = buffer.string
        val real = try {
            resolveFile(path.ifEmpty { "." }).toAbsolutePath().normalize()
        } catch (e: RuntimeException) {
            return sendStatus(prepareReply(buffer), id, e, SftpConstants.SSH_FXP_REALPATH, path)
        }
        sendPath(prepareReply(buffer), id, real, emptyMap<String, Any>())
    }

    override fun executeExtendedCommand(buffer: Buffer, id: Int, extension: String) {
        if (extension == STATVFS) doFreeSpace(buffer, id) else super.executeExtendedCommand(buffer, id, extension)
    }

    /** Dolphin and df show the free space with this. Layout: PROTOCOL in the OpenSSH sources, section 4.4. */
    private fun doFreeSpace(buffer: Buffer, id: Int) {
        val path = buffer.string
        val numbers = try {
            val file = files.fileOnVolume(resolveFile(path))
            val block = 4096L
            val flags = if (isReadOnly()) 1L else 0L
            longArrayOf(
                block, block, file.totalSpace / block, file.freeSpace / block, file.usableSpace / block,
                0, 0, 0, 0, flags, 255
            )
        } catch (e: Exception) {
            return sendStatus(prepareReply(buffer), id, e, SftpConstants.SSH_FXP_EXTENDED, extensionArgs(path))
        }
        val reply = prepareReply(buffer)
        reply.putByte(SftpConstants.SSH_FXP_EXTENDED_REPLY.toByte())
        reply.putInt(id.toLong())
        numbers.forEach(reply::putLong)
        send(reply)
    }

    private fun extensionArgs(path: String) = "$STATVFS $path"

    companion object {
        const val STATVFS = "statvfs@openssh.com"
        const val POSIX_RENAME = "posix-rename@openssh.com"
        private const val USER = SftpServer.USER
        private val FILE = PosixFilePermissions.fromString("rw-r--r--")
        private val FOLDER = PosixFilePermissions.fromString("rwxr-xr-x")
        private val READ_ONLY_FOLDER = PosixFilePermissions.fromString("r-xr-xr-x")
    }
}

/** Lets through only the requests that are needed, checks read-only mode, and reports changed files. */
internal class SftpGate(
    private val isReadOnly: () -> Boolean,
    private val onChanged: (Path) -> Unit
) : SftpEventListener {

    override fun received(session: ServerSession, type: Int, id: Int) {
        when (type) {
            // Opening a file depends on the open mode, which PhoneFileSystemProvider checks.
            SftpConstants.SSH_FXP_WRITE, SftpConstants.SSH_FXP_SETSTAT, SftpConstants.SSH_FXP_FSETSTAT,
            SftpConstants.SSH_FXP_REMOVE, SftpConstants.SSH_FXP_RENAME,
            SftpConstants.SSH_FXP_MKDIR, SftpConstants.SSH_FXP_RMDIR -> refuseIfReadOnly()

            SftpConstants.SSH_FXP_READLINK, SftpConstants.SSH_FXP_SYMLINK, SftpConstants.SSH_FXP_LINK,
            SftpConstants.SSH_FXP_BLOCK, SftpConstants.SSH_FXP_UNBLOCK -> throw UnsupportedOperationException()
        }
    }

    override fun receivedExtension(session: ServerSession, extension: String, id: Int) {
        if (extension !in EXTENSIONS) throw UnsupportedOperationException()
        if (extension == PhoneSftpSubsystem.POSIX_RENAME) refuseIfReadOnly()
    }

    private fun refuseIfReadOnly() {
        if (isReadOnly()) throw AccessDeniedException("", null, "Read-only")
    }

    override fun closed(session: ServerSession, remoteHandle: String, localHandle: Handle, thrown: Throwable?) {
        if (localHandle is FileHandle && StandardOpenOption.WRITE in localHandle.openOptions) onChanged(localHandle.file)
    }

    override fun moved(session: ServerSession, srcPath: Path, dstPath: Path, opts: Collection<java.nio.file.CopyOption>, thrown: Throwable?) {
        if (thrown == null) {
            onChanged(srcPath)
            onChanged(dstPath)
        }
    }

    override fun removed(session: ServerSession, path: Path, isDirectory: Boolean, thrown: Throwable?) {
        if (thrown == null) onChanged(path)
    }

    companion object {
        /** Name and version, as announced to the client. */
        val EXTENSIONS = mapOf(
            "fsync@openssh.com" to 1,
            "limits@openssh.com" to 1,
            PhoneSftpSubsystem.POSIX_RENAME to 1,
            PhoneSftpSubsystem.STATVFS to 2
        )
    }
}

/** SFTP version 3 knows only the codes 0 to 8; clients cannot do anything with later ones. */
internal object SftpErrors : SftpErrorStatusDataHandler {
    override fun resolveSubStatus(env: SftpSubsystemEnvironment, id: Int, e: Throwable, cmd: Int, vararg args: Any?): Int {
        val code = SftpHelper.resolveSubstatus(e)
        return if (code <= SftpConstants.SSH_FX_OP_UNSUPPORTED) code else SftpConstants.SSH_FX_FAILURE
    }

    override fun resolveErrorMessage(
        env: SftpSubsystemEnvironment, id: Int, e: Throwable, subStatus: Int, cmd: Int, vararg args: Any?
    ): String {
        val reason = if (e is FileSystemException) e.reason else (e as? IOException)?.message
        return reason ?: SftpHelper.resolveStatusMessage(SftpHelper.resolveSubstatus(e))
    }
}
