package com.noxmail.presentation.components

import com.noxmail.domain.model.ApiError
import com.noxmail.domain.util.TimeFormat
import java.time.ZoneId
import java.util.Locale

/** One-shot message delivered to the UI (snackbar). The id makes repeated identical texts distinct. */
data class UiMessage(val id: Long, val text: String)

/** Short headline describing an API failure in user-facing language. */
fun apiErrorTitle(error: ApiError): String = when (error) {
    ApiError.MissingApiKey -> "No API key"
    ApiError.InvalidApiKey -> "API key rejected"
    is ApiError.Unauthorized -> "Request refused"
    is ApiError.RateLimited -> "Request limit reached"
    ApiError.ExpiredAddress -> "Address expired"
    ApiError.NotFound -> "Not found"
    ApiError.NotLoggedIn -> "Address unavailable"
    ApiError.TelegramOwned -> "Linked to Telegram"
    is ApiError.Rejected -> "Request declined"
    is ApiError.HttpError -> "NoxFake is having trouble"
    ApiError.MalformedResponse -> "Unexpected response"
    ApiError.Timeout -> "Request timed out"
    ApiError.Network -> "Connection problem"
    ApiError.MissingMessageId -> "Message unavailable"
    ApiError.MissingAddress -> "No address selected"
}

/**
 * Friendly, specific explanation for every [ApiError]. Rate-limit messages include the local reset
 * time when NoxFake provided one.
 */
fun apiErrorMessage(
    error: ApiError,
    nowMillis: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
): String = when (error) {
    ApiError.MissingApiKey -> "No API key is saved on this device. Add your NoxFake API key in Settings."
    ApiError.InvalidApiKey -> "NoxFake rejected this API key. Update it in Settings to keep using NoxMail."
    is ApiError.Unauthorized -> "NoxFake refused the request. Check your API key and try again."
    is ApiError.RateLimited -> {
        val reset = TimeFormat.formatResetAt(error.resetAtEpochSeconds, nowMillis, zone, locale)
        if (reset != null) {
            "Hourly request limit reached. NoxFake allows 60 requests per hour — you can send requests again at $reset."
        } else {
            "Hourly request limit reached. NoxFake allows 60 requests per hour — try again after the limit resets."
        }
    }

    ApiError.ExpiredAddress -> "This address has expired and can no longer receive email."
    ApiError.NotFound -> "NoxFake couldn't find this address or message. It may have expired or been deleted."
    ApiError.NotLoggedIn -> "NoxFake couldn't resolve this address. It may have expired."
    ApiError.TelegramOwned -> "This address is linked to a Telegram account, so it can't be extended or deleted with an API key."
    is ApiError.Rejected -> {
        if (error.code != null) "NoxFake declined the request (${error.code})." else "NoxFake declined the request."
    }

    is ApiError.HttpError -> "NoxFake is having trouble right now (HTTP ${error.statusCode}). Try again shortly."
    ApiError.MalformedResponse -> "NoxFake sent an unexpected response. Try again in a moment."
    ApiError.Timeout -> "The request timed out. Check your connection and try again."
    ApiError.Network -> "Couldn't reach NoxFake. Check your internet connection and try again."
    ApiError.MissingMessageId -> "This message has no identifier, so NoxMail can't open it."
    ApiError.MissingAddress -> "No address is selected. Create or choose an address first."
}
