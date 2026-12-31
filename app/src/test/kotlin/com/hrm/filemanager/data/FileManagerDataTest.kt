package com.hrm.filemanager.data

import com.hrm.filemanager.data.model.ClipboardItem
import com.hrm.filemanager.data.model.ClipboardType
import com.hrm.filemanager.data.model.FileCategory
import com.hrm.filemanager.data.model.FileFacts
import com.hrm.filemanager.data.model.FileItem
import com.hrm.filemanager.data.model.OperationProgress
import com.hrm.filemanager.data.model.SortOption
import com.hrm.filemanager.data.model.StorageVolumeInfo
import com.hrm.filemanager.data.repository.ActionLogRepositoryImpl
import com.hrm.filemanager.data.repository.ArchiveManager
import com.hrm.filemanager.data.repository.ClipboardRepositoryImpl
import com.hrm.filemanager.data.repository.FileManagerRepositoryImpl
import com.hrm.filemanager.data.repository.RecycleBinManager
import com.hrm.filemanager.data.repository.StorageAnalyticsRepository
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FileManagerDataTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var workDir: File
    private lateinit var trashDir: File
    private lateinit var recycleBinManager: RecycleBinManager
    private lateinit var fileRepo: FileManagerRepositoryImpl
    private lateinit var archiveManager: ArchiveManager
    private lateinit var analyticsRepo: StorageAnalyticsRepository

    @Before
    fun setUp() {
        workDir = tempFolder.newFolder("work")
        trashDir = tempFolder.newFolder(".hrm_trash")
        recycleBinManager = RecycleBinManager(baseTrashDir = trashDir)
        fileRepo = FileManagerRepositoryImpl(recycleBinManager = recycleBinManager)
        archiveManager = ArchiveManager()
        analyticsRepo = StorageAnalyticsRepository()
    }

    @Test
    fun testFileItemCategoriesAndFormatting() {
        val img = File(workDir, "photo.JPG").apply { writeText("img") }
        val itemImg = FileItem.fromFile(img)
        assertEquals(FileCategory.IMAGE, itemImg.fileCategory)
        assertEquals("JPG".lowercase(), itemImg.extension)

        val vid = File(workDir, "movie.mp4").apply { writeText("vid") }
        assertEquals(FileCategory.VIDEO, FileItem.fromFile(vid).fileCategory)

        val aud = File(workDir, "song.mp3").apply { writeText("aud") }
        assertEquals(FileCategory.AUDIO, FileItem.fromFile(aud).fileCategory)

        val doc = File(workDir, "notes.pdf").apply { writeText("doc") }
        assertEquals(FileCategory.DOCUMENT, FileItem.fromFile(doc).fileCategory)

        val arc = File(workDir, "bundle.zip").apply { writeText("arc") }
        assertEquals(FileCategory.ARCHIVE, FileItem.fromFile(arc).fileCategory)

        val apk = File(workDir, "app.apk").apply { writeText("apk") }
        assertEquals(FileCategory.APK, FileItem.fromFile(apk).fileCategory)

        val code = File(workDir, "Main.kt").apply { writeText("fun main() {}") }
        assertEquals(FileCategory.CODE, FileItem.fromFile(code).fileCategory)

        val subDir = File(workDir, "myFolder").apply { mkdirs() }
        val itemDir = FileItem.fromFile(subDir)
        assertEquals(FileCategory.DIRECTORY, itemDir.fileCategory)
        assertTrue(itemDir.isDirectory)

        assertEquals("0 B", StorageVolumeInfo.formatSize(0L))
        assertEquals("1.0 KB", StorageVolumeInfo.formatSize(1024L))
        assertEquals("1.0 MB", StorageVolumeInfo.formatSize(1024L * 1024L))
        assertEquals("1.0 GB", StorageVolumeInfo.formatSize(1024L * 1024L * 1024L))
    }

    @Test
    fun testOperationProgressStates() {
        val idle = OperationProgress.Idle
        assertEquals(OperationProgress.Idle, idle)

        val running = OperationProgress.Running(
            currentFile = "test.txt",
            filesProcessed = 2,
            totalFiles = 5,
            bytesProcessed = 2048L,
            totalBytes = 4096L,
            percentage = 0.5f
        )
        assertEquals("test.txt", running.currentFile)
        assertEquals("test.txt", running.currentFileName)
        assertEquals(0.5f, running.percentage, 0.01f)

        val completed = OperationProgress.Completed("Success", 5)
        assertEquals("Success", completed.message)
        assertEquals(5, completed.itemsCount)

        val err1 = OperationProgress.Error("Failed")
        assertEquals("Failed", err1.message)

        val err2 = OperationProgress.Error(RuntimeException("Boom"), "Error message")
        assertEquals("Error message", err2.message)
        assertNotNull(err2.throwable)
        assertNotNull(err2.cause)
    }

    @Test
    fun testFolderAndFileCreationAndTextReadWrite() = runBlocking {
        val folderResult = fileRepo.createFolder(workDir.absolutePath, "NewFolder")
        assertTrue(folderResult.isSuccess)
        val folder = File(workDir, "NewFolder")
        assertTrue(folder.exists() && folder.isDirectory)

        // Duplicate folder creation should fail
        val dupFolder = fileRepo.createFolder(workDir.absolutePath, "NewFolder")
        assertTrue(dupFolder.isFailure)

        // Create file
        val fileResult = fileRepo.createFile(folder.absolutePath, "hello.txt", "Hello World!")
        assertTrue(fileResult.isSuccess)
        val file = File(folder, "hello.txt")
        assertTrue(file.exists() && file.isFile)
        assertEquals("Hello World!", file.readText())

        // Read file text
        val text = fileRepo.readFileText(file.absolutePath, maxChars = 5)
        assertTrue(text.startsWith("Hello"))
        assertTrue(text.contains("truncated"))

        // Write file text
        val writeRes = fileRepo.writeFileText(file.absolutePath, "Updated Content")
        assertTrue(writeRes.isSuccess)
        assertEquals("Updated Content", file.readText())
    }

    @Test
    fun testRenameAndDuplicate() = runBlocking {
        val origFile = File(workDir, "original.txt").apply { writeText("Sample Content") }

        // Duplicate
        val dupResult = fileRepo.duplicate(origFile.absolutePath)
        assertTrue(dupResult.isSuccess)
        val dup1 = File(workDir, "original (1).txt")
        assertTrue(dup1.exists())
        assertEquals("Sample Content", dup1.readText())

        // Duplicate again -> should create (2)
        val dupResult2 = fileRepo.duplicate(origFile.absolutePath)
        assertTrue(dupResult2.isSuccess)
        val dup2 = File(workDir, "original (2).txt")
        assertTrue(dup2.exists())

        // Rename
        val renameResult = fileRepo.rename(origFile.absolutePath, "renamed.txt")
        assertTrue(renameResult.isSuccess)
        val renamed = File(workDir, "renamed.txt")
        assertTrue(renamed.exists())
        assertFalse(origFile.exists())
    }

    @Test
    fun testCopyAndMoveFiles() = runBlocking {
        val srcDir = File(workDir, "source").apply { mkdirs() }
        val f1 = File(srcDir, "doc1.txt").apply { writeText("File 1 content") }
        val f2 = File(srcDir, "doc2.txt").apply { writeText("File 2 content") }
        val targetDir = File(workDir, "target").apply { mkdirs() }

        // Copy files
        val copyProgress = fileRepo.copyFiles(listOf(f1.absolutePath, f2.absolutePath), targetDir.absolutePath).toList()
        assertTrue(copyProgress.any { it is OperationProgress.Completed })
        assertTrue(File(targetDir, "doc1.txt").exists())
        assertTrue(File(targetDir, "doc2.txt").exists())
        assertTrue(f1.exists()) // original preserved

        // Move files
        val destMoveDir = File(workDir, "moveDest").apply { mkdirs() }
        val moveProgress = fileRepo.moveFiles(listOf(f1.absolutePath), destMoveDir.absolutePath).toList()
        assertTrue(moveProgress.any { it is OperationProgress.Completed })
        assertTrue(File(destMoveDir, "doc1.txt").exists())
        assertFalse(f1.exists()) // moved from source
    }

    @Test
    fun testListFilesAndSearch() = runBlocking {
        File(workDir, "alpha.txt").writeText("a")
        File(workDir, "beta.txt").writeText("b")
        File(workDir, ".hidden.txt").writeText("hidden")
        val sub = File(workDir, "subDir").apply { mkdirs() }
        File(sub, "gamma.txt").writeText("c")

        // List files without hidden
        val visible = fileRepo.listFiles(workDir.absolutePath, showHidden = false, sortOption = SortOption.NAME_ASC)
        assertTrue(visible.none { it.name == ".hidden.txt" })
        assertTrue(visible.any { it.name == "alpha.txt" })

        // List files with hidden
        val allFiles = fileRepo.listFiles(workDir.absolutePath, showHidden = true, sortOption = SortOption.NAME_ASC)
        assertTrue(allFiles.any { it.name == ".hidden.txt" })

        // Search recursively
        val searchResults = fileRepo.search(workDir.absolutePath, query = "gamma", recursive = true)
        assertEquals(1, searchResults.size)
        assertEquals("gamma.txt", searchResults.first().name)
    }

    @Test
    fun testFileChecksum() = runBlocking {
        val testFile = File(workDir, "checksum.txt").apply { writeText("Hello HRM") }
        val md5 = fileRepo.getFileChecksum(testFile.absolutePath, "MD5")
        val sha256 = fileRepo.getFileChecksum(testFile.absolutePath, "SHA-256")

        assertEquals(32, md5.length)
        assertEquals(64, sha256.length)
    }

    @Test
    fun testRecycleBinOperations() = runBlocking {
        val fileToDelete = File(workDir, "to_delete.txt").apply { writeText("trash me") }

        // Move to trash
        val moved = recycleBinManager.moveToTrash(fileToDelete.absolutePath)
        assertTrue(moved)
        assertFalse(fileToDelete.exists())

        val trashList = recycleBinManager.listTrashItems()
        assertEquals(1, trashList.size)
        val item = trashList.first()
        assertEquals("to_delete.txt", item.fileName)
        assertEquals(fileToDelete.absolutePath, item.originalPath)

        // Restore from trash
        val restored = recycleBinManager.restoreFromTrash(item.id)
        assertTrue(restored)
        assertTrue(fileToDelete.exists())
        assertEquals("trash me", fileToDelete.readText())
        assertEquals(0, recycleBinManager.listTrashItems().size)

        // Move to trash again and permanently delete
        recycleBinManager.moveToTrash(fileToDelete.absolutePath)
        val trashList2 = recycleBinManager.listTrashItems()
        val permDeleted = recycleBinManager.permanentlyDelete(trashList2.first().id)
        assertTrue(permDeleted)
        assertEquals(0, recycleBinManager.listTrashItems().size)
    }

    @Test
    fun testArchiveCreateExtractAndZipSlipDefense() = runBlocking {
        val folderToZip = File(workDir, "zipSource").apply { mkdirs() }
        File(folderToZip, "doc.txt").writeText("Archive test doc")
        val sub = File(folderToZip, "sub").apply { mkdirs() }
        File(sub, "data.json").writeText("{\"key\":\"value\"}")

        val targetZip = File(workDir, "output.zip")

        // 1. Create zip
        val createProgress = archiveManager.createZip(listOf(folderToZip.absolutePath), targetZip.absolutePath).toList()
        assertTrue(createProgress.any { it is OperationProgress.Completed })
        assertTrue(targetZip.exists() && targetZip.length() > 0)

        // 2. List zip entries
        val entries = archiveManager.listZipEntries(targetZip.absolutePath)
        assertTrue(entries.any { it.name == "doc.txt" })
        assertTrue(entries.any { it.name == "data.json" })

        // 3. Extract zip
        val extractDir = File(workDir, "extracted")
        val extractProgress = archiveManager.extractZip(targetZip.absolutePath, extractDir.absolutePath).toList()
        assertTrue(extractProgress.any { it is OperationProgress.Completed })
        assertTrue(File(extractDir, "doc.txt").exists() || File(extractDir, "zipSource/doc.txt").exists())

        // 4. Zip Slip Vulnerability Defense test
        val maliciousZip = File(workDir, "malicious.zip")
        ZipOutputStream(FileOutputStream(maliciousZip)).use { zos ->
            // Entry trying to escape target directory
            val slipEntry = ZipEntry("../../escaped_exploit.txt")
            zos.putNextEntry(slipEntry)
            zos.write("Exploit content".toByteArray())
            zos.closeEntry()
        }

        val maliciousTargetDir = File(workDir, "safe_target").apply { mkdirs() }
        val slipProgress = archiveManager.extractZip(maliciousZip.absolutePath, maliciousTargetDir.absolutePath).toList()

        // Verify that Zip Slip was caught and emitted as Error
        val hasError = slipProgress.any { it is OperationProgress.Error && it.message.contains("Zip Slip", ignoreCase = true) }
        assertTrue("Zip Slip attack should be detected and aborted", hasError)

        // Verify malicious file was NOT written outside
        val escapedFile = File(workDir, "escaped_exploit.txt")
        assertFalse("Escaped file must not exist on disk", escapedFile.exists())
    }

    @Test
    fun testStorageAnalyticsAndFindDuplicates() = runBlocking {
        val testDataDir = File(workDir, "analytics_test").apply { mkdirs() }
        val f1 = File(testDataDir, "img1.png").apply { writeText("Image identical bytes 1234567890") }
        val f2 = File(testDataDir, "img2.png").apply { writeText("Image identical bytes 1234567890") } // exact duplicate
        val f3 = File(testDataDir, "doc.txt").apply { writeText("Unique document text") }

        // Analyze storage
        val report = analyticsRepo.analyzeStorage(testDataDir.absolutePath)
        assertNotNull(report)
        assertTrue(report.categories.isNotEmpty())
        val imageCategory = report.categories.find { it.category == FileCategory.IMAGE }
        assertNotNull(imageCategory)
        assertTrue(imageCategory!!.fileCount >= 2)

        // Find duplicates
        val duplicateMaps = analyticsRepo.findDuplicates(testDataDir.absolutePath).toList()
        val finalMap = duplicateMaps.lastOrNull() ?: emptyMap()
        assertEquals(1, finalMap.size)
        val duplicateList = finalMap.values.first()
        assertEquals(2, duplicateList.size)
    }

    @Test
    fun testClipboardRepositoryPersistenceAndOperations() = runBlocking {
        val clipDir = tempFolder.newFolder("clip_test")
        val repo = ClipboardRepositoryImpl(baseDir = clipDir)

        // Initial state should be empty
        assertEquals(0, repo.getHistory().size)

        // Add small text clip
        val smallClip = ClipboardItem(
            content = "Hello LAN world!",
            type = ClipboardType.TEXT,
            source = "Android Phone"
        )
        assertFalse("Small clip should not be marked as large", smallClip.isLarge)
        val added1 = repo.addItem(smallClip)
        assertEquals(1, repo.getHistory().size)
        assertEquals("Hello LAN world!", repo.getHistory()[0].content)

        // Add large clip (e.g. > 500KB)
        val largeText = "A".repeat(500 * 1024 + 10)
        val largeClip = ClipboardItem(
            content = largeText,
            type = ClipboardType.TEXT,
            source = "Web Browser"
        )
        assertTrue("Large clip (>500KB) should be flagged isLarge", largeClip.isLarge)
        repo.addItem(largeClip)
        assertEquals(2, repo.getHistory().size)
        // Verify newest is first
        assertEquals(largeClip.id, repo.getHistory()[0].id)

        // Verify disk persistence by instantiating a fresh repo instance
        val reloadedRepo = ClipboardRepositoryImpl(baseDir = clipDir)
        val loadedHistory = reloadedRepo.getHistory()
        assertEquals(2, loadedHistory.size)
        assertEquals(largeClip.id, loadedHistory[0].id)
        assertEquals(added1.id, loadedHistory[1].id)

        // Delete single item
        val deleteSuccess = reloadedRepo.deleteItem(added1.id)
        assertTrue(deleteSuccess)
        assertEquals(1, reloadedRepo.getHistory().size)

        // Clear all
        val clearSuccess = reloadedRepo.clearAll()
        assertTrue(clearSuccess)
        assertEquals(0, reloadedRepo.getHistory().size)

        // Verify disk was also cleared
        val finalCheckRepo = ClipboardRepositoryImpl(baseDir = clipDir)
        assertEquals(0, finalCheckRepo.getHistory().size)
    }

    @Test
    fun testActionLogRepositoryPersistenceAndOperations() = runBlocking {
        val logDir = tempFolder.newFolder("log_test")
        val repo = ActionLogRepositoryImpl(baseDir = logDir)

        // Initial state should be empty
        assertEquals(0, repo.getLogs().size)

        // Log various actions
        repo.logAction("DOWNLOAD", "report.pdf downloaded", "Client: 192.168.1.5")
        repo.logAction("UPLOAD", "photo.jpg uploaded", "Size: 4.2 MB")
        repo.logAction("CLIPBOARD_SYNC", "Text clip copied to device", "52 chars")

        val logs = repo.getLogs()
        assertEquals(3, logs.size)
        // Newest should be first
        assertEquals("CLIPBOARD_SYNC", logs[0].actionType)
        assertEquals("UPLOAD", logs[1].actionType)
        assertEquals("DOWNLOAD", logs[2].actionType)

        // Verify disk persistence with new instance
        val reloadedRepo = ActionLogRepositoryImpl(baseDir = logDir)
        val reloadedLogs = reloadedRepo.getLogs()
        assertEquals(3, reloadedLogs.size)
        assertEquals("CLIPBOARD_SYNC", reloadedLogs[0].actionType)

        // Clear logs
        val cleared = reloadedRepo.clearLogs()
        assertTrue(cleared)
        assertEquals(0, reloadedRepo.getLogs().size)

        // Verify disk is cleared
        val finalRepo = ActionLogRepositoryImpl(baseDir = logDir)
        assertEquals(0, finalRepo.getLogs().size)
    }

    @Test
    fun testListCategoryAndRecentFilesSearchSubfolders() = runBlocking {
        fun file(path: String, modified: Long) = File(workDir, path).apply {
            parentFile?.mkdirs()
            writeText("x")
            setLastModified(modified)
        }
        file("Pictures/Trip/beach.jpg", 3_000_000L)
        file("DCIM/cat.png", 1_000_000L)
        file("notes.txt", 2_000_000L)
        file("Android/data/cache.jpg", 9_000_000L)
        file(".hidden/secret.jpg", 9_000_000L)

        assertEquals(
            listOf("beach.jpg", "cat.png"),
            fileRepo.listCategory(workDir.path, FileCategory.IMAGE, sortOption = SortOption.NAME_ASC).map { it.name }
        )
        assertEquals(
            listOf("beach.jpg", "notes.txt"),
            fileRepo.recentFiles(workDir.path, limit = 2).map { it.name }
        )
    }

    @Test
    fun aFolderListHasTheSameFactsAsTheFiles() {
        val folder = File(workDir, "list").apply { mkdirs() }
        File(folder, "b.txt").apply { writeText("four"); setLastModified(5_000_000L) }
        File(folder, "A.txt").writeText("1")
        File(folder, "z folder").mkdirs()
        File(folder, "हिंदी.txt").writeText("x")

        val list = FileFacts.list(folder)!!
        assertEquals(listOf("z folder", "A.txt", "b.txt", "हिंदी.txt"), list.map { it.name })
        for (facts in list) {
            assertEquals(facts.file.isDirectory, facts.isDirectory)
            assertEquals(if (facts.isDirectory) 0L else facts.file.length(), facts.size)
            assertEquals(facts.file.lastModified() / 1000, facts.modified / 1000)
        }
        assertEquals("b.txt", FileFacts.list(folder, compareByDescending { it.size })!![1].name)
        assertEquals(0L, FileFacts.of(File(folder, "gone")).size)
        assertEquals(null, FileFacts.list(File(folder, "A.txt")))
    }

    @Test
    fun aWalkFindsEverythingItMayAndCanBeStopped() {
        val top = File(workDir, "walk")
        for (n in 1..250) File(top, "d$n/sub").apply { mkdirs() }.resolve("f$n.txt").writeText("x")
        File(top, "closed/secret.txt").apply { parentFile!!.mkdirs() }.writeText("x")

        val found = FileFacts.walk(top, enter = { it.name != "closed" }, onProgress = {}, keep = { it.extension == "txt" })
        assertEquals((1..250).map { "f$it.txt" }.toSet(), found.map { it.name }.toSet())
        assertEquals(250, found.size)

        val stopped = runCatching {
            FileFacts.walk(top, enter = { true }, onProgress = { throw InterruptedException() }, keep = { true })
        }
        assertTrue(stopped.exceptionOrNull() is InterruptedException)
    }
}
