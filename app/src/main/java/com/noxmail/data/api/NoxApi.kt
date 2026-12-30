package com.noxmail.data.api

import com.noxmail.domain.model.AddressStatus
import com.noxmail.domain.model.ApiResult
import com.noxmail.domain.model.EmailDetail
import com.noxmail.domain.model.ExtendedExpiry
import com.noxmail.domain.model.GeneratedAddress
import com.noxmail.domain.model.InboxPage
import com.noxmail.domain.model.ServiceStats

/**
 * High-level NoxFake operations used by the repository. Implemented by [NoxApiClient] over HTTPS
 * and faked in unit tests.
 */
interface NoxApi {

    /** Side-effect-free key check using the documented `stats` action (no address required). */
    suspend fun validateKey(apiKey: String): ApiResult<ServiceStats>

    suspend fun generate(apiKey: String): ApiResult<GeneratedAddress>

    suspend fun inbox(apiKey: String, email: String): ApiResult<InboxPage>

    suspend fun read(apiKey: String, email: String, id: String): ApiResult<EmailDetail>

    suspend fun extend(apiKey: String, email: String): ApiResult<ExtendedExpiry>

    suspend fun delete(apiKey: String, email: String): ApiResult<Unit>

    suspend fun status(apiKey: String, email: String): ApiResult<AddressStatus>
}
