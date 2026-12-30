package com.hrm.filemanager.mcp

/**
 * Turns a screen into short text for a model. Things that can be acted on get a ref such as e12 and one line,
 * with the texts inside them merged into it; other texts are listed without a ref.
 *
 * Coordinates are given on a screen whose long side is at most [LONG_SIDE], which is also the size of the
 * images, so positions read from either one can be used as they are.
 */
class ScreenView private constructor(
    val screen: PhoneScreen,
    private val items: List<Item>,
    val hasKeyboard: Boolean
) {
    class Item(val ref: Int?, val window: PhoneWindow, val node: PhoneNode, val label: String, val bounds: Box) {
        /** A node that shows something else counts as a new thing: lists reuse their rows for other entries. */
        val identity = node.id to label
        val isAction get() = node.isInteractive
    }

    val scale = scaleOf(screen)
    val isEmpty get() = items.isEmpty()
    val hasPassword = screen.windows.any { window -> window.nodes.any { it.isPassword } }

    /** A pop-up or the open shade, which are thicker than the status and navigation bars. */
    val hasNotification = screen.windows.any {
        it.app == BlockedApps.SYSTEM_UI &&
            minOf(it.bounds.right - it.bounds.left, it.bounds.bottom - it.bounds.top) * 100 > maxOf(screen.width, screen.height) * 7
    }

    /** The overview of recent apps, part of the launcher, has pictures of all apps, also of blocked ones. */
    val hasRecents = screen.windows.any { window ->
        LAUNCHER.containsMatchIn(window.app) && window.nodes.any { RECENTS.matches(it.resource) }
    }

    val focused = items.firstOrNull { it.node.isFocused }

    fun byRef(ref: Int): Item? = items.firstOrNull { it.ref == ref }

    /** Exact matches if there are any, otherwise those that contain the text. */
    fun byText(text: String): List<Item> {
        val wanted = text.trim()
        val exact = items.filter { it.label.equals(wanted, ignoreCase = true) || it.node.text.equals(wanted, ignoreCase = true) }
        return exact.ifEmpty { items.filter { it.label.contains(wanted, ignoreCase = true) || value(it).contains(wanted, ignoreCase = true) } }
    }

    /** The smallest thing at a point in real pixels. Apps that draw themselves do not say what can be tapped. */
    fun at(x: Int, y: Int): Item? = items.filter { it.bounds.contains(x, y) }
        .minByOrNull { (it.bounds.right - it.bounds.left).toLong() * (it.bounds.bottom - it.bounds.top) }

    fun largestScrollable(): Item? = items.filter { it.node.isScrollable }
        .maxByOrNull { (it.bounds.right - it.bounds.left).toLong() * (it.bounds.bottom - it.bounds.top) }

    fun describe(item: Item, full: Boolean = false): String {
        val label = cut(item.label, if (full) MAX_TEXT else if (item.isAction) MAX_LABEL else MAX_LABEL * 3)
        val text = StringBuilder()
        item.ref?.let { text.append('e').append(it).append(' ') }
        val node = item.node
        if (item.isAction) text.append(role(node)) else text.append("text")
        if (label.isNotEmpty()) text.append(" \"").append(label).append('"')
        else if (item.isAction && node.resource.isNotEmpty()) text.append(" id=").append(cut(clean(node.resource.substringAfterLast('/')), MAX_LABEL))
        if (!item.isAction) return text.toString()

        if (node.isPassword) text.append(" password=hidden")
        else if (value(item).isNotEmpty()) text.append(" value=\"").append(cut(value(item), if (full) MAX_TEXT else MAX_LABEL * 3)).append('"')
        text.append(" @").append((item.bounds.centerX * scale).toInt()).append(',').append((item.bounds.centerY * scale).toInt())
        if (node.state.isNotEmpty()) text.append(" state=\"").append(cut(clean(node.state), MAX_LABEL)).append('"')
        if (node.isCheckable) text.append(if (node.isChecked) " on" else " off")
        if (node.isSelected) text.append(" selected")
        if (node.isFocused) text.append(" focused")
        if (node.isDisabled) text.append(" disabled")
        if (node.isScrollable) text.append(" scroll")
        if (node.isLongClickable) text.append(" long")
        return text.toString()
    }

    fun render(settled: Boolean, full: Boolean): String {
        val size = "${(screen.width * scale).toInt()}x${(screen.height * scale).toInt()}"
        val header = "app=${screen.app} $size keyboard=${if (hasKeyboard) "yes" else "no"} settled=${if (settled) "yes" else "no, still changing"}"
        if (items.isEmpty()) return "$header\nNothing readable: some apps, games and videos draw their own screen. Ask for an image."
        val limit = if (full) MAX_ITEMS_FULL else MAX_ITEMS
        val lines = mutableListOf<String>()
        screen.windows.firstOrNull { it.inFront && it.title.isNotBlank() }?.let { lines += "title \"${cut(clean(it.title), MAX_LABEL)}\"" }
        var length = 0
        var shown = 0
        for (item in items) {
            val line = describe(item, full)
            length += line.length
            if (shown == limit || length > MAX_CHARS) break
            lines += line
            shown++
        }
        val more = items.size - shown
        return "$header\n${untrusted(lines.joinToString("\n"))}" +
            if (more == 0) "" else "\n+$more more" + if (full) "; scroll to see them" else "; use full to list them"
    }

    companion object {
        const val LONG_SIDE = 1000
        /** Everything a model could take for a new line, too. */
        private val SPACES = Regex("[\\s\\p{Z}\\p{Cc}]+")
        private val LAUNCHER = Regex("launcher|\\.home$|\\.trebuchet")
        private val RECENTS = Regex("overview_panel|snapshot|task|task_view.*|task_thumbnail.*|recents?_.*")
        private const val MAX_ITEMS = 100
        private const val MAX_ITEMS_FULL = 600
        private const val MAX_CHARS = 30_000
        private const val MAX_LABEL = 100
        private const val MAX_TEXT = 5_000

        fun scaleOf(screen: PhoneScreen) = minOf(1.0, LONG_SIDE.toDouble() / maxOf(screen.width, screen.height, 1))

        fun isKeyboard(window: PhoneWindow) = window.type in setOf("ime", "input_method", "keyboard")

        /** [windows] are those an agent may see. Things that were on one of the [recent] screens keep their refs. */
        fun of(screen: PhoneScreen, windows: List<PhoneWindow>, recent: List<ScreenView>, nextRef: () -> Int): ScreenView {
            val display = Box(0, 0, screen.width, screen.height)
            val found = mutableListOf<Item>()
            for (window in windows) {
                val byId = window.nodes.associateBy { it.id }
                // Each plain text belongs to the nearest thing around it that can be tapped.
                val owned = mutableMapOf<Int, MutableList<String>>()
                val loose = mutableSetOf<Int>()
                for (node in window.nodes) {
                    if (node.isInteractive || ownText(node).isEmpty()) continue
                    if (node.bounds.within(window.bounds).within(display).isEmpty) continue
                    var parent = node.parent?.let { byId[it] }
                    var steps = 0
                    while (parent != null && !parent.isInteractive && steps++ < 100) parent = parent.parent?.let { byId[it] }
                    if (parent != null && (parent.isClickable || parent.isLongClickable || parent.isCheckable) && !parent.isEditable) {
                        owned.getOrPut(parent.id) { mutableListOf() } += ownText(node)
                    } else {
                        loose += node.id
                    }
                }
                for (node in window.nodes) {
                    val bounds = node.bounds.within(window.bounds).within(display)
                    if (bounds.isEmpty) continue
                    if (node.isInteractive) {
                        val parts = mutableListOf<String>()
                        for (part in listOf(if (node.isEditable) node.hint.ifEmpty { node.description } else ownText(node)) + owned[node.id].orEmpty()) {
                            if (part.isNotBlank() && parts.none { it.contains(part) }) parts += part
                        }
                        found += Item(-1, window, node, clean(parts.joinToString(", ")), bounds)
                    } else if (node.id in loose) {
                        found += Item(null, window, node, clean(ownText(node)), bounds)
                    }
                }
            }

            val old = recent.flatMap { it.items }.filter { it.ref != null }.associate { it.identity to it.ref }
            val items = found.map { item ->
                if (item.ref == null) item
                else Item(old[item.identity] ?: nextRef(), item.window, item.node, item.label, item.bounds)
            }
            return ScreenView(screen, items, screen.windows.any(::isKeyboard))
        }

        private fun ownText(node: PhoneNode): String =
            if (node.isPassword) "" else listOf(node.text, node.description).filter { it.isNotBlank() }.distinct().joinToString(", ")

        private fun value(item: Item): String =
            if (item.node.isEditable && !item.node.isPassword) clean(item.node.text) else ""

        private fun clean(text: String): String = text.replace(SPACES, " ").replace('"', '\'').trim()

        private fun cut(text: String, max: Int): String = if (text.length > max) text.take(max) + "…" else text

        private fun role(node: PhoneNode): String {
            val name = node.className.substringAfterLast('.')
            return when {
                node.isEditable -> "edit"
                name.contains("Switch") || name.contains("Toggle") -> "switch"
                name.contains("CheckBox") || name.contains("CheckedTextView") -> "checkbox"
                name.contains("Radio") -> "radio"
                name.contains("SeekBar") -> "slider"
                name.contains("WebView") -> "web"
                name.contains("Button") -> "button"
                node.isScrollable -> "list"
                name.contains("Image") -> "image"
                else -> "item"
            }
        }
    }
}
