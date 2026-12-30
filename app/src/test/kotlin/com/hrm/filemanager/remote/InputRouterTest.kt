package com.hrm.filemanager.remote

import com.hrm.filemanager.control.ILiveControl
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InputRouterTest {

    private val calls = ArrayList<String>()
    private val live = object : ILiveControl.Default() {
        override fun touch(action: Int, pointer: Int, x: Float, y: Float) {
            calls += "${listOf("down", "move", "up", "cancel")[action]} $pointer ${x.toInt()} ${y.toInt()}"
        }

        override fun scroll(x: Float, y: Float, dx: Float, dy: Float) {
            calls += "scroll ${dx.toInt()} ${dy.toInt()}"
        }

        override fun text(text: String) {
            calls += "text $text"
        }

        override fun key(keyCode: Int, metaState: Int) {
            calls += "key $keyCode $metaState"
        }
    }
    private val router = InputRouter { live }

    private fun send(json: String) = router.handle(JSONObject(json))

    @Test
    fun movesThatArriveInTheWrongOrderAreDropped() {
        router.handleMove("4 0 1 1") // Overtook the press
        send("""{"t":"down","i":0,"n":3,"x":10,"y":20}""")
        router.handleMove("6 0 12 22")
        router.handleMove("5 0 11 21")
        router.handleMove("7 0 13 23")
        send("""{"t":"up","i":0,"x":14,"y":24}""")
        router.handleMove("8 0 99 99")
        assertEquals(listOf("down 0 10 20", "move 0 12 22", "move 0 13 23", "up 0 14 24"), calls)
    }

    @Test
    fun aLateMoveOfTheLastStrokeDoesNotTouchTheNextOne() {
        send("""{"t":"down","i":0,"n":1,"x":1,"y":1}""")
        send("""{"t":"up","i":0,"x":1,"y":1}""")
        send("""{"t":"down","i":0,"n":5,"x":500,"y":500}""")
        router.handleMove("3 0 2 2")
        assertEquals(3, calls.size)
    }

    @Test
    fun severalFingersMoveTogether() {
        send("""{"t":"down","i":0,"n":1,"x":1,"y":1}""")
        send("""{"t":"down","i":1,"n":2,"x":5,"y":5}""")
        calls.clear()
        router.handleMove("3 0 2 2 1 6 6")
        assertEquals(listOf("move 0 2 2", "move 1 6 6"), calls)
    }

    @Test
    fun brokenMovesAreIgnored() {
        send("""{"t":"down","i":0,"n":1,"x":1,"y":1}""")
        calls.clear()
        for (bad in listOf("", "2", "2 0 1", "x 0 1 1", "2 y 1 1", "2 0 1 z", "2 0 1 1 1")) router.handleMove(bad)
        assertTrue(calls.toString(), calls.isEmpty())
    }

    @Test
    fun losingTheBrowserLetsGoOnce() {
        router.cancel()
        assertTrue(calls.isEmpty())
        send("""{"t":"down","i":0,"n":1,"x":1,"y":1}""")
        router.cancel()
        router.cancel()
        send("""{"t":"up","i":0,"x":1,"y":1}""")
        assertEquals(listOf("down 0 1 1", "cancel 0 0 0"), calls)
    }

    @Test
    fun keysAndText() {
        send("""{"t":"key","k":"a","m":4096}""")
        send("""{"t":"key","k":"Enter","m":65535}""")
        send("""{"t":"key","k":"Power","m":0}""")
        send("""{"t":"text","s":"नमस्ते 👋"}""")
        send("""{"t":"wheel","x":1,"y":1,"dx":0,"dy":120}""")
        assertEquals(listOf("key 29 4096", "key 66 4097", "text नमस्ते 👋", "scroll 0 120"), calls)
    }

    @Test
    fun otherMessagesAreLeftToTheEngine() {
        assertFalse(send("""{"t":"pin","k":1}"""))
        assertFalse(send("""{"t":"take"}"""))
        assertTrue(calls.isEmpty())
    }

    @Test
    fun nothingHappensWhileControlIsOff() {
        val off = InputRouter { null }
        assertTrue(off.handle(JSONObject("""{"t":"down","i":0,"n":1,"x":1,"y":1}""")))
        off.handleMove("2 0 1 1")
        off.cancel()
    }
}
