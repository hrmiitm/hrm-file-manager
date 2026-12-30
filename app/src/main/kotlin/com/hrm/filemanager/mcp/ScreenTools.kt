package com.hrm.filemanager.mcp

import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Seeing and controlling the phone. Every action replies with the screen it led to. */
class ScreenTools(private val access: AgentAccess) {

    private companion object {
        const val QUIET_MS = 150
        const val SETTLE_MS = 1_500
        /** How long an action may take to show its first effect. */
        const val REACTION_MS = 300
        /** How long an app may take to start. */
        const val OPEN_MS = 5_000
        /** A link may open in the app that was already in front, which shows only as some change. */
        const val SAME_APP_MS = 2_000
        /** Between two screens there can be nothing to read for a moment. */
        const val EMPTY_MS = 1_500
        /** How long the user has the notifications for themselves. */
        const val SHADE_MS = 20_000L
        /** How long typed text may take to show up in its field. */
        const val ARRIVAL_MS = 800
        /** The value of a text field is read up to this length. */
        const val READABLE_VALUE = 4_000
        /** Things keep their refs while something else, such as a dialog, was on this many screens. */
        const val REMEMBERED_VIEWS = 5
        /** Android refuses accessibility screenshots that follow each other faster than this. */
        const val SCREENSHOT_GAP_MS = 340L
        /** An agent keeps the phone to itself for this long after its last action. */
        const val CONTROL_MS = 20_000L
        const val MAX_STEPS = 20
        const val MAX_TYPED = 50_000

        const val TARGET = """"ref":{"type":"string","description":"From the screen, such as e12"},
            "text":{"type":"string","description":"Instead of ref: the label"},
            "x":{"type":"integer"},"y":{"type":"integer","description":"Instead of ref: a position on the screen as listed"}"""
        const val OBSERVE = """"observe":{"type":"string","enum":["screen","both","none"],"description":"Reply with the new screen (default), also an image, or neither"}"""

        /** Words on things that spend, send or destroy. Misses icons and most languages, as the app tells the user. */
        val RISKY = Regex(
            """\b(pay|buy|purchase|order|checkout|subscribe|donate|transfer|send|post|publish|tweet|call|delete|remove|erase|uninstall|install|reset|unlink|deactivate|""" +
                """zahlen|bezahlen|kaufen|senden|löschen|pagar|comprar|enviar|eliminar|borrar|payer|acheter|envoyer|supprimer)\b""",
            RegexOption.IGNORE_CASE
        )
        val URL_SCHEMES = setOf("http", "https", "mailto", "tel", "sms", "geo", "market")
        /** These lead away from a blocked app, so they always work. */
        val LEAVING_KEYS = setOf(PhoneKey.BACK, PhoneKey.HOME, PhoneKey.RECENTS)
    }

    private class Action(
        val name: String,
        val properties: String,
        val required: List<String> = emptyList(),
        /** For the question to the user. */
        val describe: (JSONObject) -> String,
        val run: (ToolCall, JSONObject) -> String
    )

    private val phone get() = access.phone
    private val refs = AtomicInteger()

    @Volatile private var view: ScreenView? = null
    private val recentViews = ArrayDeque<ScreenView>()
    private var controller: Pair<Agent, Long>? = null
    private var lastScreenshot = 0L
    @Volatile private var labels: Pair<Map<String, String>, Long>? = null

    private val actions = listOf(
        Action(
            "tap", """$TARGET,"kind":{"type":"string","enum":["tap","double","long"],"description":"Default tap"}""",
            describe = { "${it.optString("kind", "tap").replace("long", "long-press").replace("double", "double-tap")} ${targetName(it)}" }, run = ::tap
        ),
        Action(
            "type",
            """"text":{"type":"string"},"ref":{"type":"string","description":"The field. Default: the focused one"},
                "clear":{"type":"boolean","description":"Replace what is there (needs ref)"},
                "submit":{"type":"boolean","description":"Press Enter afterwards"}""",
            listOf("text"),
            describe = { "type " + (if (item(it)?.node?.isPassword == true) "a password" else quoted(it.optString("text"))) + (if (it.has("ref")) " into ${targetName(it)}" else "") + if (it.optBoolean("submit")) " and press Enter" else "" },
            run = ::type
        ),
        Action(
            "scroll",
            """"direction":{"type":"string","enum":["down","up","left","right"],"description":"Where to look: down shows what is further down"},
                "ref":{"type":"string","description":"The list. Default: the largest one"},
                "until_text":{"type":"string","description":"Keep scrolling until this text shows"},
                "max":{"type":"integer","description":"At most this many times. Default 1, or 10 with until_text"}""",
            listOf("direction"), describe = { "scroll ${it.optString("direction")}" }, run = ::scroll
        ),
        Action(
            "key", """"key":{"type":"string","enum":[${PhoneKey.entries.joinToString { "\"${it.name.lowercase()}\"" }}]}""",
            listOf("key"), describe = { "press ${it.optString("key")}" }, run = ::key
        ),
        Action(
            "open",
            """"app":{"type":"string","description":"Name or package name"},"url":{"type":"string","description":"Instead of app: a web address, mailto:, tel:, sms:, geo: or market: link"}""",
            describe = { "open " + it.optString("app").ifEmpty { it.optString("url") }.take(200) }, run = ::open
        ),
        Action(
            "wait",
            """"text":{"type":"string","description":"Wait until this shows. Default: until anything changes"},
                "gone":{"type":"boolean","description":"Wait until the text is gone instead"},
                "timeout_ms":{"type":"integer","description":"Default 10000, at most 60000"}""",
            describe = { "wait" }, run = ::wait
        ),
        Action(
            "gesture",
            """"kind":{"type":"string","enum":["swipe","drag","zoom"],"description":"Default swipe. drag holds the first point before moving"},
                "points":{"type":"array","items":{"type":"array","items":{"type":"integer"}},"description":"[[x,y],[x,y],...]; for zoom only the centre"},
                "factor":{"type":"number","description":"For zoom: above 1 zooms in"},
                "duration_ms":{"type":"integer"}""",
            listOf("points"), describe = { it.optString("kind", "swipe") + " on the screen" }, run = ::gesture
        )
    ).associateBy { it.name }

    val tools: List<Tool> = listOf(
        Tool(
            "phone_screen", "See the screen",
            "Lists what is on the phone's screen: refs to act on, labels and positions. Fast and short; add an image only if the text is not enough.",
            """{"image":{"type":"boolean","description":"Also a picture"},
                "ref":{"type":"string","description":"Only details of this one"},
                "full":{"type":"boolean","description":"Long texts and lists in full"}}""",
            readOnly = true, openWorld = true, alwaysLoad = true, run = ::screen
        ),
        actionTool("tap", "Tap", "Taps something on the phone by ref, by its text, or by position.", destructive = true),
        actionTool("type", "Type text", "Types text into a field on the phone.", destructive = true),
        actionTool("scroll", "Scroll", "Scrolls on the phone, once or until a text shows."),
        actionTool("key", "Press key", "Presses a key on the phone: back, home, recents, enter and others."),
        actionTool("open", "Open app or link", "Opens an app or a link on the phone."),
        actionTool("gesture", "Swipe, drag, zoom", "Swipes, drags or zooms on the phone. For lists use phone_scroll.", destructive = true),
        Tool(
            "phone_do", "Several steps at once",
            "Does several steps on the phone in one call, which is much faster than one by one. Stops at the first step that fails and tells which one. " +
                "Example: [{\"do\":\"tap\",\"ref\":\"e4\"},{\"do\":\"type\",\"text\":\"hi\"},{\"do\":\"wait\",\"text\":\"Sent\"}]",
            """{"steps":{"type":"array","description":"Each has `do` and the arguments of that phone_ tool",
                "items":{"type":"object","properties":{"do":{"type":"string","enum":["tap","type","scroll","key","open","wait","gesture"]}},"required":["do"]}},
                $OBSERVE}""",
            listOf("steps"), destructive = true, openWorld = true, alwaysLoad = true, run = ::doSteps
        ),
        Tool(
            "phone_wait", "Wait for the screen", "Waits until a text shows or is gone on the phone, or until anything changes.",
            "{${actions.getValue("wait").properties},$OBSERVE}", readOnly = true, openWorld = true, alwaysLoad = true
        ) { call ->
            requireUnlocked()
            val done = wait(call, call.args)
            observe(call, done, call.args.optString("observe"))
        },
        Tool(
            "phone_apps", "List apps", "Lists the apps on the phone with their package names.",
            """{"query":{"type":"string","description":"Part of the name"}}""", readOnly = true, run = ::apps
        ),
        Tool(
            "phone_clipboard", "Clipboard",
            "Reads the phone's clipboard, or sets it when `text` is given. Android often refuses reading while HRM File Manager is not on screen.",
            """{"text":{"type":"string"}}""", run = ::clipboard
        )
    )

    private fun actionTool(name: String, title: String, description: String, destructive: Boolean = false): Tool {
        val action = actions.getValue(name)
        return Tool(
            "phone_$name", title, description, "{${action.properties},$OBSERVE}", action.required,
            destructive = destructive, openWorld = true, alwaysLoad = true
        ) { call -> act(call, listOf(action to call.args)) }
    }

    // ---- What an agent may see ----

    private fun requireUnlocked(): PhoneState {
        val state = phone.state()
        if (state.locked) throw ToolException("The phone is locked. Ask the user to unlock it; you cannot do that. File tools still work.")
        if (!state.interactive) phone.wake()
        return state
    }

    private fun label(packageName: String): String {
        val known = labels?.takeIf { System.nanoTime() - it.second < 60_000_000_000L }?.first
            ?: phone.apps().associate { it.packageName to it.label }.also { labels = it to System.nanoTime() }
        return known[packageName] ?: ""
    }

    private fun isBlocked(packageName: String) = access.isBlocked(packageName, label(packageName))

    private fun blocked(packageName: String) = ToolException(
        "$packageName is on the screen, and the user has blocked it for agents. Leave it with home or phone_open, or ask the user to do this part."
    )

    /** Reads the screen. Throws if the phone is locked or a blocked app is showing, even beside another one. */
    private fun look(): ScreenView {
        val last = view
        val end = System.nanoTime() + EMPTY_MS * 1_000_000L
        while (true) {
            val screen = phone.screen()
            if (screen.locked) requireUnlocked()
            // An app that is just starting does not say yet what it is, and it could be a blocked one.
            if (screen.windows.isEmpty() || screen.windows.any { it.type == "app" && it.app.isEmpty() }) {
                if (System.nanoTime() >= end) {
                    throw ToolException("An app on the screen does not say what it is, so agents may not use it. Leave it with home, or ask the user.")
                }
                phone.waitForChange(screen.changes, 100)
                continue
            }
            val now = read(screen)
            // An app that never has anything to read, such as a game, is only waited for once.
            val isBetweenScreens = now.screen.app.isEmpty() ||
                (now.isEmpty && (last == null || !last.isEmpty || last.screen.app != now.screen.app))
            if (!isBetweenScreens || System.nanoTime() >= end) return now
            phone.waitForChange(now.screen.changes, 100)
        }
    }

    private fun read(screen: PhoneScreen): ScreenView {
        if (screen.locked) requireUnlocked()
        val visible = mutableListOf<PhoneWindow>()
        for (window in screen.windows) {
            if (ScreenView.isKeyboard(window)) continue
            val app = window.app.ifEmpty { if (window.inFront) screen.app else "" }
            // Bars and pop-up notifications are never shown, as they can hold messages, codes and our own questions.
            if (app.isEmpty() || (app == BlockedApps.SYSTEM_UI && !window.inFront)) continue
            if (isBlocked(app)) throw blocked(app)
            visible += window
        }
        return synchronized(this) {
            ScreenView.of(screen, visible, recentViews, refs::incrementAndGet).also {
                view = it
                recentViews.addLast(it)
                if (recentViews.size > REMEMBERED_VIEWS) recentViews.removeFirst()
            }
        }
    }

    private fun picture(view: ScreenView): Screenshot {
        if (access.isAsking) throw ToolException("No image while the user is being asked something.")
        if (view.hasPassword) throw ToolException("No image, because a password field is on the screen.")
        if (view.hasNotification) throw ToolException("No image while a notification covers part of the screen. Try again in a few seconds.")
        if (view.hasRecents) throw ToolException("No image of the recent apps, because it can show blocked ones.")
        return synchronized(this) {
            val wait = lastScreenshot + SCREENSHOT_GAP_MS - System.nanoTime() / 1_000_000
            if (lastScreenshot != 0L && wait > 0) Thread.sleep(wait)
            try {
                phone.screenshot(ScreenView.LONG_SIDE)
            } finally {
                lastScreenshot = System.nanoTime() / 1_000_000
            }
        }.also {
            // Something else may have come up between reading the screen and taking the picture.
            if (requireUnlocked().app.isEmpty()) throw ToolException("No image, because the app on the screen is just changing. Try again.")
            val after = look()
            if (after.hasPassword || after.hasNotification || after.hasRecents) throw ToolException("No image, because the screen is just changing. Try again.")
            if (access.isAsking) throw ToolException("No image while the user is being asked something.")
        }
    }

    /** The reply to an action that worked, so a locked phone or a blocked app is only mentioned here. */
    private fun observe(call: ToolCall, done: String, what: String, settled: Boolean = true): ToolReply {
        if (what == "none") return ToolReply(done)
        val view = try {
            look()
        } catch (e: ToolException) {
            return ToolReply("$done\n${e.message}")
        }
        call.checkCancelled()
        return show(view, "$done\n" + view.render(settled, full = false), withImage = what == "both")
    }

    private fun show(view: ScreenView, text: String, withImage: Boolean): ToolReply {
        if (!withImage) return ToolReply(text)
        return try {
            ToolReply(text, picture(view))
        } catch (e: ToolException) {
            ToolReply("$text\n${e.message}")
        } catch (e: PhoneException) {
            ToolReply("$text\nNo image: ${e.message}")
        }
    }

    private fun screen(call: ToolCall): ToolReply {
        call.summary = "Read the screen" + if (call.args.optBoolean("image")) " with an image" else ""
        val state = requireUnlocked()
        if (call.args.has("ref")) {
            val (now, item) = fresh(parseRef(call.args.getString("ref")))
            return ToolReply(untrusted(now.describe(item, full = true)))
        }
        // Nothing to wait for if the screen is as the agent last saw it.
        val settled = state.changes == view?.screen?.changes || phone.waitForIdle(QUIET_MS, SETTLE_MS) != PhoneResult.TIMEOUT
        val view = look()
        return show(view, view.render(settled, call.args.optBoolean("full")), call.args.optBoolean("image"))
    }

    // ---- Doing things ----

    private fun doSteps(call: ToolCall): ToolReply {
        val steps = call.args.getJSONArray("steps")
        if (steps.length() !in 1..MAX_STEPS) throw ToolException("Give 1 to $MAX_STEPS steps.")
        // All steps are checked first, so that a typo in the last one does not leave the job half done.
        return act(call, List(steps.length()) { i ->
            val where = " in step ${i + 1}"
            val step = steps.optJSONObject(i) ?: throw ToolException("Step ${i + 1} must be an object.")
            val action = actions[step.optString("do")] ?: throw ToolException("Unknown `do`$where. Known: ${actions.keys.joinToString()}.")
            val args = JSONObject(step.toString()).apply { remove("do") }
            checkArguments(args, JSONObject("{${action.properties}}"), action.required, where)
            action to args
        })
    }

    private fun act(call: ToolCall, steps: List<Pair<Action, JSONObject>>): ToolReply {
        call.summary = "Phone: " + steps.joinToString { it.first.name }
        if (!access.phoneLock.tryLock(5, TimeUnit.SECONDS)) {
            throw ToolException("The phone is busy with another action, or the user is being asked something. Try again shortly.")
        }
        try {
            takeControl(call.agent)
        } catch (e: ToolException) {
            access.phoneLock.unlock()
            throw e
        }
        try {
            requireUnlocked()
            if (access.settings.value.ask == AskMode.ALWAYS) {
                access.ask("${call.agent.name} wants to " + steps.joinToString(", then ") { it.first.describe(it.second) })
            }
            val done = mutableListOf<String>()
            var settled = true
            for ((i, step) in steps.withIndex()) {
                val (action, args) = step
                call.checkCancelled()
                try {
                    val before = requireUnlocked()
                    done += action.run(call, args)
                    if (action.name != "wait") {
                        val changed = phone.waitForChange(before.changes, REACTION_MS) == PhoneResult.OK
                        settled = !changed || phone.waitForIdle(QUIET_MS, SETTLE_MS) != PhoneResult.TIMEOUT
                        if (!changed && i == steps.lastIndex) done += "nothing changed on the screen"
                    }
                } catch (e: ToolException) {
                    if (steps.size == 1) throw withScreen(call, e)
                    val before = if (i == 0) "Nothing was done." else "Steps 1 to $i were done."
                    throw withScreen(call, ToolException("Step ${i + 1} (${action.name}) failed: ${e.message}\n$before"))
                }
            }
            val summary = done.joinToString("; ").replaceFirstChar { it.uppercase() } + "."
            return observe(call, summary, call.args.optString("observe"), settled)
        } finally {
            controller = call.agent to System.nanoTime()
            access.phoneLock.unlock()
        }
    }

    /** A failed action also shows the screen, so the agent can go on without asking for it. */
    private fun withScreen(call: ToolCall, e: ToolException): ToolException = try {
        ToolException("${e.message}\n" + look().render(settled = true, full = false))
    } catch (_: ToolException) {
        e
    } catch (_: PhoneException) {
        e
    }.also { call.checkCancelled() }

    private fun takeControl(agent: Agent) {
        val (other, time) = controller ?: return
        val left = CONTROL_MS - (System.nanoTime() - time) / 1_000_000
        if (other.id != agent.id && left > 0) {
            throw ToolException("Another agent is controlling the phone. It is free ${left / 1000 + 1} seconds after that agent's last action.")
        }
    }

    private fun parseRef(text: String): Int =
        text.trim().removePrefix("e").toIntOrNull() ?: throw ToolException("\"$text\" is not a ref. Refs look like e12.")

    private fun item(args: JSONObject): ScreenView.Item? = args.optString("ref").ifEmpty { null }?.let { view?.byRef(parseRef(it)) }

    private fun targetName(args: JSONObject): String = when {
        args.has("ref") -> "\"${item(args)?.label?.ifEmpty { null } ?: args.optString("ref")}\""
        args.has("text") -> "\"${args.optString("text").take(100)}\""
        else -> "the point ${args.opt("x")},${args.opt("y")}"
    }

    /** For questions: says how much is left out, so that nothing is allowed unseen. */
    private fun quoted(text: String) = "\"${text.take(200)}\"" + if (text.length > 200) " (and ${text.length - 200} more characters)" else ""

    private fun PhoneResult.orFail(what: String) = when (this) {
        PhoneResult.OK -> Unit
        PhoneResult.UNSUPPORTED -> throw ToolException("This Android version cannot $what.")
        PhoneResult.NO_FOCUS -> throw ToolException("No text field has the focus. Tap one first, or give its ref.")
        PhoneResult.STALE -> throw ToolException("It is gone from the screen or shows something else now.")
        PhoneResult.FAILED, PhoneResult.TIMEOUT -> throw ToolException("The app or Android refused to $what.")
    }

    /** Finds the item for a ref on the screen as it is now. */
    private fun fresh(ref: Int): Pair<ScreenView, ScreenView.Item> =
        look().let { it to (it.byRef(ref) ?: throw ToolException("e$ref is gone from the screen.")) }

    private fun askIfRisky(call: ToolCall, label: String, what: String) {
        if (access.settings.value.ask == AskMode.RISKY && RISKY.containsMatchIn(label)) {
            access.ask("${call.agent.name} wants to $what \"${label.take(300)}\"")
            requireUnlocked()
        }
        call.checkCancelled()
    }

    /** The same for something at a place. The screen can change while the user reads the question. */
    private fun askIfRiskyAt(call: ToolCall, view: ScreenView, x: Int, y: Int, what: String) {
        val label = view.at(x, y)?.label.orEmpty()
        askIfRisky(call, label, what)
        if (!RISKY.containsMatchIn(label)) return
        val now = look()
        pixel(now, now.screen, (x * now.scale).toInt(), (y * now.scale).toInt())
        if (now.at(x, y)?.label != label) throw ToolException("Something else is there now. Look at the screen again.")
        call.checkCancelled()
    }

    /** Turns a position on the screen as listed into real pixels, and refuses those in windows agents may not touch. */
    private fun pixel(view: ScreenView, screen: PhoneScreen, x: Int, y: Int): Pair<Int, Int> {
        val px = (x / view.scale).toInt()
        val py = (y / view.scale).toInt()
        if (px !in 0 until screen.width || py !in 0 until screen.height) throw ToolException("$x,$y is outside the screen.")
        for (window in screen.windows) {
            if (!window.bounds.contains(px, py)) continue
            if (window.app.isEmpty() || window.app == BlockedApps.SYSTEM_UI) {
                // Android lays empty windows over the whole screen, so only what they show counts.
                if (window.nodes.none { it.bounds.contains(px, py) && (it.isInteractive || it.text.isNotEmpty()) }) continue
            } else if (ScreenView.isKeyboard(window) || !isBlocked(window.app)) {
                break
            }
            throw ToolException("$x,$y is in a part of the screen that agents may not touch, such as the status bar or a notification.")
        }
        return px to py
    }

    private fun tap(call: ToolCall, args: JSONObject): String {
        val kind = args.optString("kind", "tap")
        val gesture = when (kind) {
            "double" -> Gesture.DOUBLE_TAP
            "long" -> Gesture.LONG_PRESS
            else -> Gesture.TAP
        }
        val hasPoint = args.has("x") || args.has("y")
        if (listOf(args.has("ref"), args.has("text"), hasPoint).count { it } != 1) throw ToolException("Give either ref, or text, or x and y.")

        if (hasPoint) {
            if (!args.has("x") || !args.has("y")) throw ToolException("Give both x and y.")
            val now = look()
            val (x, y) = pixel(now, now.screen, args.getInt("x"), args.getInt("y"))
            askIfRiskyAt(call, now, x, y, kind)
            phone.gesture(gesture, floatArrayOf(x.toFloat(), y.toFloat())).orFail("tap there")
            return "$kind at ${args.getInt("x")},${args.getInt("y")}"
        }

        var (now, item) = if (args.has("ref")) fresh(parseRef(args.getString("ref"))) else look().let { it to findText(it, args.getString("text")) }
        if (item.node.isDisabled) throw ToolException("It is disabled:\n" + untrusted(now.describe(item)))
        askIfRisky(call, item.label, kind)

        val action = when {
            kind == "tap" && item.node.isClickable -> NodeAction.CLICK
            kind == "long" && item.node.isLongClickable -> NodeAction.LONG_CLICK
            else -> null
        }
        if (action != null) {
            var result = phone.act(item.node.id, action)
            if (result == PhoneResult.STALE) {
                // It changed in this very moment. Try once more if it is still the same thing.
                now = look()
                item = now.byRef(item.ref!!) ?: throw ToolException("It is gone from the screen.")
                result = phone.act(item.node.id, action)
            }
            if (result == PhoneResult.OK) return "$kind done"
            if (result == PhoneResult.STALE) result.orFail("tap it")
        }
        val label = item.label
        now = look()
        item = now.byRef(item.ref ?: -1) ?: now.byText(label).singleOrNull() ?: throw ToolException("It is gone from the screen.")
        val (x, y) = item.bounds.centerX to item.bounds.centerY
        call.checkCancelled()
        pixel(now, now.screen, (x * now.scale).toInt(), (y * now.scale).toInt())
        phone.gesture(gesture, floatArrayOf(x.toFloat(), y.toFloat())).orFail("tap it")
        return "$kind done"
    }

    private fun findText(view: ScreenView, text: String): ScreenView.Item {
        val found = view.byText(text)
        val best = found.filter { it.isAction }.ifEmpty { found }
        if (best.isEmpty()) throw ToolException("\"$text\" is not on the screen.")
        if (best.size > 1) {
            throw ToolException("Several things match \"$text\". Use a ref:\n" + untrusted(best.take(10).joinToString("\n") { view.describe(it) }))
        }
        return best.single()
    }

    private fun type(call: ToolCall, args: JSONObject): String {
        val text = args.getString("text")
        if (text.length > MAX_TYPED) throw ToolException("Type at most $MAX_TYPED characters at once.")
        if (args.has("ref")) {
            val (now, item) = fresh(parseRef(args.getString("ref")))
            if (!item.node.isEditable) throw ToolException("This is not a text field:\n" + untrusted(now.describe(item)))
            call.checkCancelled()
            typeInto(call, item.node, text, args.optBoolean("clear"))
        } else {
            if (args.optBoolean("clear")) throw ToolException("clear needs the ref of the field.")
            look() // Refuses if a blocked app has the focus.
            call.checkCancelled()
            phone.typeText(text).orFail("type")
        }
        if (args.optBoolean("submit")) {
            look()
            call.checkCancelled()
            phone.press(PhoneKey.ENTER).orFail("press Enter")
        }
        return "typed" + if (args.optBoolean("submit")) " and pressed Enter" else ""
    }

    private fun typeInto(call: ToolCall, field: PhoneNode, text: String, clear: Boolean) {
        val before = field.text
        val wanted = if (clear) text else before + text
        // The value of a password field is never known, and only the start of a very long one.
        val isReadable = !field.isPassword && (clear || before.length < READABLE_VALUE)
        val result = if (clear) {
            phone.act(field.id, NodeAction.SET_TEXT, text)
        } else {
            // Without the focus the text would end up in another field.
            val focused = phone.act(field.id, NodeAction.FOCUS)
            if (focused == PhoneResult.OK) phone.typeText(text) else focused
        }
        if (!isReadable || result == PhoneResult.STALE) return result.orFail("type into this field")
        if (wanted == before || (result == PhoneResult.OK && hasChanged(field))) return
        call.checkCancelled()
        // Setting the whole value cannot enter the text twice, even if the first try arrives late.
        phone.act(field.id, NodeAction.SET_TEXT, wanted).orFail("type into this field")
        if (!hasChanged(field)) throw ToolException("The text did not arrive in this field. Tap the field and try again, or look at an image.")
    }

    /** Waits a moment for a new value. A field that is gone has reacted too, as some do after the last digit. */
    private fun hasChanged(field: PhoneNode): Boolean {
        val end = System.nanoTime() + ARRIVAL_MS * 1_000_000L
        while (true) {
            val screen = phone.screen()
            val now = screen.windows.firstNotNullOfOrNull { window -> window.nodes.firstOrNull { it.id == field.id } }
            if (now?.text != field.text) return true
            if (System.nanoTime() >= end) return false
            phone.waitForChange(screen.changes, 100)
        }
    }

    private fun scroll(call: ToolCall, args: JSONObject): String {
        val direction = args.getString("direction")
        val untilText = args.optString("until_text").ifEmpty { null }
        val max = args.optInt("max", if (untilText == null) 1 else 10).coerceIn(1, 30)
        val ref = args.optString("ref").ifEmpty { null }?.let(::parseRef)
        var times = 0
        while (true) {
            val state = requireUnlocked()
            val (now, list) = if (ref != null) fresh(ref) else look().let { it to it.largestScrollable() }
            call.checkCancelled()
            if (untilText != null && now.byText(untilText).isNotEmpty()) return "found \"$untilText\" after scrolling $times times"
            if (times == max) break
            // A swipe that stays on a button presses it.
            if (times == 0 && list != null && !list.node.isScrollable) askIfRiskyAt(call, now, list.bounds.centerX, list.bounds.centerY, "swipe")
            scrollOnce(now, list, direction)
            if (phone.waitForChange(state.changes, REACTION_MS) != PhoneResult.OK) {
                return if (untilText == null) "scrolled $times times, this is the end" else throw ToolException("\"$untilText\" was not found up to the end.")
            }
            phone.waitForIdle(QUIET_MS, SETTLE_MS)
            times++
        }
        if (untilText != null) throw ToolException("\"$untilText\" was not found after scrolling $times times.")
        return "scrolled $direction"
    }

    private fun scrollOnce(now: ScreenView, list: ScreenView.Item?, direction: String) {
        val isVertical = direction == "down" || direction == "up"
        if (list != null && list.node.isScrollable && isVertical) {
            val action = if (direction == "down") NodeAction.SCROLL_FORWARD else NodeAction.SCROLL_BACKWARD
            if (phone.act(list.node.id, action) == PhoneResult.OK) return
        }
        // A slow swipe over the middle of the list, away from its edges, where Android has gestures of its own.
        val area = list?.bounds ?: Box(0, 0, now.screen.width, now.screen.height)
        val far = 0.25f
        fun along(from: Int, to: Int, part: Float) = from + (to - from) * part
        val (start, end) = if (direction == "down" || direction == "right") 1 - far to far else far to 1 - far
        val points = if (isVertical) {
            floatArrayOf(area.centerX.toFloat(), along(area.top, area.bottom, start), area.centerX.toFloat(), along(area.top, area.bottom, end))
        } else {
            floatArrayOf(along(area.left, area.right, start), area.centerY.toFloat(), along(area.left, area.right, end), area.centerY.toFloat())
        }
        phone.gesture(Gesture.SWIPE, points, 400).orFail("scroll")
    }

    private fun key(call: ToolCall, args: JSONObject): String {
        val key = PhoneKey.valueOf(args.getString("key").uppercase())
        if (key !in LEAVING_KEYS) {
            val focused = look().focused
            if (key == PhoneKey.ENTER && focused != null && !focused.node.isEditable) askIfRisky(call, focused.label, "press")
        } else {
            waitForNotifications(call)
        }
        call.checkCancelled()
        phone.press(key).orFail("press ${key.name.lowercase()}")
        return "pressed ${key.name.lowercase()}"
    }

    /** The user may have pulled down the notifications to press Stop, so do not close them right away. */
    private fun waitForNotifications(call: ToolCall) {
        val end = System.nanoTime() + SHADE_MS * 1_000_000L
        while (System.nanoTime() < end) {
            call.checkCancelled()
            val screen = phone.screen()
            val isOpen = !screen.locked && screen.windows.any {
                it.type == "system" && it.app == BlockedApps.SYSTEM_UI && (it.bounds.bottom - it.bounds.top) * 2 > screen.height &&
                    (it.bounds.right - it.bounds.left) * 2 > screen.width
            }
            if (!isOpen) return
            phone.waitForChange(screen.changes, 200)
        }
    }

    private fun open(call: ToolCall, args: JSONObject): String {
        if (args.has("app") == args.has("url")) throw ToolException("Give either app or url.")
        waitForNotifications(call)
        if (args.has("url")) {
            val url = args.getString("url").trim()
            val scheme = url.substringBefore(':', "").lowercase()
            if (scheme !in URL_SCHEMES) throw ToolException("Only these links can be opened: ${URL_SCHEMES.joinToString()}.")
            val before = phone.state().app
            phone.openUrl(url).orFail("open this link")
            waitForApp(call, before, null)
            return "opened the link"
        }
        val name = args.getString("app").trim()
        val apps = phone.apps()
        val found = apps.filter { it.packageName == name || it.label.equals(name, ignoreCase = true) }
            .ifEmpty { apps.filter { it.label.contains(name, ignoreCase = true) } }
        val app = found.singleOrNull() ?: run {
            val close = found.ifEmpty { apps.filter { app -> name.length >= 3 && app.label.contains(name.take(3), ignoreCase = true) } }
            throw ToolException(
                if (close.isEmpty()) "There is no app called \"$name\". Use phone_apps to list them."
                else "No single app is called \"$name\". Close:\n" + untrusted(close.take(10).joinToString { "${it.label} (${it.packageName})" })
            )
        }
        if (access.isBlocked(app.packageName, app.label)) throw ToolException("The user has blocked ${app.packageName} for agents.")
        val before = phone.state().app
        call.checkCancelled()
        phone.openApp(app.packageName).orFail("open ${app.packageName}")
        if (waitForApp(call, before, app.packageName)) return "opened ${app.packageName}"
        return if (phone.state().app == app.packageName) "opened ${app.packageName}, but it shows nothing readable yet"
        else "started ${app.packageName}, but it has not come to the front yet"
    }

    /** Waits until the opened app shows something. At first the old screen is still there, then often an empty one. */
    private fun waitForApp(call: ToolCall, before: String, packageName: String?): Boolean {
        val start = System.nanoTime()
        fun passed() = (System.nanoTime() - start) / 1_000_000
        while (passed() < OPEN_MS) {
            call.checkCancelled()
            val screen = phone.screen()
            // Some apps hand over to another one at once.
            val isInFront = screen.app == packageName || (screen.app.isNotEmpty() && screen.app != before) ||
                (packageName == null && passed() > SAME_APP_MS)
            if (isInFront && screen.windows.any { window -> window.app == screen.app && window.nodes.any { it.isReadable } }) return true
            phone.waitForChange(screen.changes, 200)
        }
        return false
    }

    private fun wait(call: ToolCall, args: JSONObject): String {
        val end = System.nanoTime() + args.optInt("timeout_ms", 10_000).coerceIn(0, 60_000) * 1_000_000L
        fun left() = ((end - System.nanoTime()) / 1_000_000).toInt()
        val text = args.optString("text").ifEmpty { null }
        val gone = args.optBoolean("gone")
        if (text == null) {
            val since = phone.state().changes
            while (left() > 0) {
                call.checkCancelled()
                if (phone.waitForChange(since, minOf(left(), 500).coerceAtLeast(1)) == PhoneResult.OK) {
                    phone.waitForIdle(QUIET_MS, SETTLE_MS)
                    return "the screen changed"
                }
            }
            throw ToolException("Nothing changed in time.")
        }
        while (true) {
            call.checkCancelled()
            val since = requireUnlocked().changes
            if (look().byText(text).isEmpty() == gone) return if (gone) "\"$text\" is gone" else "\"$text\" is there"
            if (left() <= 0) throw ToolException(if (gone) "\"$text\" was still there in the end." else "\"$text\" did not show up in time.")
            // Apps that draw their own screen may not report changes, so look again from time to time.
            phone.waitForChange(since, minOf(left(), 500).coerceAtLeast(1))
        }
    }

    private fun gesture(call: ToolCall, args: JSONObject): String {
        val kind = args.optString("kind", "swipe")
        val now = look()
        val points = args.getJSONArray("points").let { list ->
            List(list.length()) { i ->
                val point = list.opt(i) as? JSONArray
                if (point == null || point.length() != 2) throw ToolException("Each point must be [x,y].")
                pixel(now, now.screen, point.getInt(0), point.getInt(1))
            }
        }
        val duration = args.optInt("duration_ms").coerceIn(0, 10_000)
        if (kind == "zoom") {
            val factor = args.optDouble("factor", 2.0).toFloat().coerceIn(0.1f, 10f)
            if (points.size != 1) throw ToolException("zoom needs one point, its centre.")
            // Fingers stay within the narrow side of the screen.
            val wide = minOf(now.screen.width, now.screen.height) * 0.7f
            // Two fingers that hardly move are two taps.
            if (factor in 0.8f..1.25f) throw ToolException("The factor must be below 0.8 or above 1.25.")
            val (start, end) = if (factor > 1) wide / factor to wide else wide to wide * factor
            val (x, y) = points[0]
            for (finger in listOf(y - start / 2, y + start / 2)) {
                val at = finger.toInt().coerceIn(0, now.screen.height - 1)
                pixel(now, now.screen, (x * now.scale).toInt(), (at * now.scale).toInt())
            }
            call.checkCancelled()
            phone.gesture(Gesture.PINCH, floatArrayOf(points[0].first.toFloat(), points[0].second.toFloat(), start, end), duration).orFail("zoom")
            return "zoomed"
        }
        if (points.size !in 2..50) throw ToolException("$kind needs 2 to 50 points.")
        // A swipe that stays on a button presses it.
        val item = now.at(points[0].first, points[0].second)
        if (item != null && points.all { item.bounds.contains(it.first, it.second) }) askIfRiskyAt(call, now, points[0].first, points[0].second, kind)
        call.checkCancelled()
        val flat = points.flatMap { listOf(it.first.toFloat(), it.second.toFloat()) }.toFloatArray()
        phone.gesture(if (kind == "drag") Gesture.DRAG else Gesture.SWIPE, flat, duration).orFail(kind)
        return "$kind done"
    }

    // ---- Apps and clipboard ----

    private fun apps(call: ToolCall): ToolReply {
        call.summary = "Listed the apps"
        val query = call.args.optString("query").trim()
        val apps = phone.apps().filter { it.label.contains(query, ignoreCase = true) || it.packageName.contains(query, ignoreCase = true) }
            .sortedBy { it.label.lowercase() }
        if (apps.isEmpty()) return ToolReply("No app matches \"$query\".")
        return ToolReply(untrusted(apps.joinToString("\n") {
            "${it.label} (${it.packageName})" + if (access.isBlocked(it.packageName, it.label)) " blocked" else ""
        }))
    }

    private fun clipboard(call: ToolCall): ToolReply {
        requireUnlocked()
        if (!call.args.has("text")) {
            call.summary = "Read the clipboard"
            if (access.settings.value.ask == AskMode.ALWAYS) access.ask("${call.agent.name} wants to read the clipboard")
            val text = phone.clipboard() ?: return ToolReply("The clipboard has no text, or Android does not show it to HRM File Manager while another app is open.")
            return ToolReply(untrusted(text.take(20_000)))
        }
        call.summary = "Set the clipboard"
        val text = call.args.getString("text")
        if (access.settings.value.ask == AskMode.ALWAYS) access.ask("${call.agent.name} wants to put ${quoted(text)} on the clipboard")
        call.checkCancelled()
        phone.setClipboard(text)
        return ToolReply("The clipboard is set.")
    }
}
