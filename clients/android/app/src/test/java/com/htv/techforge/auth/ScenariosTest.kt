package com.htv.techforge.auth

import com.htv.techforge.api.ApiError
import com.htv.techforge.api.Http
import com.htv.techforge.api.RawResponse
import com.htv.techforge.api.Transport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * Chạy bộ kịch bản dùng chung của hợp đồng (clients/contract/test-vectors/auth-scenarios.json) trên Session thật,
 * với máy chủ giả. Web chạy cùng bộ này; hai app phải đạt đúng cùng kết quả.
 *
 * Mạng giả chạy trên bộ điều phối kiểm (một luồng, thời gian ảo), nên "ba lời gọi đồng thời" xảy ra đúng thứ tự
 * mỗi lần chạy, không phụ thuộc may rủi của luồng thật.
 */
class ScenariosTest {

    private class Rule(val whenKey: String, val bearer: String?, val status: Int, val code: String?, val issues: String?)

    private class FakeServer(private val rules: List<Rule>) : Transport {
        val counts = HashMap<String, Int>()

        override suspend fun execute(method: String, url: String, headers: Map<String, String>, body: String?): RawResponse {
            val path = url.substringAfter("://").substringAfter('/').let { "/" + it.substringBefore('?') }
            val key = "$method $path"
            counts[key] = (counts[key] ?: 0) + 1
            val auth = headers["Authorization"]
            yield() // như mạng thật: phản hồi đến sau, không đồng bộ
            val rule = rules.firstOrNull { it.whenKey == key && (it.bearer == null || auth == "Bearer ${it.bearer}") }
                ?: return RawResponse(404, """{"traceId":"x","code":"COMMON-4040","message":"no rule"}""")
            return if (rule.status < 400) {
                val data = rule.issues?.let {
                    """{"accessToken":"$it","tokenType":"Bearer","expiresIn":300,"refreshToken":"R-${it}"}"""
                } ?: "{}"
                RawResponse(rule.status, """{"code":"COMMON-0000","message":"Success","data":$data}""")
            } else {
                RawResponse(rule.status, """{"traceId":"t","code":"${rule.code}","message":"x"}""")
            }
        }
    }

    private class MemoryStore(private var value: String?) : RefreshTokenStore {
        override fun get() = value
        override fun set(token: String?) {
            value = token
        }
    }

    private fun resource(name: String): JsonObject {
        val stream = checkNotNull(javaClass.classLoader.getResourceAsStream(name)) { "thiếu tài nguyên kiểm $name" }
        return Json.parseToJsonElement(stream.readBytes().decodeToString()).jsonObject
    }

    @Test
    fun sharedAuthScenarios() = runTest {
        val scenarios = resource("auth-scenarios.json")["scenarios"]!!.jsonArray
        check(scenarios.size >= 7) { "bộ kịch bản bị thiếu" }

        for (scenario in scenarios.map { it.jsonObject }) {
            val name = scenario["name"]!!.jsonPrimitive.content
            val rules = scenario["server"]!!.jsonArray.map { it.jsonObject }.map { r ->
                val respond = r["respond"]!!.jsonObject
                Rule(
                    r["when"]!!.jsonPrimitive.content,
                    r["bearer"]?.jsonPrimitive?.content,
                    respond["status"]!!.jsonPrimitive.int,
                    respond["code"]?.jsonPrimitive?.content,
                    respond["issues"]?.jsonPrimitive?.content,
                )
            }
            val server = FakeServer(rules)
            var lost = 0
            val session = Session(
                http = Http(server, "http://gateway.test"),
                store = MemoryStore("R1"),
                // như production: SupervisorJob, lỗi của lời gọi làm mới không kéo sập phạm vi chung
                scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
                onSessionLost = { lost++ },
            )

            val start: JsonElement = scenario["start"]!!
            if (start is JsonPrimitive) {
                session.logout() // anonymous: đã biết là chưa đăng nhập
                server.counts.clear() // việc dựng trạng thái ban đầu không tính
            } else {
                session.setAccess(
                    start.jsonObject["accessToken"]!!.jsonPrimitive.content,
                    start.jsonObject["expiresInSeconds"]!!.jsonPrimitive.long,
                )
            }

            val pending = scenario["calls"]!!.jsonArray.map { it.jsonObject }.flatMap { call ->
                val (method, path) = call["do"]!!.jsonPrimitive.content.split(" ")
                List(call["count"]!!.jsonPrimitive.int) {
                    async {
                        try {
                            if (path == "/api/v1/auth/login") session.login("u", "p") else session.api<Unit>(method, path, null)
                            "ok"
                        } catch (e: ApiError) {
                            e.signature
                        }
                    }
                }
            }
            val results = pending.awaitAll()

            val expect = scenario["expect"]!!.jsonObject
            assertEquals(expect["results"]!!.jsonArray.map { it.jsonPrimitive.content }, results, "$name: kết quả")
            for ((key, count) in expect["requests"]!!.jsonObject) {
                assertEquals(count.jsonPrimitive.int, server.counts[key] ?: 0, "$name: số request $key")
            }
            assertEquals(expect["sessionLost"]!!.jsonPrimitive.int, lost, "$name: số lần mất phiên")
            assertEquals(expect["finalState"]!!.jsonPrimitive.content, session.state.value.name.lowercase(), "$name: trạng thái cuối")
        }
    }
}
