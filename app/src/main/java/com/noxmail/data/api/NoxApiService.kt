package com.noxmail.data.api

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Field
import retrofit2.http.FieldMap
import retrofit2.http.FormUrlEncoded
import retrofit2.http.Header
import retrofit2.http.POST

/**
 * Retrofit description of the single NoxFake endpoint.
 *
 * Every action is a form-encoded POST to `/api/index.php`, authenticated with the `X-API-Key`
 * header. The raw [ResponseBody] is returned on purpose: the API can answer with `ok: false` under
 * HTTP 200, and with meaningful JSON under 401/403/429. Keeping the body unparsed lets
 * [NoxApiClient] inspect status, headers and payload together and never mistake an HTTP success
 * for a successful operation.
 */
interface NoxApiService {

    @FormUrlEncoded
    @POST("api/index.php")
    suspend fun post(
        @Header("X-API-Key") apiKey: String,
        @Field("action") action: String,
        @FieldMap params: Map<String, String>,
    ): Response<ResponseBody>
}
