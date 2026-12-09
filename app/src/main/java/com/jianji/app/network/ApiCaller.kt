package com.jianji.app.network

import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * 统一 HTTP 调用器：发请求 → 拆信封 → 反序列化 → 错误归类。
 *
 * 无状态、不持有 token；Bearer 头由调用方以参数传入，因此**不依赖 SessionManager**，
 * 不存在循环引用。
 */
internal class ApiCaller(private val client: OkHttpClient) {

    private val json = ApiClient.json
    private val media = "application/json; charset=utf-8".toMediaType()
    private val envelopeSerializer = Envelope.serializer(JsonElement.serializer())

    /** GET，取出 `data` 并反序列化。 */
    suspend fun <T> get(
        url: HttpUrl,
        serializer: DeserializationStrategy<T>,
        token: String? = null,
    ): T = call(Request.Builder().url(url).applyAuth(token).get().build(), serializer)

    /** POST（JSON 体），取出 `data` 并反序列化。 */
    suspend fun <B, T> post(
        url: HttpUrl,
        requestSerializer: SerializationStrategy<B>,
        body: B,
        responseSerializer: DeserializationStrategy<T>,
        token: String? = null,
    ): T = call(
        Request.Builder()
            .url(url)
            .applyAuth(token)
            .post(json.encodeToString(requestSerializer, body).toRequestBody(media))
            .build(),
        responseSerializer,
    )

    /** POST（JSON 体），只关心成功与否，忽略 `data`。 */
    suspend fun <B> postNoData(
        url: HttpUrl,
        requestSerializer: SerializationStrategy<B>,
        body: B,
        token: String? = null,
    ) {
        execute(
            Request.Builder()
                .url(url)
                .applyAuth(token)
                .post(json.encodeToString(requestSerializer, body).toRequestBody(media))
                .build()
        )
    }

    /** PUT（JSON 体），取出 `data` 并反序列化。 */
    suspend fun <B, T> put(
        url: HttpUrl,
        requestSerializer: SerializationStrategy<B>,
        body: B,
        responseSerializer: DeserializationStrategy<T>,
        token: String? = null,
    ): T = call(
        Request.Builder()
            .url(url)
            .applyAuth(token)
            .put(json.encodeToString(requestSerializer, body).toRequestBody(media))
            .build(),
        responseSerializer,
    )

    /** DELETE，只关心成功与否。 */
    suspend fun delete(url: HttpUrl, token: String? = null) {
        execute(Request.Builder().url(url).applyAuth(token).delete().build())
    }

    // ---------------- 内部 ----------------

    private fun Request.Builder.applyAuth(token: String?): Request.Builder =
        apply { if (token != null) header("Authorization", "Bearer $token") }

    private suspend fun <T> call(request: Request, serializer: DeserializationStrategy<T>): T {
        val element = execute(request) ?: throw ApiError.malformed()
        return try {
            json.decodeFromJsonElement(serializer, element)
        } catch (_: Exception) {
            // 解析细节不进 UI（见 ApiError.display 的约定）
            throw ApiError.malformed()
        }
    }

    /**
     * 真正发请求并拆信封。
     *
     * 后端成功失败都返回同一个信封（失败时 HTTP 状态非 2xx 但信封完整），
     * 所以**先解析信封、再按 code 判断**，而不是按 HTTP 状态码判断。
     * 信封本身解析不出来（网关错误页/代理劫持/后端没起来）时一律按
     * [ApiError.Malformed] 处理，HTTP 状态码不进用户文案。
     */
    private suspend fun execute(request: Request): JsonElement? {
        val (_, bodyText) = try {
            client.newCall(request).awaitResponse()
        } catch (_: IOException) {
            throw ApiError.network()
        }

        val envelope = try {
            json.decodeFromString(envelopeSerializer, bodyText)
        } catch (_: Exception) {
            // 不是我们的信封：网关错误页、代理劫持，或后端没起来时的空响应
            throw ApiError.malformed()
        }

        if (envelope.code == ErrorCodes.OK) {
            return envelope.data
        }

        val message = envelope.message.ifBlank { "请求失败，请稍后重试" }
        throw ApiError.Business(envelope.code, message)
    }

    /** 把 OkHttp 的回调式 API 包成挂起函数，并在取消时真正 cancel 掉请求。 */
    private suspend fun Call.awaitResponse(): Pair<Int, String> =
        suspendCancellableCoroutine { cont ->
            enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!cont.isCancelled) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        val text = try {
                            it.body?.string().orEmpty()
                        } catch (e: IOException) {
                            if (!cont.isCancelled) cont.resumeWithException(e)
                            return
                        }
                        if (!cont.isCancelled) cont.resume(it.code to text)
                    }
                }
            })
            cont.invokeOnCancellation { try { cancel() } catch (_: Throwable) {} }
        }
}