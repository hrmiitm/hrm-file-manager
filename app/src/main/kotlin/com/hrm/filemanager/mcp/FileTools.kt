package com.hrm.filemanager.mcp

import com.hrm.filemanager.data.ZipTools
import com.hrm.filemanager.data.model.StorageVolumeInfo
import com.hrm.filemanager.data.repository.FileManagerRepositoryImpl
import com.hrm.filemanager.server.AccessMode
import com.hrm.filemanager.server.HrmHttpServer
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.Reader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The phone's files for an agent: inside the shared folder only, nothing replaced, nothing deleted for good. */
class FileTools(private val access: AgentAccess, private val server: HrmHttpServer, private val links: TransferLinks) {

    private companion object {
        const val MAX_ITEMS = 200
        const val MAX_LINES = 1000
        const val MAX_LINE = 4000
        const val MAX_CHARS = 40_000
        const val MAX_WRITE = 1024 * 1024
        const val PATH_NOTE = "Path in the shared folder, absolute or relative to it"
        const val TRASH = ".hrm_trash"
    }

    private val repository = FileManagerRepositoryImpl(access.recycleBin)
    private val root get() = server.rootCanonicalDir

    val tools = listOf(
        Tool(
            "files_list", "List folder", "Lists a folder on the phone: size, date and name, folders first.",
            """{"path":{"type":"string","description":"$PATH_NOTE. Default: the shared folder itself"},
                "sort":{"type":"string","enum":["name","newest","largest"],"description":"Default name"},
                "offset":{"type":"integer","description":"Skip this many items"}}""",
            readOnly = true, run = ::list
        ),
        Tool(
            "files_search", "Find files", "Finds files and folders on the phone by a part of their name, newest first.",
            """{"query":{"type":"string","description":"Part of the name, or an ending such as .pdf"},
                "path":{"type":"string","description":"Folder to search in. Default: everything shared"}}""",
            listOf("query"), readOnly = true, run = ::search
        ),
        Tool(
            "files_info", "File details", "Size, date and type of a file or folder; for a ZIP also what is in it.",
            """{"path":{"type":"string","description":"$PATH_NOTE"},
                "hash":{"type":"boolean","description":"Also compute the SHA-256 of a file"}}""",
            listOf("path"), readOnly = true, run = ::info
        ),
        Tool(
            "files_read", "Read text file",
            "Reads a text file on the phone, up to $MAX_LINES lines at a time. For pictures, PDFs and other binary files use files_download.",
            """{"path":{"type":"string","description":"$PATH_NOTE"},
                "from_line":{"type":"integer","description":"First line, counted from 1. Default 1"},
                "lines":{"type":"integer","description":"How many lines. Default $MAX_LINES"}}""",
            listOf("path"), readOnly = true, run = ::read
        ),
        Tool(
            "files_download", "Get a file from the phone",
            "Gives a curl command that fetches a file of any size or type from the phone to your computer. The link works once, for ${TransferLinks.MINUTES} minutes.",
            """{"path":{"type":"string","description":"$PATH_NOTE"}}""",
            listOf("path"), readOnly = true, run = ::download
        ),
        Tool(
            "files_upload", "Send a file to the phone",
            "Gives a curl command that sends a file of any size or type from your computer to the phone. The link works once, for ${TransferLinks.MINUTES} minutes. Never replaces an existing file.",
            """{"path":{"type":"string","description":"Path of the new file on the phone, with its name"}}""",
            listOf("path"), run = ::upload
        ),
        Tool(
            "files_write", "Write new text file", "Creates a text file on the phone. Refuses if the file exists already.",
            """{"path":{"type":"string","description":"Path of the new file"},
                "content":{"type":"string"}}""",
            listOf("path", "content"), run = ::write
        ),
        Tool(
            "files_organize", "Move, copy, zip",
            "move: move or rename. copy: copy. new_folder: create a folder at `to`. zip: pack `paths` into a new ZIP at `to`. " +
                "unzip: unpack a ZIP into a new folder inside the folder `to`. Never replaces anything that exists.",
            """{"action":{"type":"string","enum":["move","copy","new_folder","zip","unzip"]},
                "paths":{"type":"array","items":{"type":"string"},"description":"What to act on. Not used by new_folder"},
                "to":{"type":"string","description":"An existing folder to put things into, or the new path"}}""",
            listOf("action", "to"), run = ::organize
        ),
        Tool(
            "files_delete", "Move to Recycle Bin",
            "Moves files or folders to the app's Recycle Bin. The user can restore them there; you cannot delete for good.",
            """{"paths":{"type":"array","items":{"type":"string"}}}""",
            listOf("paths"), destructive = true, run = ::delete
        )
    )

    // ---- Paths ----

    /** A path the agent gave. Unlike the web app, a path outside the shared folder is an error, never reinterpreted. */
    private fun resolve(path: String): File {
        val wanted = if (path.startsWith("/") && path != "/") File(path) else File(root, path)
        val file = try {
            wanted.canonicalFile
        } catch (_: IOException) {
            throw ToolException("Not a valid path: $path")
        }
        if (!server.isInsideRoot(file)) throw ToolException("$path is outside the shared folder ${root.path}.")
        if (isTrash(file)) throw ToolException("$path is in the Recycle Bin, which only the user can use.")
        return file
    }

    private fun existing(path: String): File = resolve(path).also {
        if (!it.exists()) throw ToolException("$path does not exist.")
    }

    private fun requireWritable() {
        if (server.config.accessMode == AccessMode.READ_ONLY) {
            throw ToolException("The phone is sharing read-only. Ask the user to share again with full access.")
        }
    }

    /** Checks the right to change files, and asks the user where their settings say so. */
    private fun allowChange(call: ToolCall, question: String, risky: Boolean = false) {
        requireWritable()
        val ask = access.settings.value.ask
        if (ask == AskMode.ALWAYS || (risky && ask == AskMode.RISKY)) access.ask("${call.agent.name} wants to $question")
        call.checkCancelled()
    }

    /** Where something called [name] goes: into [to] if that is a folder, otherwise exactly there. Must be free. */
    private fun destination(to: String, name: String): File {
        val target = resolve(to).let { if (it.isDirectory) File(it, name) else it }
        if (target.exists()) throw ToolException("${target.path} exists already. Choose another name.")
        if (target.parentFile?.isDirectory != true) throw ToolException("The folder ${target.parent} does not exist. Create it with new_folder first.")
        return target
    }

    /** In any spelling, as Android's shared storage does not tell capital and small letters apart. */
    private fun isTrash(file: File) = generateSequence(file) { it.parentFile }.takeWhile { it != root }.any { it.name.equals(TRASH, ignoreCase = true) }

    private fun date(millis: Long) = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(millis))

    private fun describe(file: File, name: String): String =
        if (file.isDirectory) "folder  ${date(file.lastModified())}  $name/" else "${StorageVolumeInfo.formatSize(file.length())}  ${date(file.lastModified())}  $name"

    // ---- Reading ----

    private fun list(call: ToolCall): ToolReply {
        val folder = existing(call.args.optString("path"))
        call.summary = "Listed ${folder.path}"
        if (!folder.isDirectory) throw ToolException("${folder.path} is a file. Use files_info or files_read.")
        val offset = call.args.optInt("offset").coerceAtLeast(0)
        val order = when (call.args.optString("sort")) {
            "newest" -> compareByDescending<File> { it.lastModified() }
            "largest" -> compareByDescending { it.length() }
            else -> compareBy { it.name.lowercase() }
        }
        val all = (folder.listFiles() ?: throw ToolException("Android does not let this app read ${folder.path}."))
            .filter { it.name != TRASH }.sortedWith(compareBy<File> { !it.isDirectory }.then(order))
        val shown = all.drop(offset).take(MAX_ITEMS)
        val more = all.size - offset - shown.size
        return ToolReply(
            "${folder.path}: ${all.size} items\n" + untrusted(shown.joinToString("\n") { describe(it, it.name) }) +
                if (more > 0) "\n+$more more: use offset ${offset + shown.size}" else ""
        )
    }

    private fun search(call: ToolCall): ToolReply {
        val query = call.args.getString("query").trim().lowercase()
        if (query.isEmpty()) throw ToolException("Say what to look for.")
        val folder = existing(call.args.optString("path"))
        call.summary = "Searched files in ${folder.path}"
        val found = mutableListOf<File>()
        for (file in folder.walkTopDown().onEnter { it.name != TRASH && server.isInsideRoot(it) }) {
            call.checkCancelled()
            if (file != folder && file.name.lowercase().contains(query)) found += file
        }
        if (found.isEmpty()) return ToolReply("Nothing found in ${folder.path}.")
        val shown = found.sortedByDescending { it.lastModified() }.take(MAX_ITEMS)
        return ToolReply(
            "${found.size} found" + (if (found.size > shown.size) ", the ${shown.size} newest are" else "") + " (paths from ${root.path})\n" +
                untrusted(shown.joinToString("\n") { describe(it, it.relativeTo(root).path) })
        )
    }

    private fun info(call: ToolCall): ToolReply {
        val file = existing(call.args.getString("path"))
        call.summary = "Details of ${file.path}"
        val lines = mutableListOf(describe(file, file.path))
        if (file.isDirectory) {
            var size = 0L
            var count = 0
            for (child in file.walkTopDown().onEnter { server.isInsideRoot(it) }) {
                call.checkCancelled()
                if (child.isFile) {
                    size += child.length()
                    count++
                }
            }
            lines += "$count files inside, ${StorageVolumeInfo.formatSize(size)} in total"
        } else {
            lines += "${file.length()} bytes, ${server.getMimeType(file.name)}"
            if (call.args.optBoolean("hash")) lines += "SHA-256: " + runBlocking { repository.getFileChecksum(file.path, "SHA-256") }
            if (file.extension.lowercase() == "zip") {
                val items = ZipTools.list(file, "")
                lines += "In the ZIP:"
                items.take(MAX_ITEMS).forEach { lines += "  " + if (it.isDirectory) "${it.name}/" else "${it.name}  ${StorageVolumeInfo.formatSize(it.size)}" }
                if (items.size > MAX_ITEMS) lines += "  +${items.size - MAX_ITEMS} more"
            }
        }
        return ToolReply(untrusted(lines.joinToString("\n")))
    }

    private fun read(call: ToolCall): ToolReply {
        val file = existing(call.args.getString("path"))
        call.summary = "Read ${file.path}"
        if (file.isDirectory) throw ToolException("${file.path} is a folder. Use files_list.")
        val start = file.inputStream().use { input -> ByteArray(8000).let { it.copyOf(input.read(it).coerceAtLeast(0)) } }
        if (start.any { it == 0.toByte() }) throw ToolException("${file.path} is not a text file (${StorageVolumeInfo.formatSize(file.length())}). Use files_download to fetch it.")

        val from = call.args.optInt("from_line", 1).coerceAtLeast(1)
        val count = call.args.optInt("lines", MAX_LINES).coerceIn(1, MAX_LINES)
        val text = StringBuilder()
        var line = 0
        var hasMore = false
        InputStreamReader(file.inputStream().buffered(), Charsets.UTF_8).buffered().use { reader ->
            while (true) {
                if (line % 1000 == 0) call.checkCancelled()
                val next = readLine(reader) ?: break
                if (line + 1 >= from + count || text.length + next.length > MAX_CHARS) {
                    hasMore = true
                    break
                }
                line++
                if (line >= from) text.append(next).append('\n')
            }
        }
        if (line < from) return ToolReply(if (line == 0) "${file.path} is empty." else "${file.path} has only $line lines.")
        return ToolReply(
            "${file.path}, lines $from-$line" + (if (hasMore) "; more follows, use from_line ${line + 1}" else ", end of file") + "\n" +
                untrusted(text.toString().trimEnd('\n'))
        )
    }

    /** One line, or null at the end. A very long line is cut, so it can neither fill the memory nor the reply. */
    private fun readLine(reader: Reader): String? {
        val line = StringBuilder()
        var length = 0L
        while (true) {
            val c = reader.read()
            if (c < 0 && length == 0L) return null
            if (c < 0 || c == '\n'.code) break
            length++
            if (length <= MAX_LINE) line.append(c.toChar())
        }
        if (length > MAX_LINE) line.append(" [line cut, ${length - MAX_LINE} more characters; use files_download for all of it]")
        return line.removeSuffix("\r").toString()
    }

    private fun download(call: ToolCall): ToolReply {
        val file = existing(call.args.getString("path"))
        call.summary = "Download link for ${file.path}"
        if (!file.isFile) throw ToolException("${file.path} is a folder. Zip it first with files_organize.")
        val url = links.create(call.agent, call.host, file, file.name, isUpload = false)
        // The name comes from the phone, so only harmless characters may reach a shell command.
        val name = file.name.map { if (it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "._") it else '_' }.joinToString("")
        return ToolReply("curl -f -o './$name' '$url'\n${file.length()} bytes. The link works once, within ${TransferLinks.MINUTES} minutes.")
    }

    // ---- Changing ----

    private fun upload(call: ToolCall): ToolReply {
        val target = destination(call.args.getString("path"), "")
        call.summary = "Upload link for ${target.path}"
        allowChange(call, "upload a file as ${target.path}")
        val url = links.create(call.agent, call.host, target.parentFile!!, target.name, isUpload = true)
        // Without 'Expect:' curl waits a second for an answer this server does not give.
        return ToolReply("curl -f -H 'Expect:' -T LOCAL_FILE '$url'\nThe reply says where it was saved. The link works once, within ${TransferLinks.MINUTES} minutes.")
    }

    private fun write(call: ToolCall): ToolReply {
        val content = call.args.getString("content")
        val target = destination(call.args.getString("path"), "")
        call.summary = "Create ${target.path}"
        if (content.length > MAX_WRITE) throw ToolException("Too long for one call. Use files_upload.")
        allowChange(call, "create the file ${target.path}")
        if (!target.createNewFile()) throw ToolException("${target.path} exists already. Choose another name.")
        try {
            target.writeText(content)
        } catch (e: IOException) {
            target.delete()
            throw e
        }
        return ToolReply("Created ${target.path}, ${target.length()} bytes.")
    }

    private fun organize(call: ToolCall): ToolReply {
        val action = call.args.getString("action")
        val to = call.args.getString("to")
        val sources = call.args.optJSONArray("paths").strings().map { existing(it) }.distinct()
        if (action == "new_folder") {
            val folder = resolve(to)
            call.summary = "Create folder ${folder.path}"
            if (folder.exists()) throw ToolException("${folder.path} exists already.")
            allowChange(call, "create the folder ${folder.path}")
            if (!folder.mkdirs()) throw ToolException("Could not create ${folder.path}.")
            return ToolReply("Created ${folder.path}")
        }

        if (sources.isEmpty()) throw ToolException("Say in `paths` what to $action.")
        if (root in sources) throw ToolException("The shared folder itself cannot be used here.")
        call.summary = "$action ${names(sources)} to ${resolve(to).path}"
        val done = when (action) {
            "zip" -> {
                val target = resolve(to).let {
                    if (it.isDirectory) destination(to, "archive.zip") else destination(if (it.extension.lowercase() == "zip") to else "$to.zip", "")
                }
                allowChange(call, "zip ${names(sources)} into ${target.path}")
                listOf(ZipTools.compress(sources, target, progress(call)))
            }
            "unzip" -> {
                val folder = existing(to)
                if (!folder.isDirectory) throw ToolException("${folder.path} is not a folder.")
                allowChange(call, "unpack ${names(sources)} into ${folder.path}")
                sources.flatMap { ZipTools.extract(it, folder, null, progress(call)) }
            }
            else -> {
                if (sources.size > 1 && !resolve(to).isDirectory) throw ToolException("With several paths, `to` must be an existing folder.")
                val targets = sources.map { it to destination(to, it.name) }
                for ((source, target) in targets) {
                    if (target.path.startsWith(source.path + File.separator)) throw ToolException("Cannot put ${source.path} into itself.")
                }
                if (targets.distinctBy { it.second.path.lowercase() }.size < targets.size) throw ToolException("Several of these have the same name. Put them in different folders.")
                allowChange(call, "$action ${names(sources)} to ${resolve(to).path}")
                targets.map { (source, target) ->
                    call.checkCancelled()
                    if (target.exists()) throw ToolException("${target.path} exists already. What comes after it was not done.")
                    if (action == "copy") copy(source, target, call)
                    else if (!source.renameTo(target)) {
                        copy(source, target, call)
                        source.deleteRecursively()
                    }
                    target
                }
            }
        }
        return ToolReply("Done:\n" + untrusted(done.joinToString("\n") { it.path }))
    }

    private fun delete(call: ToolCall): ToolReply {
        val files = call.args.getJSONArray("paths").strings().map { existing(it) }.distinct()
        if (files.isEmpty()) throw ToolException("Say in `paths` what to delete.")
        if (root in files) throw ToolException("The shared folder itself cannot be deleted.")
        call.summary = "Delete ${names(files)}"
        allowChange(call, "move ${names(files)} to the Recycle Bin", risky = true)
        val failed = mutableListOf<File>()
        for (file in files) {
            call.checkCancelled()
            if (!runBlocking { access.recycleBin.moveToTrash(file.path) }) failed += file
        }
        if (failed.isNotEmpty()) throw ToolException("Moved ${files.size - failed.size} of ${files.size} to the Recycle Bin. These failed: ${failed.joinToString { it.path }}")
        return ToolReply("Moved ${files.size} to the Recycle Bin. The user can restore them in HRM File Manager.")
    }

    private fun names(files: List<File>) = files.take(3).joinToString { it.path } + if (files.size > 3) " and ${files.size - 3} more" else ""

    private fun progress(call: ToolCall) = ZipTools.Progress { done, total, current ->
        call.progress(done, total, current)
        !call.isCancelled
    }

    /** Copies to [target], which does not exist yet, and removes what was written if it fails or is cancelled. */
    private fun copy(source: File, target: File, call: ToolCall) {
        val files = source.walkTopDown().onEnter { server.isInsideRoot(it) }.filter { server.isInsideRoot(it) }.toList()
        val total = files.sumOf { if (it.isFile) it.length() else 0L }
        if (total > (target.parentFile?.usableSpace ?: 0L)) throw ToolException("Not enough free space on the phone.")
        var done = 0L
        val buffer = ByteArray(256 * 1024)
        try {
            for (file in files) {
                val dest = if (file == source) target else File(target, file.relativeTo(source).path)
                if (file.isDirectory) {
                    dest.mkdirs()
                    continue
                }
                file.inputStream().use { input ->
                    dest.outputStream().use { out ->
                        while (true) {
                            call.checkCancelled()
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            done += read
                            call.progress(done, total, file.name)
                        }
                    }
                }
                dest.setLastModified(file.lastModified())
            }
        } catch (e: Exception) {
            target.deleteRecursively()
            throw e
        }
    }
}
