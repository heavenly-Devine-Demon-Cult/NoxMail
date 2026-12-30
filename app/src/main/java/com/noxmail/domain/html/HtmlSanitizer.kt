package com.noxmail.domain.html

import java.util.Locale

/**
 * Allowlist-based sanitizer for untrusted HTML email bodies.
 *
 * The reader renders sanitized HTML in a JavaScript-disabled, network-blocked WebView. This
 * sanitizer is the first of several layers:
 *  - only harmless formatting/layout tags are kept; active elements (`script`, `iframe`, `object`,
 *    `embed`, `svg`, `math`, `form`, `meta`, `link`, `base`, ...) are removed;
 *  - every attribute is checked against an allowlist, so `on*` handlers can never survive;
 *  - URLs are entity-decoded, stripped of whitespace/control characters and accepted only when
 *    they are `http(s)://` (links and images) or raster `data:image/...;base64,` (images);
 *  - CSS `@import`, `expression()`, `behavior`, `-moz-binding` and script URL schemes are removed.
 *
 * The output is an HTML fragment that is wrapped by [EmailHtmlDocument] for display.
 */
object HtmlSanitizer {

    private val ALLOWED_TAGS = setOf(
        "a", "abbr", "address", "article", "aside", "b", "bdi", "bdo", "big", "blockquote", "br",
        "caption", "center", "cite", "code", "col", "colgroup", "dd", "del", "details", "dfn",
        "div", "dl", "dt", "em", "figcaption", "figure", "font", "footer", "h1", "h2", "h3", "h4",
        "h5", "h6", "header", "hr", "i", "img", "ins", "kbd", "li", "main", "mark", "nav", "ol",
        "p", "pre", "q", "s", "samp", "section", "small", "span", "strike", "strong", "sub",
        "summary", "sup", "table", "tbody", "td", "tfoot", "th", "thead", "time", "tr", "tt", "u",
        "ul", "var", "wbr",
    )

    private val VOID_TAGS = setOf("br", "col", "hr", "img", "wbr")

    /** Tags whose entire subtree is discarded. */
    private val DROP_CONTENT_TAGS = setOf(
        "script", "iframe", "object", "embed", "applet", "svg", "math", "template", "title",
        "textarea", "select", "frame", "frameset", "noframes", "xmp", "plaintext",
    )

    private val GLOBAL_ATTRS = setOf(
        "style", "class", "id", "dir", "lang", "title", "align", "valign", "width", "height",
        "bgcolor", "color", "face", "size", "border", "cellpadding", "cellspacing", "colspan",
        "rowspan", "nowrap",
    )

    private val TAG_ATTRS = mapOf(
        "a" to setOf("href"),
        "img" to setOf("src", "alt"),
    )

    private val CSS_IMPORT = Regex("(?i)@import[^;]*;?")
    private val CSS_EXPRESSION = Regex("(?i)expression\\s*\\(")
    private val CSS_BEHAVIOR = Regex("(?i)behavior\\s*:")
    private val CSS_MOZ_BINDING = Regex("(?i)-moz-binding")
    private val CSS_SCRIPT_SCHEME = Regex("(?i)(javascript|vbscript|data\\s*:\\s*text/html)\\s*:")
    private val CSS_STYLE_END = Regex("(?i)</\\s*style")

    private val FORBIDDEN_STYLE_FRAGMENTS = listOf(
        "javascript:", "vbscript:", "expression(", "behavior:", "-moz-binding", "@import",
        "data:text/html", "data:image/svg",
    )

    private val RASTER_DATA_URL_PREFIXES = listOf(
        "data:image/png;base64,", "data:image/jpeg;base64,", "data:image/jpg;base64,",
        "data:image/gif;base64,", "data:image/webp;base64,",
    )

    private val NAMED_ENTITIES = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to "\u00A0",
        "colon" to ":", "sol" to "/", "quest" to "?", "equals" to "=", "period" to ".",
        "comma" to ",", "num" to "#", "percnt" to "%", "plus" to "+", "Tab" to "\t",
        "NewLine" to "\n", "commat" to "@", "dollar" to "$", "ast" to "*", "lowbar" to "_",
        "hyphen" to "-", "tilde" to "~", "copy" to "\u00A9", "reg" to "\u00AE",
    )

    private val REMOTE_ATTR = Regex("(?i)(?:src|background|poster)\\s*=\\s*[\"']?\\s*(?:https?:)?//")
    private val REMOTE_CSS = Regex("(?i)url\\(\\s*[\"']?\\s*(?:https?:)?//")

    /** Returns a safe HTML fragment for [html]. Never returns `null`; unknown markup is dropped. */
    fun sanitize(html: String): String {
        val out = StringBuilder(html.length)
        val n = html.length
        var i = 0
        while (i < n) {
            val lt = html.indexOf('<', i)
            if (lt == -1) {
                out.append(html, i, n)
                break
            }
            if (lt > i) out.append(html, i, lt)
            i = lt

            // Comment: <!-- ... -->
            if (html.startsWith("<!--", i)) {
                val end = html.indexOf("-->", i + 4)
                i = if (end == -1) n else end + 3
                continue
            }

            // Declaration (<!DOCTYPE ...>, <![CDATA[...) or processing instruction (<? ... ?>)
            if (i + 1 < n && (html[i + 1] == '!' || html[i + 1] == '?')) {
                val end = html.indexOf('>', i + 2)
                i = if (end == -1) n else end + 1
                continue
            }

            // Closing tag
            if (i + 1 < n && html[i + 1] == '/') {
                var j = i + 2
                while (j < n && html[j].isWhitespace()) j++
                val nameStart = j
                while (j < n && isNameChar(html[j])) j++
                val name = html.substring(nameStart, j).lowercase(Locale.ROOT)
                val gt = html.indexOf('>', j)
                i = if (gt == -1) n else gt + 1
                if (name in ALLOWED_TAGS && name !in VOID_TAGS) {
                    out.append("</").append(name).append('>')
                }
                continue
            }

            // A '<' that does not begin a tag is literal text.
            if (i + 1 >= n || !isAsciiLetter(html[i + 1])) {
                out.append("&lt;")
                i += 1
                continue
            }

            val tag = parseTag(html, i)
            i = tag.endIndex
            when {
                tag.name in DROP_CONTENT_TAGS -> {
                    // <embed> is a void element: there is never a closing tag to look for.
                    if (tag.name != "embed") {
                        i = skipElement(html, i, tag.name, tag.selfClosing)
                    }
                }

                tag.name == "style" -> {
                    val close = indexOfClosingTag(html, i, "style")
                    val css = if (close == -1) html.substring(i) else html.substring(i, close)
                    out.append("<style>").append(sanitizeCss(css)).append("</style>")
                    i = if (close == -1) n else skipPastGt(html, close)
                }

                tag.name in ALLOWED_TAGS -> {
                    out.append('<').append(tag.name)
                    for (attr in tag.attributes) {
                        val clean = sanitizeAttribute(tag.name, attr.name, attr.value) ?: continue
                        out.append(' ').append(clean.first).append("=\"").append(clean.second).append('"')
                    }
                    if (tag.name == "a") {
                        out.append(" rel=\"noopener noreferrer nofollow\"")
                    }
                    out.append('>')
                }

                // Unknown or disallowed wrapper (form, input, button, o:p, ...): drop the tag only.
                else -> Unit
            }
        }
        return out.toString()
    }

    /** True when [sanitizedHtml] references remote images, backgrounds or CSS `url(//...)` resources. */
    fun containsRemoteResources(sanitizedHtml: String): Boolean =
        REMOTE_ATTR.containsMatchIn(sanitizedHtml) || REMOTE_CSS.containsMatchIn(sanitizedHtml)

    // -----------------------------------------------------------------------------------------
    // Tag parsing
    // -----------------------------------------------------------------------------------------

    private data class RawAttribute(val name: String, val value: String)

    private data class RawTag(
        val name: String,
        val attributes: List<RawAttribute>,
        val selfClosing: Boolean,
        val endIndex: Int,
    )

    private fun parseTag(html: String, start: Int): RawTag {
        val n = html.length
        var i = start + 1
        val nameStart = i
        while (i < n && isNameChar(html[i])) i++
        val name = html.substring(nameStart, i).lowercase(Locale.ROOT)
        val attributes = ArrayList<RawAttribute>()
        var selfClosing = false

        while (i < n) {
            while (i < n && html[i].isWhitespace()) i++
            if (i >= n) break
            val c = html[i]
            if (c == '>') {
                i++
                break
            }
            if (c == '/') {
                if (i + 1 < n && html[i + 1] == '>') {
                    selfClosing = true
                    i += 2
                    break
                }
                i++
                continue
            }
            val attrStart = i
            while (i < n && !html[i].isWhitespace() && html[i] != '=' && html[i] != '>' && html[i] != '/') i++
            if (i == attrStart) {
                i++
                continue
            }
            val attrName = html.substring(attrStart, i).lowercase(Locale.ROOT)
            while (i < n && html[i].isWhitespace()) i++
            var attrValue = ""
            if (i < n && html[i] == '=') {
                i++
                while (i < n && html[i].isWhitespace()) i++
                if (i < n && (html[i] == '"' || html[i] == '\'')) {
                    val quote = html[i]
                    i++
                    val valueStart = i
                    while (i < n && html[i] != quote) i++
                    attrValue = html.substring(valueStart, i)
                    if (i < n) i++ // closing quote
                } else {
                    val valueStart = i
                    while (i < n && !html[i].isWhitespace() && html[i] != '>') i++
                    attrValue = html.substring(valueStart, i)
                }
            }
            attributes.add(RawAttribute(attrName, attrValue))
        }
        return RawTag(name, attributes, selfClosing, i)
    }

    /** Skips the remainder of an element whose opening tag has already been consumed. */
    private fun skipElement(html: String, from: Int, name: String, selfClosing: Boolean): Int {
        if (selfClosing) return from
        val n = html.length
        var depth = 1
        var i = from
        while (i < n) {
            val lt = html.indexOf('<', i)
            if (lt == -1) return n
            if (lt + 1 < n && html[lt + 1] == '/') {
                if (matchesTagNameAt(html, lt + 2, name)) {
                    depth--
                    val after = skipPastGt(html, lt)
                    if (depth == 0) return after
                    i = after
                    continue
                }
            } else if (matchesTagNameAt(html, lt + 1, name)) {
                val gt = html.indexOf('>', lt)
                if (gt == -1) return n
                val innerSelfClosed = gt > 0 && html[gt - 1] == '/'
                if (!innerSelfClosed) depth++
                i = gt + 1
                continue
            }
            i = lt + 1
        }
        return n
    }

    private fun matchesTagNameAt(html: String, pos: Int, name: String): Boolean {
        if (pos + name.length > html.length) return false
        if (!html.regionMatches(pos, name, 0, name.length, ignoreCase = true)) return false
        val after = pos + name.length
        if (after >= html.length) return true
        val c = html[after]
        return c == '>' || c == '/' || c.isWhitespace()
    }

    private fun indexOfClosingTag(html: String, from: Int, name: String): Int {
        var i = from
        val n = html.length
        while (i < n) {
            val lt = html.indexOf('<', i)
            if (lt == -1) return -1
            if (lt + 2 < n && html[lt + 1] == '/' && matchesTagNameAt(html, lt + 2, name)) return lt
            i = lt + 1
        }
        return -1
    }

    private fun skipPastGt(html: String, from: Int): Int {
        val gt = html.indexOf('>', from)
        return if (gt == -1) html.length else gt + 1
    }

    // -----------------------------------------------------------------------------------------
    // Attribute and URL sanitising
    // -----------------------------------------------------------------------------------------

    private fun sanitizeAttribute(tag: String, rawName: String, rawValue: String): Pair<String, String>? {
        val name = rawName.lowercase(Locale.ROOT)
        if (name.startsWith("on")) return null
        val allowed = name in GLOBAL_ATTRS || TAG_ATTRS[tag]?.contains(name) == true
        if (!allowed) return null

        val decoded = decodeEntities(rawValue)
        return when (name) {
            "style" -> if (isSafeStyle(decoded)) "style" to escapeAttribute(decoded) else null
            "href" -> {
                if (tag != "a") return null
                val url = cleanUrl(decoded) ?: return null
                if (!isHttpUrl(url)) return null
                "href" to escapeAttribute(url)
            }

            "src" -> {
                if (tag != "img") return null
                val url = cleanUrl(decoded) ?: return null
                if (!isHttpUrl(url) && !isRasterDataUrl(url)) return null
                "src" to escapeAttribute(url)
            }

            else -> name to escapeAttribute(decoded)
        }
    }

    /**
     * Removes characters that browsers ignore inside URLs (ASCII whitespace and control
     * characters). `java\nscript:` and similar tricks collapse to a single inspectable string.
     */
    private fun cleanUrl(value: String): String? {
        val cleaned = buildString(value.length) {
            for (ch in value) {
                if (ch.isWhitespace() || ch.code < 0x20 || ch.code == 0x7F) continue
                append(ch)
            }
        }
        return cleaned.takeIf { it.isNotEmpty() }
    }

    private fun isHttpUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return lower.startsWith("http://") || lower.startsWith("https://")
    }

    private fun isRasterDataUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return RASTER_DATA_URL_PREFIXES.any { lower.startsWith(it) }
    }

    private fun isSafeStyle(decoded: String): Boolean {
        val lower = decoded.lowercase(Locale.ROOT)
        if (FORBIDDEN_STYLE_FRAGMENTS.any { lower.contains(it) }) return false
        if (CSS_STYLE_END.containsMatchIn(lower)) return false
        return true
    }

    private fun sanitizeCss(css: String): String = css
        .replace(CSS_IMPORT, "")
        .replace(CSS_EXPRESSION, "blocked(")
        .replace(CSS_BEHAVIOR, "")
        .replace(CSS_MOZ_BINDING, "")
        .replace(CSS_SCRIPT_SCHEME, "")
        .replace(CSS_STYLE_END, "&lt;/style")

    /** Decodes numeric and common named HTML entities exactly once. */
    fun decodeEntities(input: String): String {
        if ('&' !in input) return input
        val out = StringBuilder(input.length)
        var i = 0
        val n = input.length
        while (i < n) {
            val c = input[i]
            if (c != '&') {
                out.append(c)
                i++
                continue
            }
            val semi = input.indexOf(';', i + 1)
            if (semi == -1 || semi - i > 12) {
                out.append(c)
                i++
                continue
            }
            val body = input.substring(i + 1, semi)
            val replacement: String? = when {
                body.startsWith("#x") || body.startsWith("#X") ->
                    body.substring(2).toIntOrNull(16)?.takeIf { it in 1..0x10FFFF }?.let(::codePointToString)
                body.startsWith("#") ->
                    body.substring(1).toIntOrNull()?.takeIf { it in 1..0x10FFFF }?.let(::codePointToString)
                else -> NAMED_ENTITIES[body]
            }
            if (replacement != null) {
                out.append(replacement)
                i = semi + 1
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    private fun codePointToString(codePoint: Int): String =
        String(Character.toChars(codePoint))

    private fun escapeAttribute(value: String): String = buildString(value.length + 8) {
        for (ch in value) {
            when (ch) {
                '&' -> append("&amp;")
                '"' -> append("&quot;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                else -> append(ch)
            }
        }
    }

    private fun isAsciiLetter(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z'

    private fun isNameChar(c: Char): Boolean =
        isAsciiLetter(c) || c in '0'..'9' || c == '-' || c == ':' || c == '_'
}
