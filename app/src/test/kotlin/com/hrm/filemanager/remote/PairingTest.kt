package com.hrm.filemanager.remote

import com.hrm.filemanager.remote.PairingGate.Answer
import com.hrm.filemanager.remote.PairingGate.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PairingTest {

    @get:Rule
    val folder = TemporaryFolder()

    private var now = 1_000_000L
    private val gate = PairingGate { now }

    private fun ask(address: String = "a") = gate.ask(address, "Chrome on Linux")
    private fun asked(address: String = "a") = (ask(address) as Result.Asked).request

    @Test
    fun aYesIsGivenOutOnce() {
        val request = asked()
        assertTrue(request.code.matches(Regex("[0-9]{4}")))
        assertEquals(Answer.WAITING, gate.poll(request.id).first)
        assertTrue(gate.answer(request.id, true))
        assertEquals(Answer.EXPIRED, gate.poll("other").first)
        assertEquals(Answer.ALLOWED, gate.poll(request.id).first)
        assertEquals(Answer.EXPIRED, gate.poll(request.id).first)
    }

    @Test
    fun anOldRequestCannotBeAllowed() {
        val old = asked()
        val new = asked()
        assertFalse("the user looks at the new code", gate.answer(old.id, true))
        now += PairingGate.LIFETIME_MS
        assertFalse(gate.answer(new.id, true))
        assertEquals(Answer.EXPIRED, gate.poll(new.id).first)
    }

    @Test
    fun anotherBrowserCannotReplaceTheQuestion() {
        val first = asked("a")
        assertTrue(ask("b") is Result.Refused)
        assertEquals(first, gate.waiting)
        now += PairingGate.LIFETIME_MS
        assertTrue(ask("b") is Result.Asked)
    }

    @Test
    fun aDeviceWithManyAddressesCannotFloodThePhone() {
        repeat(PairingGate.MAX_TOTAL) { gate.answer(asked("address $it").id, false) }
        assertTrue(ask("one more") is Result.Refused)
        now += 11 * 60_000L
        assertTrue(ask("one more") is Result.Asked)
    }

    @Test
    fun aNoBlocksForAWhileAndLongerTheSecondTime() {
        val first = asked()
        gate.answer(first.id, false)
        assertEquals(Answer.DENIED, gate.poll(first.id).first)
        assertEquals(60, (ask() as Result.Refused).waitSeconds)
        assertTrue("others may still ask", ask("b") is Result.Asked)
        now += 2 * 60_000
        gate.answer(asked().id, false)
        assertEquals(15 * 60, (ask() as Result.Refused).waitSeconds)
    }

    @Test
    fun fiveQuestionsInTenMinutes() {
        repeat(PairingGate.MAX_PER_ADDRESS) { asked() }
        assertTrue(ask() is Result.Refused)
        now += 10 * 60_000L + 1
        assertTrue(ask() is Result.Asked)
    }

    @Test
    fun anAllowedBrowserDoesNotUseUpTheQuestions() {
        repeat(3 * PairingGate.MAX_PER_ADDRESS) { gate.answer(asked().id, true) }
    }

    @Test
    fun approvedBrowsersAreRememberedWithoutTheirSecret() {
        val file = File(folder.root, "browsers.json")
        val token = ApprovedBrowsers(file).approve("Chrome on Linux", 5)
        assertFalse(file.readText().contains(token))

        val again = ApprovedBrowsers(file)
        val browser = again.find(token)
        assertNotNull(browser)
        assertNull(again.find(null))
        assertNull(again.find(""))
        assertNull(again.find(token.dropLast(1)))
        assertNull("the stored hash is no secret", again.find(browser!!.tokenHash))

        again.remove(browser.id)
        assertNull(again.find(token))
        assertNull(ApprovedBrowsers(file).find(token))
    }

    @Test
    fun aBrokenFileOnlyMeansAskingAgain() {
        val file = File(folder.root, "browsers.json").apply { writeText("[{") }
        assertTrue(ApprovedBrowsers(file).browsers.value.isEmpty())
    }

    @Test
    fun browsersGetASafeShortName() {
        assertEquals("Chrome on Linux", RemoteApi.describe("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0 Safari/537.36"))
        assertEquals("Edge on Windows", RemoteApi.describe("Mozilla/5.0 (Windows NT 10.0) Chrome/141.0 Safari/537.36 Edg/141.0"))
        assertEquals("Firefox on Mac", RemoteApi.describe("Mozilla/5.0 (Macintosh; Intel Mac OS X 10.15) Firefox/140.0"))
        assertEquals("A browser", RemoteApi.describe("Tap Allow now!"))
    }
}
