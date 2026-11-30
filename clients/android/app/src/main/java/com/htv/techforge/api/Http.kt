package com.htv.techforge.api

import java.io.IOException
import java.net.URLEncoder
import java.util.UUID
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.serializer

/** Phong bì chung của mọi phản hồi thành công: {traceId, code, message, data}. */
@Serializable
data class Envelope<T>(val traceId: String? = null, val code: String? = null, val message: String? = null, val data: T? = null)

val ApiJson = Json {
    ignoreUnknownKeys = true // máy chủ thêm trường mới thì app cũ vẫn chạy
    coerceInputValues = true // giá trị enum lạ thành UNKNOWN (xem gen_android.py)
}

/**
 * Một lời gọi HTTP: gắn header chuẩn, bắt mọi lỗi và đổi thành [ApiError]. Không biết gì về đăng nhập hay
 * làm mới token: việc đó nằm ở Session.
 */
class Http(
    private val transport: Transport,
    private val baseUrl: String,
    private val clientType: String = "android",
) {
    /** Mã truy vết ngắn, chỉ ký tự an toàn (khớp quy tắc của Gateway: [A-Za-z0-9._-]{1,64}). */
    private fun newTraceId() = UUID.randomUUID().toString().replace("-", "")

    suspend fun <T> send(
        method: String,
        path: String,
        dataSerializer: KSerializer<T>?,
        query: Map<String, Any?> = emptyMap(),
        jsonBody: String? = null,
        token: String? = null,
    ): T? {
        val headers = buildMap {
            put("Accept", "application/json")
            put("X-Client-Type", clientType)
            put("X-Trace-Id", newTraceId())
            if (token != null) put("Authorization", "Bearer $token")
            if (jsonBody != null) put("Content-Type", "application/json")
        }
        val response = try {
            transport.execute(method, url(path, query), headers, jsonBody)
        } catch (e: IOException) {
            throw if (e.isTimeout()) ApiError.timeout() else ApiError.network()
        }
        val parsed: JsonObject? = runCatching { ApiJson.parseToJsonElement(response.body) as? JsonObject }.getOrNull()
        if (response.status !in 200..299) throw ApiError.fromHttp(response.status, parsed)
        if (dataSerializer == null || parsed == null) return null
        return ApiJson.decodeFromJsonElement(Envelope.serializer(dataSerializer), parsed).data
    }

    suspend inline fun <reified T> get(path: String, query: Map<String, Any?> = emptyMap(), token: String? = null): T =
        send(
            "GET", path, serializer<T>(), query = query, token = token,
        ) ?: throw ApiError.fromHttp(200, null)

    private fun url(path: String, query: Map<String, Any?>): String {
        val params = query.filterValues { it != null && it.toString().isNotEmpty() }
        if (params.isEmpty()) return baseUrl + path
        val encoded = params.entries.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v.toString(), "UTF-8")}" }
        return "$baseUrl$path?$encoded"
    }
}
