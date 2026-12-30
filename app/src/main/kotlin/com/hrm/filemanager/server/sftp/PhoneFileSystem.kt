package com.hrm.filemanager.server.sftp

import org.apache.sshd.common.file.util.BaseFileSystem
import org.apache.sshd.common.file.util.BasePath
import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.channels.FileChannel
import java.nio.channels.SeekableByteChannel
import java.nio.file.AccessDeniedException
import java.nio.file.AccessMode
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.CopyOption
import java.nio.file.DirectoryIteratorException
import java.nio.file.DirectoryStream
import java.nio.file.FileAlreadyExistsException
import java.nio.file.FileStore
import java.nio.file.FileSystem
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.OpenOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributeView
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileAttribute
import java.nio.file.attribute.FileAttributeView
import java.nio.file.attribute.FileTime
import java.nio.file.attribute.UserPrincipalLookupService
import java.nio.file.spi.FileSystemProvider

/** One storage volume (phone memory, SD card, USB drive), shown as the top-level folder [name]. */
class SftpVolume(name: String, dir: File) {
    val name: String = name.replace('/', '-').trim().ifEmpty { "Storage" }.let { if (it == "." || it == "..") "Storage" else it }

    /** Without symbolic links: Android's own path to the storage contains some. */
    val dir: Path = try { dir.toPath().toRealPath() } catch (_: IOException) { dir.toPath().toAbsolutePath() }
}

/**
 * What a connected computer sees: "/" holds the storage volumes and nothing else.
 *
 * Every access goes through [PhoneFileSystemProvider.real], so this is the one place that keeps clients
 * inside the volumes and enforces read-only mode.
 */
internal class PhoneFileSystem(provider: PhoneFileSystemProvider) : BaseFileSystem<PhonePath>(provider) {
    override fun create(root: String?, names: List<String>) = PhonePath(this, root, names)
    override fun close() = Unit // shared by all connections
    override fun isOpen() = true
    override fun supportedFileAttributeViews(): Set<String> = setOf("basic")
    override fun getUserPrincipalLookupService(): UserPrincipalLookupService = throw UnsupportedOperationException()
}

internal class PhonePath(fileSystem: PhoneFileSystem, root: String?, names: List<String>) :
    BasePath<PhonePath, PhoneFileSystem>(fileSystem, root, names) {

    /** Filled in while a folder is listed, so that listing needs one look at each file, not several. */
    var listed: BasicFileAttributes? = null

    /** The volume name followed by the folders below it, without "." and "..". */
    val steps: List<String> get() = toAbsolutePath().normalize().names

    override fun toRealPath(vararg options: LinkOption): Path = toAbsolutePath().normalize()
}

internal class PhoneFileSystemProvider(private val isReadOnly: () -> Boolean) : FileSystemProvider() {

    @Volatile
    var volumes: List<SftpVolume> = emptyList()
        set(value) {
            // Two USB drives can have the same name.
            field = value.fold(emptyList()) { done, volume ->
                var name = volume.name
                var n = 2
                while (done.any { it.name == name }) name = "${volume.name} (${n++})"
                done + if (name == volume.name) volume else SftpVolume(name, volume.dir.toFile())
            }
        }

    val fileSystem = PhoneFileSystem(this)

    /**
     * The real file behind [path], or null for "/". Symbolic links are treated as missing: Android's shared
     * storage has none, and one placed on a drive could lead out of the volume.
     */
    fun real(path: Path): Path? {
        val steps = (path as PhonePath).steps
        if (steps.isEmpty()) return null
        val volume = volumes.find { it.name == steps[0] } ?: throw NoSuchFileException(path.toString())
        var file = volume.dir
        for (i in 1 until steps.size) {
            file = file.resolve(steps[i])
            if (Files.isSymbolicLink(file)) throw NoSuchFileException(path.toString())
        }
        return file
    }

    fun realOrNull(path: Path): Path? = try { real(path) } catch (_: IOException) { null }

    /** Like [real], for changes: refused in read-only mode, and for "/" and the volumes themselves. */
    private fun realForWriting(path: Path): Path {
        if (isReadOnly()) throw AccessDeniedException(path.toString(), null, "Read-only")
        if ((path as PhonePath).steps.size < 2) throw AccessDeniedException(path.toString())
        return real(path)!!
    }

    fun attributes(path: Path): BasicFileAttributes {
        val file = real(path) ?: return TopFolder
        return Files.readAttributes(file, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
    }

    override fun newFileChannel(path: Path, options: Set<OpenOption>, vararg attrs: FileAttribute<*>): FileChannel {
        val writes = options.any { it != StandardOpenOption.READ && it !is LinkOption }
        val file = (if (writes) realForWriting(path) else real(path)) ?: throw FileSystemException(path.toString(), null, "Is a folder")
        if (Files.exists(file, NOFOLLOW_LINKS) && !Files.isRegularFile(file, NOFOLLOW_LINKS)) {
            throw FileSystemException(path.toString(), null, "Not a file")
        }
        // The permissions the client asks for are left out: Android's storage has a fixed set.
        return FileChannel.open(file, options + NOFOLLOW_LINKS)
    }

    override fun newByteChannel(path: Path, options: Set<OpenOption>, vararg attrs: FileAttribute<*>): SeekableByteChannel =
        newFileChannel(path, options, *attrs)

    override fun newDirectoryStream(dir: Path, filter: DirectoryStream.Filter<in Path>): DirectoryStream<Path> {
        val folder = real(dir)
        val source = folder?.let { Files.newDirectoryStream(it) }
        val files = source?.asSequence() ?: volumes.asSequence().map { it.dir }
        val names = if (folder == null) volumes.map { it.name }.iterator() else null
        val entries = files.mapNotNull { file ->
            val entry = dir.resolve(names?.next() ?: file.fileName.toString()) as PhonePath
            entry.listed = try {
                Files.readAttributes(file, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            } catch (_: NoSuchFileException) {
                return@mapNotNull null // deleted meanwhile
            } catch (_: IOException) {
                Unreadable // still listed, so nobody thinks the folder was copied completely
            }
            entry.takeIf { it.listed?.isSymbolicLink == false && filter.accept(it) }
        }
        return object : DirectoryStream<Path> {
            override fun iterator(): MutableIterator<Path> = object : MutableIterator<Path> {
                private val inner = entries.iterator()
                override fun hasNext() = inner.hasNext()
                override fun next(): Path = inner.next()
                override fun remove() = throw UnsupportedOperationException()
            }

            override fun close() {
                source?.close()
            }
        }
    }

    override fun createDirectory(dir: Path, vararg attrs: FileAttribute<*>) {
        Files.createDirectory(realForWriting(dir))
    }

    override fun delete(path: Path) = Files.delete(realForWriting(path))

    /**
     * Without REPLACE_EXISTING an existing target is never touched. Never copies: moving to another volume is
     * refused as "unsupported", which makes Dolphin copy the file and then delete the original.
     */
    override fun move(source: Path, target: Path, vararg options: CopyOption) {
        val from = realForWriting(source)
        val to = realForWriting(target)
        if ((source as PhonePath).steps[0] != (target as PhonePath).steps[0]) {
            throw UnsupportedOperationException("Other storage volume")
        }
        // The same file under both names means only upper and lower case change, on a volume that ignores case.
        if (StandardCopyOption.REPLACE_EXISTING !in options && Files.exists(to, NOFOLLOW_LINKS) && !Files.isSameFile(from, to)) {
            throw FileAlreadyExistsException(target.toString())
        }
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            throw UnsupportedOperationException(e)
        }
    }

    override fun copy(source: Path, target: Path, vararg options: CopyOption) = throw UnsupportedOperationException()

    override fun isSameFile(path: Path, path2: Path): Boolean = real(path) == real(path2)

    override fun isHidden(path: Path): Boolean = path.fileName?.toString()?.startsWith(".") == true

    override fun getFileStore(path: Path): FileStore = throw UnsupportedOperationException()

    /** For the free space of the volume. As a [File], because Android refuses Files.getFileStore to every app. */
    fun fileOnVolume(path: Path): File {
        attributes(path) // reports a missing file
        return (real(path) ?: volumes.firstOrNull()?.dir ?: throw NoSuchFileException(path.toString())).toFile()
    }

    override fun checkAccess(path: Path, vararg modes: AccessMode) {
        if (AccessMode.WRITE in modes) realForWriting(path)
        real(path)?.let { it.fileSystem.provider().checkAccess(it, *modes) }
    }

    @Suppress("UNCHECKED_CAST")
    override fun <A : BasicFileAttributes> readAttributes(path: Path, type: Class<A>, vararg options: LinkOption): A {
        if (type != BasicFileAttributes::class.java) throw UnsupportedOperationException()
        return attributes(path) as A
    }

    override fun readAttributes(path: Path, attributes: String, vararg options: LinkOption): Map<String, Any?> =
        throw UnsupportedOperationException()

    override fun <V : FileAttributeView> getFileAttributeView(path: Path, type: Class<V>, vararg options: LinkOption): V? = null

    override fun setAttribute(path: Path, attribute: String, value: Any?, vararg options: LinkOption) =
        throw UnsupportedOperationException()

    fun setModified(path: Path, time: FileTime) {
        Files.getFileAttributeView(realForWriting(path), BasicFileAttributeView::class.java, NOFOLLOW_LINKS).setTimes(time, null, null)
    }

    override fun getScheme() = "phone"
    override fun newFileSystem(uri: URI, env: Map<String, *>): FileSystem = throw UnsupportedOperationException()
    override fun getFileSystem(uri: URI): FileSystem = fileSystem
    override fun getPath(uri: URI): Path = throw UnsupportedOperationException()

    private open class Fixed(private val folder: Boolean) : BasicFileAttributes {
        private val time = FileTime.fromMillis(System.currentTimeMillis())
        override fun lastModifiedTime() = time
        override fun lastAccessTime() = time
        override fun creationTime() = time
        override fun isRegularFile() = false
        override fun isDirectory() = folder
        override fun isSymbolicLink() = false
        override fun isOther() = !folder
        override fun size() = 0L
        override fun fileKey(): Any? = null
    }

    private object TopFolder : Fixed(folder = true)
    private object Unreadable : Fixed(folder = false)
}
