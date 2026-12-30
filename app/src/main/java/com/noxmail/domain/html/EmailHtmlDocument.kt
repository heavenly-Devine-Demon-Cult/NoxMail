package com.noxmail.domain.html

/**
 * Wraps a sanitized email fragment in a complete, self-contained HTML document for the reader.
 *
 * A restrictive Content-Security-Policy is embedded in the document itself, on top of the
 * WebView's own settings:
 *  - scripts, frames, forms, fonts, media, XHR and bases are disabled (`'none'`);
 *  - images are limited to inline `data:` images until the user explicitly allows remote images;
 *  - inline styles are allowed so the email keeps its intended formatting.
 */
object EmailHtmlDocument {

    private val BASE_CSS = """
        html, body { margin: 0; padding: 0; background: transparent; }
        body {
          color: #171916;
          font-family: -apple-system, "Roboto", "Helvetica Neue", Arial, sans-serif;
          font-size: 16px;
          line-height: 1.62;
          word-break: break-word;
          overflow-wrap: anywhere;
          -webkit-text-size-adjust: 100%;
          padding-bottom: 28px;
        }
        img { max-width: 100% !important; height: auto !important; }
        table { max-width: 100% !important; }
        a { color: #C66B4E; }
        blockquote {
          margin: 12px 0; padding: 6px 14px;
          border-left: 3px solid #E8E5DE; color: #4c4b45;
        }
        pre, code { white-space: pre-wrap; word-break: break-word; font-family: monospace; }
        hr { border: none; border-top: 1px solid #E8E5DE; margin: 18px 0; }
        h1, h2, h3, h4, h5, h6 { line-height: 1.3; }
    """.trimIndent()

    fun build(sanitizedHtml: String, allowRemoteImages: Boolean): String {
        val imageSources = if (allowRemoteImages) "https: http: data:" else "data:"
        val csp = "default-src 'none'; img-src $imageSources; style-src 'unsafe-inline'; " +
            "script-src 'none'; frame-src 'none'; object-src 'none'; form-action 'none'; " +
            "base-uri 'none'; font-src 'none'; media-src 'none'; connect-src 'none'"
        return buildString(sanitizedHtml.length + 1024) {
            append("<!DOCTYPE html><html><head>")
            append("<meta charset=\"utf-8\">")
            append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, maximum-scale=5.0\">")
            append("<meta http-equiv=\"Content-Security-Policy\" content=\"")
            append(csp)
            append("\">")
            append("<style>")
            append(BASE_CSS)
            append("</style></head><body>")
            append(sanitizedHtml)
            append("</body></html>")
        }
    }
}
