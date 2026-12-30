package com.hrm.filemanager.control

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Needs an unlocked English phone. Starting a test force-stops the app, and Android then switches its
 * accessibility service off, so switch it on right after the start:
 * `adb shell settings put secure enabled_accessibility_services <app id>/com.hrm.filemanager.control.HrmAccessibilityService`
 */
class PhoneControlTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val link = PhoneControl.control(context)
    private val liveLink = PhoneControl.live(context)
    private lateinit var control: IControlService
    private lateinit var live: ILiveControl

    @Before
    fun connect() {
        control = link.await()!!
        repeat(50) { if (!control.state.getBoolean("enabled")) SystemClock.sleep(200) }
        assumeTrue("Switch the accessibility service on", control.state.getBoolean("enabled"))
        assertEquals(PhoneControl.Status.READY, PhoneControl.status(context))
        live = liveLink.await()!!
        control.wakeUp()
        control.performGlobal(IControlService.GLOBAL_HOME)
        settle()
    }

    @After
    fun disconnect() {
        link.close()
        liveLink.close()
    }

    /** Actions need a moment before they show. */
    private fun settle() {
        SystemClock.sleep(400)
        control.waitForIdle(400, 5000)
    }

    private fun read(): JSONObject {
        val start = SystemClock.elapsedRealtime()
        val bytes = PhoneControl.readAll(control.readScreen()!!)
        Log.i("PhoneControlTest", "readScreen: ${bytes.size} bytes in ${SystemClock.elapsedRealtime() - start} ms")
        Log.d("PhoneControlScreen", String(bytes))
        return JSONObject(String(bytes))
    }

    private fun nodes(screen: JSONObject): List<JSONObject> {
        val windows = screen.getJSONArray("windows")
        return (0 until windows.length()).flatMap { w ->
            val nodes = windows.getJSONObject(w).getJSONArray("nodes")
            (0 until nodes.length()).map { nodes.getJSONObject(it) }
        }
    }

    private fun find(text: String): JSONObject? = nodes(read()).find { it.optString("text").startsWith(text) || it.optString("desc").startsWith(text) }

    private fun openSettings() {
        assertEquals(IControlService.RESULT_OK, control.openIntent(Intent(android.provider.Settings.ACTION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK)))
        val deadline = SystemClock.elapsedRealtime() + 8000
        while (control.state.getString("package") != "com.android.settings") {
            assertTrue("Settings did not open", SystemClock.elapsedRealtime() < deadline)
            control.waitForChange(control.state.getInt("changes"), 500)
        }
        control.waitForIdle(400, 5000)
    }

    @Test
    fun readsTheScreenAndClicksByText() {
        openSettings()
        val item = find("Display") ?: run {
            control.performGesture(IControlService.GESTURE_SWIPE, floatArrayOf(500f, 1600f, 500f, 900f), 400)
            settle()
            find("Display")
        }
        assertNotNull(item)
        assertEquals("the id stays the same", item!!.getInt("id"), find("Display")!!.getInt("id"))
        val before = control.state.getInt("changes")
        assertEquals(IControlService.RESULT_OK, control.performNodeAction(item.getInt("id"), IControlService.NODE_CLICK, null))
        assertEquals(IControlService.RESULT_OK, control.waitForChange(before, 3000))
        control.waitForIdle(400, 5000)
        assertNotNull(find("Navigate up"))
        assertEquals(IControlService.RESULT_STALE, control.performNodeAction(item.getInt("id"), IControlService.NODE_CLICK, null))
    }

    @Test
    fun picturesHaveTheAskedSize() {
        val info = Bundle()
        val start = SystemClock.elapsedRealtime()
        repeat(3) {
            val picture = PhoneControl.readAll(control.takeScreenshot(800, IControlService.FORMAT_JPEG, 70, info)!!)
            assertEquals(0xFF.toByte(), picture[0])
        }
        Log.i("PhoneControlTest", "3 pictures in ${SystemClock.elapsedRealtime() - start} ms")
        assertEquals(800, info.getInt("height"))
        assertEquals(control.state.getInt("height"), info.getInt("screenHeight"))
    }

    @Test
    fun liveDragMovesTheContentBeforeTheFingerIsLifted() {
        openSettings()
        val before = control.state.getInt("changes")
        val top = { nodes(read()).filter { it.has("text") }.map { it.getString("text") } }
        val first = top()
        live.touch(ILiveControl.TOUCH_DOWN, 0, 500f, 1700f)
        for (y in 1690 downTo 900 step 20) {
            live.touch(ILiveControl.TOUCH_MOVE, 0, 500f, y.toFloat())
            SystemClock.sleep(8)
        }
        assertEquals(IControlService.RESULT_OK, control.waitForChange(before, 1000))
        SystemClock.sleep(200)
        assertFalse("scrolled while still pressed", first == top())
        live.touch(ILiveControl.TOUCH_UP, 0, 500f, 900f)
        settle()
        val after = top()
        live.scroll(500f, 1200f, 0f, -600f)
        SystemClock.sleep(700)
        assertFalse("the wheel scrolls too", after == top())
    }

    @Test
    fun typesIntoAField() {
        openSettings()
        val search = nodes(read()).first { it.optString("text").startsWith("Search") || it.optString("res") == "search_action_bar" }
        control.performNodeAction(search.getInt("id"), IControlService.NODE_CLICK, null)
        settle()
        repeat(50) { if (!control.state.getBoolean("editing")) SystemClock.sleep(100) }
        assertEquals(IControlService.RESULT_OK, control.typeText("नमस्ते Käse 😀x"))
        SystemClock.sleep(150) // The keyboard app reacts to every change too.
        assertEquals(IControlService.RESULT_OK, control.pressKey(android.view.KeyEvent.KEYCODE_DEL, 0))
        SystemClock.sleep(500)
        assertTrue(nodes(read()).any { it.optString("text") == "नमस्ते Käse 😀" })
    }

    /** Each text is sent at once after the focus moved, without waiting for the field. */
    @Test
    fun typesIntoSeveralFieldsInARow() {
        val intent = Intent(Intent.ACTION_INSERT, android.provider.ContactsContract.Contacts.CONTENT_URI)
        assertEquals(IControlService.RESULT_OK, control.openIntent(intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)))
        settle()
        val texts = mapOf("First name" to "नमस्ते Käse", "Last name" to "山田 😀", "Phone" to "2025550123")
        repeat(2) { round ->
            for ((label, text) in texts) {
                val field = nodes(read()).first { node ->
                    val shown = node.optString("text")
                    node.optString("hint").startsWith(label) || shown.startsWith(label) || shown.filter { it.isLetterOrDigit() } == text.filter { it.isLetterOrDigit() }
                }
                assertEquals(IControlService.RESULT_OK, control.performNodeAction(field.getInt("id"), IControlService.NODE_CLICK, null))
                if (round == 0) assertEquals(IControlService.RESULT_OK, control.typeText(text))
            }
        }
        SystemClock.sleep(500)
        val shown = nodes(read()).map { it.optString("text") }
        Log.i("PhoneControlTest", "fields: $shown")
        assertTrue("$shown", "नमस्ते Käse" in shown && "山田 😀" in shown)
        assertTrue("the app formats the number: $shown", shown.any { it != "2025550123" && it.filter(Char::isDigit) == "2025550123" })
        repeat(2) { control.performGlobal(IControlService.GLOBAL_BACK) }
    }

    @Test
    fun dragPicksUpAnIconOnTheHomeScreen() {
        val icon = find("Gmail")!!
        val b = icon.getJSONArray("bounds")
        val x = (b.getInt(0) + b.getInt(2)) / 2f
        val y = (b.getInt(1) + b.getInt(3)) / 2f
        assertEquals(IControlService.RESULT_OK, control.performGesture(IControlService.GESTURE_DRAG, floatArrayOf(x, y, x, y - 500), 0))
        settle()
        val moved = find("Gmail")!!.getJSONArray("bounds")
        assertTrue("moved up", moved.getInt(1) < b.getInt(1) - 100)
        control.performGesture(IControlService.GESTURE_DRAG, floatArrayOf(x, y - 500, x, y), 0)
        settle()
    }

    @Test
    fun cancelEndsAGestureAndAWait() {
        val start = SystemClock.elapsedRealtime()
        Thread {
            SystemClock.sleep(500)
            control.cancelAll()
        }.start()
        val result = control.performGesture(IControlService.GESTURE_LONG_PRESS, floatArrayOf(500f, 5f), 10_000)
        assertEquals(IControlService.RESULT_FAILED, result)
        assertTrue(SystemClock.elapsedRealtime() - start < 3000)
    }

    @Test
    fun opensAWebAddressFromTheBackground() {
        val result = control.openIntent(Intent(Intent.ACTION_VIEW, Uri.parse("tel:123")))
        assertEquals(IControlService.RESULT_OK, result)
    }
}
