package com.noxmail.domain.util

/** Parsed view of an email's `from` value. Nothing is invented when the value is missing. */
data class SenderInfo(
    val displayName: String,
    val emailAddress: String?,
) {
    val initial: String
        get() = displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"

    /** Whether a separate address line adds information beyond the display name. */
    val showsAddressLine: Boolean
        get() = !emailAddress.isNullOrBlank() && !emailAddress.equals(displayName, ignoreCase = true)
}

/**
 * Parses raw `From` values:
 *  - `"Acme Support" <support@acme.test>` → name "Acme Support", address "support@acme.test"
 *  - `support@acme.test` → name and address both "support@acme.test"
 *  - `mailer-daemon` → name "mailer-daemon", no address
 */
fun parseSender(raw: String?): SenderInfo {
    val value = raw?.trim().orEmpty()
    if (value.isEmpty()) return SenderInfo("Unknown sender", null)

    val lt = value.lastIndexOf('<')
    val gt = value.lastIndexOf('>')
    if (lt >= 0 && gt > lt) {
        val name = value.substring(0, lt).trim().trim('"').trim()
        val email = value.substring(lt + 1, gt).trim()
        if (email.isNotEmpty()) {
            return SenderInfo(displayName = name.ifEmpty { email }, emailAddress = email)
        }
    }
    return if (value.contains('@')) {
        SenderInfo(displayName = value, emailAddress = value)
    } else {
        SenderInfo(displayName = value, emailAddress = null)
    }
}
