package com.noxmail.domain.model

/**
 * A message as listed by the `inbox` action.
 *
 * Every field is nullable because the API is an external system: a missing identifier is surfaced
 * to the UI instead of being replaced with a made-up value.
 */
data class EmailSummary(
    val id: String?,
    val from: String?,
    val subject: String?,
    val receivedAtSeconds: Long?,
    val read: Boolean,
)

/**
 * A full message returned by the `read` action.
 *
 * [bodyText] is the documented `body` field (plain text) and [bodyHtml] is the documented `html`
 * field. The API does not document a recipient field for `read`; the recipient shown in the reader
 * is the mailbox address the message was requested from.
 */
data class EmailDetail(
    val id: String?,
    val from: String?,
    val subject: String?,
    val bodyText: String?,
    val bodyHtml: String?,
    val receivedAtSeconds: Long?,
    val read: Boolean,
) {
    val hasHtml: Boolean get() = !bodyHtml.isNullOrBlank()
    val hasText: Boolean get() = !bodyText.isNullOrBlank()
    val hasContent: Boolean get() = hasHtml || hasText
}

/** Result of an `inbox` refresh: the messages plus the address facts that came with them. */
data class InboxPage(
    val messages: List<EmailSummary>,
    val expiresAtSeconds: Long?,
    val tgOwned: Boolean?,
)

/** Result of an `extend` call. */
data class ExtendedExpiry(
    val expiresAtSeconds: Long?,
)

/** Result of a `status` check. */
data class AddressStatus(
    val email: String?,
    val loggedIn: Boolean,
    val expiresAtSeconds: Long?,
    val expired: Boolean,
    val tgOwned: Boolean,
    val sessionTtlSeconds: Long?,
)

/** Service-wide counters returned by `stats` (also the side-effect-free key validation call). */
data class ServiceStats(
    val total: Long?,
    val active: Long?,
    val expired: Long?,
)

/** Cached inbox for one address. Lives only in memory for the current app process. */
data class InboxSnapshot(
    val email: String,
    val messages: List<EmailSummary>,
    val fetchedAtMillis: Long,
    val expiresAtSeconds: Long?,
    val tgOwned: Boolean,
)
