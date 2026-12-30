package com.hrm.filemanager.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ZipToolsTest {

    @get:Rule
    val temp = TemporaryFolder()
    private lateinit var dir: File
    private val go = ZipTools.Progress { _, _, _ -> true }

    @Before
    fun setUp() {
        dir = temp.newFolder("work").canonicalFile
    }

    private fun zip(name: String, vararg entries: Pair<String, String>) = File(dir, name).apply {
        ZipOutputStream(outputStream()).use { out ->
            for ((path, content) in entries) {
                out.putNextEntry(ZipEntry(path))
                out.write(content.toByteArray())
                out.closeEntry()
            }
        }
    }

    @Test
    fun unsafePathsAreBlockedAndNothingIsLeftBehind() {
        val evil = zip("evil.zip", "ok.txt" to "ok", "../../escaped.txt" to "x")
        assertThrows(SecurityException::class.java) { ZipTools.extract(evil, dir, null, go) }
        assertEquals(listOf("evil.zip"), dir.list()!!.toList())
        assertFalse(File(dir.parentFile, "escaped.txt").exists())
        assertThrows(SecurityException::class.java) { ZipTools.extract(zip("up.zip", "../x.txt" to "x"), dir, listOf(".."), go) }
    }

    @Test
    fun extractingTwiceKeepsBothCopies() {
        val archive = zip("photos.zip", "a.txt" to "1")
        assertEquals("photos", ZipTools.extract(archive, dir, null, go).single().name)
        assertEquals("photos (1)", ZipTools.extract(archive, dir, null, go).single().name)
    }

    @Test
    fun oneFolderCanBeExtracted() {
        val archive = zip("a.zip", "x/keep/1.txt" to "1", "x/keep/deep/2.txt" to "2", "x/keepsake.txt" to "no")
        val created = ZipTools.extract(archive, dir, listOf("x/keep"), go).single()
        assertEquals(File(dir, "keep"), created)
        assertEquals("2", File(dir, "keep/deep/2.txt").readText())
        assertFalse(File(dir, "keepsake.txt").exists())
    }

    @Test
    fun cancellingRemovesPartialResults() {
        val archive = zip("a.zip", "1.txt" to "1", "2.txt" to "2")
        var calls = 0
        assertThrows(CancellationException::class.java) { ZipTools.extract(archive, dir, null) { _, _, _ -> ++calls < 3 } }
        assertThrows(CancellationException::class.java) { ZipTools.compress(listOf(archive), File(dir, "b.zip")) { _, _, _ -> false } }
        assertEquals(listOf("a.zip"), dir.list()!!.toList())
    }

    @Test
    fun notAZipGivesAClearError() {
        val fake = File(dir, "fake.zip").apply { writeText("not a zip") }
        val e = assertThrows(IOException::class.java) { ZipTools.list(fake, "") }
        assertTrue(e.message!!.contains("not a valid ZIP"))
    }
}
