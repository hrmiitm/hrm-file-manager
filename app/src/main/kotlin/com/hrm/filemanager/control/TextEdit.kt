package com.hrm.filemanager.control

/** A text field's content with its cursor or selection. Used where Android only offers "set the whole text". */
data class TextEdit(val text: String, val start: Int, val end: Int) {

    companion object {
        /** Fields report -1 when they do not tell the cursor: assume it is at the end. */
        fun of(text: String, start: Int, end: Int): TextEdit {
            if (start !in 0..text.length || end !in 0..text.length) return TextEdit(text, text.length, text.length)
            return TextEdit(text, minOf(start, end), maxOf(start, end))
        }
    }

    fun insert(added: String) = at(text.substring(0, start) + added + text.substring(end), start + added.length)

    fun backspace(): TextEdit = when {
        start != end -> insert("")
        start == 0 -> this
        else -> text.offsetByCodePoints(start, -1).let { at(text.removeRange(it, start), it) }
    }

    fun forwardDelete(): TextEdit = when {
        start != end -> insert("")
        end == text.length -> this
        else -> at(text.removeRange(end, text.offsetByCodePoints(end, 1)), start)
    }

    fun left() = at(text, if (start != end || start == 0) start else text.offsetByCodePoints(start, -1))
    fun right() = at(text, if (start != end || end == text.length) end else text.offsetByCodePoints(end, 1))
    fun home() = at(text, 0)
    fun end() = at(text, text.length)
    fun all() = TextEdit(text, 0, text.length)

    private fun at(text: String, cursor: Int) = TextEdit(text, cursor, cursor)
}
