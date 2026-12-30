package com.noxmail.domain.model

/**
 * Result of a single NoxFake API operation.
 *
 * The API reports most logical failures as HTTP 200 with `ok: false`, so callers must never treat
 * a completed HTTP exchange as success by itself. Every failure is normalised into [ApiError].
 */
sealed interface ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>
    data class Failure(val error: ApiError) : ApiResult<Nothing>
}

/** Normalised failure reasons for NoxFake API calls. */
sealed interface ApiError {
    /** No API key is available on this device. */
    data object MissingApiKey : ApiError

    /** NoxFake rejected the supplied API key (HTTP 401, `invalid_api_key`). */
    data object InvalidApiKey : ApiError

    /** The request was refused before authenticating, e.g. `invalid_csrf` (HTTP 403). */
    data class Unauthorized(val code: String?) : ApiError

    /**
     * The hourly request budget for this key is exhausted, either locally tracked or confirmed by
     * HTTP 429. [resetAtEpochSeconds] is the documented reset moment when NoxFake supplied one.
     */
    data class RateLimited(val resetAtEpochSeconds: Long?) : ApiError

    /** The address has expired (locally known, `msg: "expired"` or `loggedIn: false, reason: "expired"`). */
    data object ExpiredAddress : ApiError

    /** The address or message does not exist (`msg: "Not found"`). */
    data object NotFound : ApiError

    /** No address could be resolved for the call (`msg: "Not logged in"`). */
    data object NotLoggedIn : ApiError

    /** The address is linked to a Telegram account and cannot be extended or deleted here. */
    data object TelegramOwned : ApiError

    /** Any other documented `ok: false` response, carrying NoxFake's machine-readable `msg`. */
    data class Rejected(val code: String?) : ApiError

    /** Unexpected HTTP status with no more specific meaning. */
    data class HttpError(val statusCode: Int) : ApiError

    /** The response was not valid JSON, missed `ok`, or lacked a required field. */
    data object MalformedResponse : ApiError

    /** The request exceeded a client-side timeout. */
    data object Timeout : ApiError

    /** The server could not be reached (no connection, DNS failure, TLS failure, ...). */
    data object Network : ApiError

    /** The operation needs a message identifier that the API did not provide. */
    data object MissingMessageId : ApiError

    /** The operation needs an email address, but none was selected or supplied. */
    data object MissingAddress : ApiError
}

fun <T> ApiResult<T>.dataOrNull(): T? = (this as? ApiResult.Success)?.data

fun ApiResult<*>.errorOrNull(): ApiError? = (this as? ApiResult.Failure)?.error
