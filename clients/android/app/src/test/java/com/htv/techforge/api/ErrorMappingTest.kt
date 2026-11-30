package com.htv.techforge.api

import com.htv.techforge.i18n.t
import java.io.IOException
import java.io.InterruptedIOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Bộ ca ánh xạ lỗi dùng chung (clients/contract/test-vectors/error-mapping.json). Web chạy cùng bộ này. */
class ErrorMappingTest {

    private fun cases(): List<JsonObject> {
        val stream = checkNotNull(javaClass.classLoader.getResourceAsStream("error-mapping.json"))
        return Json.parseToJsonElement(stream.readBytes().decodeToString()).jsonObject["cases"]!!.jsonArray.map { it.jsonObject }
    }

    private fun kindName(e: ApiError) = when (e.kind) {
        ApiErrorKind.API -> "api"
        ApiErrorKind.NETWORK -> "network"
        ApiErrorKind.TIMEOUT -> "timeout"
        ApiErrorKind.SESSION_EXPIRED -> "sessionExpired"
    }

    @Test
    fun sharedErrorMappingVectors() = runTest {
        val all = cases()
        check(all.size >= 8)
        for (case in all) {
            val name = case["name"]!!.jsonPrimitive.content
            val response = case["response"]!!.jsonObject
            val transport = object : Transport {
                override suspend fun execute(method: String, url: String, headers: Map<String, String>, body: String?): RawResponse {
                    if (response["networkError"]?.jsonPrimitive?.boolean == true) throw IOException("Failed to connect")
                    if (response["timeout"]?.jsonPrimitive?.boolean == true) throw InterruptedIOException("timeout")
                    val raw = response["rawBody"]?.jsonPrimitive?.content ?: response["body"].toString()
                    return RawResponse(response["status"]!!.jsonPrimitive.int, raw)
                }
            }

            val error = runCatching { Http(transport, "http://gateway.test").send<Unit>("GET", "/x", null) }.exceptionOrNull()

            assertTrue(error is ApiError, "$name: phải ném ApiError")
            val expect = case["expect"]!!.jsonObject
            assertEquals(expect["kind"]!!.jsonPrimitive.content, kindName(error), "$name: kind")
            assertEquals(expect["status"]!!.jsonPrimitive.int, error.status, "$name: status")
            assertEquals(expect["code"].asNullable(), error.code, "$name: code")
            assertEquals(expect["traceId"].asNullable(), error.traceId, "$name: traceId")
            assertEquals(expect["messageKey"]!!.jsonPrimitive.content, error.messageKey, "$name: messageKey")
            assertNotEquals(error.messageKey, t(error.messageKey), "$name: thiếu chuỗi tiếng Việt cho ${error.messageKey}")
        }
    }

    @Test
    fun sendsStandardHeadersAndReturnsEnvelopeData() = runTest {
        var captured: Map<String, String> = emptyMap()
        var url = ""
        val transport = object : Transport {
            override suspend fun execute(method: String, url0: String, headers: Map<String, String>, body: String?): RawResponse {
                captured = headers
                url = url0
                return RawResponse(200, """{"code":"COMMON-0000","message":"ok","data":{"items":[],"nextCursor":null,"unknownField":1}}""")
            }
        }

        val page = Http(transport, "http://gateway.test").send(
            "GET", "/api/v1/orders", CursorPageOrderView.serializer(), query = mapOf("limit" to 5, "cursor" to null), token = "tok",
        )

        assertEquals(CursorPageOrderView(items = emptyList(), nextCursor = null), page)
        assertEquals("http://gateway.test/api/v1/orders?limit=5", url)
        assertEquals("android", captured["X-Client-Type"])
        assertEquals("Bearer tok", captured["Authorization"])
        assertTrue(Regex("[A-Za-z0-9._-]{1,64}").matches(captured["X-Trace-Id"]!!))
    }

    private fun kotlinx.serialization.json.JsonElement?.asNullable(): String? =
        if (this == null || this is JsonNull) null else jsonPrimitive.content
}
