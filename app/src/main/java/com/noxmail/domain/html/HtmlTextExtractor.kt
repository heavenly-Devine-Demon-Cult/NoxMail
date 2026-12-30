package com.noxmail.domain.html

/**
 * Converts an HTML email body to readable plain text. Used for the reader's plain-text fallback
 * when the rich HTML cannot be displayed, and for the optional plain-text view of messages.
 */
object HtmlTextExtractor {

    private val DROP_BLOCKS = listOf(
        Regex("(?is)<head\\b[^>]*>.*?</head\\s*>"),
        Regex("(?is)<style\\b[^>]*>.*?</style\\s*>"),
        Regex("(?is)<script\\b[^>]*>.*?</script\\s*>"),
        Regex("(?is)<title\\b[^>]*>.*?</title\\s*>"),
        Regex("(?s)<!--.*?-->"),
    )

    private val BLOCK_ENDS = Regex(
        "(?i)</(p|div|tr|li|h[1-6]|table|blockquote|section|article|header|footer|pre|ul|ol|dl|dt|dd)\\s*>",
    )
    private val LINE_BREAKS = Regex("(?i)<br\\s*/?>|<hr\\b[^>]*>")
    private val CELL_END = Regex("(?i)</(td|th)\\s*>")
    private val LIST_ITEM_START = Regex("(?i)<li\\b[^>]*>")
    private val ANY_TAG = Regex("(?s)<[^>]*>")
    private val TRAILING_SPACES = Regex("[ \\t]+\\n")
    private val MANY_NEWLINES = Regex("\\n{3,}")

    fun toPlainText(html: String): String {
        if (html.isBlank()) return ""
        var text = html
        for (pattern in DROP_BLOCKS) {
            text = pattern.replace(text, "")
        }
        text = LINE_BREAKS.replace(text, "\n")
        text = LIST_ITEM_START.replace(text, "\n• ")
        text = CELL_END.replace(text, "  ")
        text = BLOCK_ENDS.replace(text, "\n")
        text = ANY_TAG.replace(text, "")
        text = HtmlSanitizer.decodeEntities(text)
        text = text.replace('\u00A0', ' ')
        text = text.replace("\r\n", "\n").replace('\r', '\n')
        text = TRAILING_SPACES.replace(text, "\n")
        text = MANY_NEWLINES.replace(text, "\n\n")
        return text.lines().joinToString("\n") { it.trimEnd() }.trim()
    }
}
