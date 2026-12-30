package com.noxmail.data.api

import com.noxmail.domain.model.AddressStatus
import com.noxmail.domain.model.EmailDetail
import com.noxmail.domain.model.EmailSummary
import com.noxmail.domain.model.InboxPage
import com.noxmail.domain.model.ServiceStats
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Action values accepted by the NoxFake API.
 *
 * Verified against https://noxfake.com/api/index.html (reference section). Only documented actions
 * used by NoxMail are listed here.
 */
object ApiAction {
    const val GENERATE = "generate"
    const val INBOX = "inbox"
    const val READ = "read"
    const val EXTEND = "extend"
    const val DELETE = "delete"
    const val STATUS = "status"
    const val STATS = "stats"
}

// ---------------------------------------------------------------------------------------------
// Response envelopes
//
// Every documented response carries a boolean `ok` and, for failures, a machine-readable `msg`.
// `status` additionally uses `reason` (e.g. "expired") with `loggedIn: false`.
// ---------------------------------------------------------------------------------------------

@Serializable
data class GenerateResponse(
    val ok: Boolean,
    val email: String? = null,
    @SerialName("expires_at") val expiresAt: Long? = null,
    @SerialName("session_ttl") val sessionTtl: Long? = null,
    val msg: String? = null,
)

@Serializable
data class MailSummaryDto(
    val id: String? = null,
    val from: String? = null,
    val subject: String? = null,
    val date: Long? = null,
    val read: Boolean? = null,
) {
    fun toDomain(): EmailSummary = EmailSummary(
        id = id?.takeIf { it.isNotBlank() },
        from = from,
        subject = subject,
        receivedAtSeconds = date,
        read = read ?: false,
    )
}

@Serializable
data class InboxResponse(
    val ok: Boolean,
    val mails: List<MailSummaryDto> = emptyList(),
    @SerialName("expires_at") val expiresAt: Long? = null,
    @SerialName("tg_owned") val tgOwned: Boolean? = null,
    val msg: String? = null,
) {
    fun toDomain(): InboxPage = InboxPage(
        messages = mails.map { it.toDomain() },
        expiresAtSeconds = expiresAt,
        tgOwned = tgOwned,
    )
}

@Serializable
data class MailDetailDto(
    val id: String? = null,
    val from: String? = null,
    val subject: String? = null,
    val body: String? = null,
    val html: String? = null,
    val date: Long? = null,
    val read: Boolean? = null,
) {
    fun toDomain(requestedId: String): EmailDetail = EmailDetail(
        id = id?.takeIf { it.isNotBlank() } ?: requestedId,
        from = from,
        subject = subject,
        bodyText = body,
        bodyHtml = html,
        receivedAtSeconds = date,
        read = read ?: true,
    )
}

@Serializable
data class ReadResponse(
    val ok: Boolean,
    val mail: MailDetailDto? = null,
    val msg: String? = null,
)

@Serializable
data class ExtendResponse(
    val ok: Boolean,
    @SerialName("expires_at") val expiresAt: Long? = null,
    val msg: String? = null,
)

@Serializable
data class DeleteResponse(
    val ok: Boolean,
    val msg: String? = null,
)

@Serializable
data class StatusResponse(
    val ok: Boolean,
    val loggedIn: Boolean? = null,
    val email: String? = null,
    @SerialName("expires_at") val expiresAt: Long? = null,
    val expired: Boolean? = null,
    @SerialName("tg_owned") val tgOwned: Boolean? = null,
    @SerialName("session_ttl") val sessionTtl: Long? = null,
    val reason: String? = null,
    val msg: String? = null,
) {
    fun toDomain(requestedEmail: String): AddressStatus = AddressStatus(
        email = email?.takeIf { it.isNotBlank() } ?: requestedEmail,
        loggedIn = loggedIn ?: true,
        expiresAtSeconds = expiresAt,
        expired = expired ?: false,
        tgOwned = tgOwned ?: false,
        sessionTtlSeconds = sessionTtl,
    )
}

@Serializable
data class StatsResponse(
    val ok: Boolean,
    val total: Long? = null,
    val active: Long? = null,
    val expired: Long? = null,
    val msg: String? = null,
) {
    fun toDomain(): ServiceStats = ServiceStats(total = total, active = active, expired = expired)
}
