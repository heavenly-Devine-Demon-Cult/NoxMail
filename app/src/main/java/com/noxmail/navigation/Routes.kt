package com.noxmail.navigation

import java.util.Base64

/**
 * All navigation destinations of NoxMail.
 *
 * NoxMail has four bottom-bar destinations (Inbox, Addresses, History, Settings). Email Reader is
 * pushed on top of Inbox and Onboarding is shown on first launch (or after the key is removed).
 *
 * Reader arguments (an email address and a message id) are encoded as URL-safe Base64 without
 * padding, so the route contains only `[A-Za-z0-9_-]` and can never be mangled by URI decoding.
 */
object Routes {
    const val ONBOARDING = "onboarding"
    const val INBOX = "inbox"
    const val ADDRESSES = "addresses"
    const val HISTORY = "history"
    const val SETTINGS = "settings"

    const val EMAIL_ARG = "email"
    const val MESSAGE_ID_ARG = "messageId"
    const val READER_PATTERN = "reader/{$EMAIL_ARG}/{$MESSAGE_ID_ARG}"

    /** Routes that show the bottom navigation bar, in tab order. */
    val TAB_ROUTES: List<String> = listOf(INBOX, ADDRESSES, HISTORY, SETTINGS)

    /** Builds the Reader route for [email] and [messageId]. */
    fun reader(email: String, messageId: String): String =
        "reader/${encodeArgument(email)}/${encodeArgument(messageId)}"

    fun encodeArgument(value: String): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))

    /** Returns `null` when [value] is not a valid encoded argument. */
    fun decodeArgument(value: String?): String? {
        if (value.isNullOrEmpty()) return null
        return runCatching {
            String(Base64.getUrlDecoder().decode(value), Charsets.UTF_8)
        }.getOrNull()
    }

    fun isTab(route: String?): Boolean = route in TAB_ROUTES
}
