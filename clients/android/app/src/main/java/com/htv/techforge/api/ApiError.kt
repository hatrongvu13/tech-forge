package com.htv.techforge.api

import com.htv.techforge.i18n.hasString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

enum class ApiErrorKind { API, NETWORK, TIMEOUT, SESSION_EXPIRED }

/**
 * Lỗi gọi API đã chuẩn hóa. [messageKey] tra trong strings.json để hiển thị. [code] và [traceId] giữ nguyên từ máy chủ
 * để người dùng báo lỗi (xem clients/contract/test-vectors/error-mapping.json).
 */
class ApiError(
    val kind: ApiErrorKind,
    val status: Int,
    val code: String?,
    val traceId: String?,
    val messageKey: String,
    message: String? = null,
) : Exception(message ?: messageKey) {

    /** Dạng ngắn dùng trong kịch bản kiểm: "api:401:COMMON-4010" | "network" | "timeout" | "sessionExpired". */
    val signature: String
        get() = when (kind) {
            ApiErrorKind.API -> "api:$status:$code"
            ApiErrorKind.NETWORK -> "network"
            ApiErrorKind.TIMEOUT -> "timeout"
            ApiErrorKind.SESSION_EXPIRED -> "sessionExpired"
        }

    companion object {
        /** Phản hồi HTTP lỗi. [body] là JSON đã parse, hoặc null nếu không phải JSON (ví dụ trang HTML của proxy). */
        fun fromHttp(status: Int, body: JsonObject?): ApiError {
            val code = (body?.get("code") as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            val traceId = (body?.get("traceId") as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            val key = code?.let { "errors.$it" }
            return ApiError(
                kind = ApiErrorKind.API,
                status = status,
                code = code,
                traceId = traceId,
                messageKey = if (key != null && hasString(key)) key else "errors.default",
                message = (body?.get("message") as? JsonPrimitive)?.contentOrNull,
            )
        }

        fun network() = ApiError(ApiErrorKind.NETWORK, 0, null, null, "errors.network")

        fun timeout() = ApiError(ApiErrorKind.TIMEOUT, 0, null, null, "errors.timeout")

        fun sessionExpired() = ApiError(ApiErrorKind.SESSION_EXPIRED, 401, "IDENTITY-4012", null, "errors.sessionExpired")
    }
}
