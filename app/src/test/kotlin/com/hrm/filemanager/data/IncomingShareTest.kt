package com.hrm.filemanager.data

import com.hrm.filemanager.server.ScreenshotSync
import com.hrm.filemanager.server.UploadLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CancellationException

class IncomingShareTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun namesFromOtherAppsCannotLeaveTheFolder() {
        assertEquals("passwd", IncomingShare.safeName("../../etc/passwd", null))
        assertEquals("evil.txt", IncomingShare.safeName("..\\..\\evil.txt", "txt"))
        assertEquals("shared.png", IncomingShare.safeName("..", "png"))
        assertEquals("shared.pdf", IncomingShare.safeName(null, "pdf"))
        assertEquals("a_b.jpg", IncomingShare.safeName("a:b", "jpg"))
        assertEquals("फ़ोटो.jpg", IncomingShare.safeName("फ़ोटो.jpg", "jpg"))
    }

    @Test
    fun savedFilesNeverReplaceOneAndCancellingLeavesNothing() {
        val folder = File(temp.root, "HRM_Shared")
        assertEquals("a.txt", IncomingShare.save("1".byteInputStream(), folder, "a.txt") { true }.name)
        assertEquals("a (1).txt", IncomingShare.save("2".byteInputStream(), folder, "a.txt") { true }.name)
        try {
            IncomingShare.save(ByteArray(2_000_000).inputStream(), folder, "big.bin") { done -> done < 500_000 }
            fail("not cancelled")
        } catch (_: CancellationException) {}
        assertEquals(listOf("a (1).txt", "a.txt"), folder.list()!!.sorted())
        assertEquals("1", File(folder, "a.txt").readText())
    }

    @Test
    fun longNamesAreCutToWhatAndroidCanStore() {
        val name = IncomingShare.safeName("फ़ोटो 😀 ".repeat(40) + ".jpg", "jpg")
        assertTrue(name, name.endsWith(".jpg") && name.toByteArray().size in 150..200)
        assertEquals(name, IncomingShare.save("1".byteInputStream(), temp.root, name) { true }.name)
        assertEquals("a.b long title.", IncomingShare.safeName("a.b long title.", "txt"))
    }

    @Test
    fun aCancelledShareLeavesNoFiles() {
        val folder = File(temp.root, "12 files")
        try {
            IncomingShare.copyAll(List(12) { "$it.txt" }, folder) { name ->
                IncomingShare.save("1".byteInputStream(), folder, name) { name != "8.txt" }
            }
            fail("not cancelled")
        } catch (_: CancellationException) {}
        assertFalse(folder.exists())
    }

    @Test
    fun onlyTheUsersFilesCountAsSharedStorage() {
        for (path in listOf("/storage/emulated/0/a.txt", "/mnt/media_rw/1234/a.txt")) assertTrue(path, IncomingShare.isSharedStorage(path))
        for (path in listOf("", "/proc/12/maps", "/dev/zero", "/data/user_de/0/com.hrm.filemanager/x")) assertFalse(path, IncomingShare.isSharedStorage(path))
    }

    @Test
    fun recognisesScreenshotsOfDifferentPhones() {
        val storage = "/storage/emulated/0"
        for (path in listOf(
            "Pictures/Screenshots/Screenshot_20260101-120000.png", "DCIM/Screenshots/Screenshot_2026-01-01-12-00-00-123_com.app.jpg",
            "Pictures/Screenshots/com.app/IMG_1.png", "DCIM/screenshots/1.png", "Pictures/Screenshot_1.png", "Pictures/截屏/1.png"
        )) assertTrue(path, ScreenshotSync.isScreenshot("$storage/$path"))
        for (path in listOf("DCIM/Camera/IMG_1.jpg", "Download/Screenshot_1.png", "Pictures/Screenshots/.pending-1-Screenshot.png")) {
            assertFalse(path, ScreenshotSync.isScreenshot("$storage/$path"))
        }
    }

    @Test
    fun aBurstOfUploadsIsLoggedOnce() {
        val lines = mutableListOf<String>()
        val log = UploadLog { description, _ -> lines.add(description) }
        repeat(500) { log.add(File("/x/Trip/$it.txt"), File("/x")) }
        log.add(File("/y/one.txt"), File("/y"))
        log.close()
        assertEquals(listOf("Uploaded 500 files", "Uploaded one.txt"), lines)
    }
}
