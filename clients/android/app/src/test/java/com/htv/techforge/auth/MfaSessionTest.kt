package com.htv.techforge.auth

import com.htv.techforge.api.ApiError
import com.htv.techforge.api.Http
import com.htv.techforge.api.RawResponse
import com.htv.techforge.api.Transport
import com.htv.techforge.ui.cleanCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Đăng nhập có MFA trên Session thật với máy chủ giả: chỉ có token (và refresh được lưu) khi qua bước nhập mã. */
class MfaSessionTest {

    private class Server(private val replies: MutableMap<String, ArrayDeque<Pair<Int, String>>>) : Transport {
        val bodies = ArrayList<Pair<String, String?>>()

        override suspend fun execute(method: String, url: String, headers: Map<String, String>, body: String?): RawResponse {
            val path = "/" + url.substringAfter("://").substringAfter('/').substringBefore('?')
            bodies += path to body
            val (status, data) = replies[path]?.removeFirstOrNull() ?: return RawResponse(404, """{"code":"COMMON-4040","message":"x"}""")
            return if (status < 400) RawResponse(status, """{"code":"COMMON-0000","message":"Success","data":$data}""")
            else RawResponse(status, """{"traceId":"t","code":"$data","message":"x"}""")
        }
    }

    private class MemoryStore(var value: String? = null) : RefreshTokenStore {
        override fun get() = value
        override fun set(token: String?) {
            value = token
        }
    }

    private val tokens = """{"status":"AUTHENTICATED","accessToken":"jwt","tokenType":"Bearer","expiresIn":300,"refreshToken":"R9"}"""

    private fun session(server: Server, store: MemoryStore, scope: CoroutineScope) =
        Session(http = Http(server, "http://gateway.test"), store = store, scope = scope)

    private fun replies(vararg pairs: Pair<String, List<Pair<Int, String>>>) =
        mutableMapOf(*pairs.map { (k, v) -> k to ArrayDeque(v) }.toTypedArray())

    @Test
    fun passwordThenCodeIssuesTokensOnlyAtTheEnd() = runTest {
        val server = Server(replies(
            "/api/v1/auth/login" to listOf(200 to """{"status":"MFA_REQUIRED","challengeId":"c1","challengeExpiresIn":300}"""),
            "/api/v1/auth/mfa/verify" to listOf(401 to "IDENTITY-4013", 200 to tokens),
        ))
        val store = MemoryStore()
        val s = session(server, store, CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)))

        val outcome = s.login("alice", "pw")
        assertEquals(LoginOutcome.Mfa(enroll = false, challengeId = "c1", expiresInSeconds = 300), outcome)
        assertEquals(AuthState.UNKNOWN, s.state.value)
        assertNull(store.value)

        val wrong = runCatching { s.verifyMfa("c1", "000000", null) }.exceptionOrNull() as ApiError
        assertEquals("IDENTITY-4013", wrong.code)
        assertEquals(AuthState.UNKNOWN, s.state.value)

        s.verifyMfa("c1", "123456", null)
        assertEquals(AuthState.AUTHENTICATED, s.state.value)
        assertEquals("R9", store.value)
        assertTrue(server.bodies.last().second!!.contains("\"code\":\"123456\""))
        assertTrue(!server.bodies.last().second!!.contains("recoveryCode\":\""))
    }

    @Test
    fun forcedEnrollmentReturnsRecoveryCodesAndLogsIn() = runTest {
        val server = Server(replies(
            "/api/v1/auth/login" to listOf(200 to """{"status":"MFA_ENROLLMENT_REQUIRED","challengeId":"c2","challengeExpiresIn":120}"""),
            "/api/v1/auth/mfa/enroll" to listOf(200 to """{"secret":"ABC","otpauthUri":"otpauth://totp/x","expiresAt":"z"}"""),
            "/api/v1/auth/mfa/enroll/confirm" to listOf(200 to """{"login":$tokens,"recoveryCodes":["AAAAA-BBBBB","CCCCC-DDDDD"]}"""),
        ))
        val store = MemoryStore()
        val s = session(server, store, CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)))

        assertEquals(true, (s.login("alice", "pw") as LoginOutcome.Mfa).enroll)
        assertEquals("otpauth://totp/x", s.beginEnrollment("c2").otpauthUri)
        assertEquals(listOf("AAAAA-BBBBB", "CCCCC-DDDDD"), s.confirmEnrollment("c2", "123456"))
        assertEquals(AuthState.AUTHENTICATED, s.state.value)
        assertEquals("R9", store.value)
    }

    @Test
    fun plainLoginIsUnchangedEvenWithoutAStatusField() = runTest {
        val server = Server(replies(
            "/api/v1/auth/login" to listOf(200 to """{"accessToken":"jwt","tokenType":"Bearer","expiresIn":300,"refreshToken":"R1"}"""),
        ))
        val store = MemoryStore()
        val s = session(server, store, CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)))
        assertEquals(LoginOutcome.Authenticated, s.login("alice", "pw"))
        assertEquals("R1", store.value)
    }

    @Test
    fun codeFieldKeepsSixDigits() {
        assertEquals("123456", cleanCode(" 123 456 "))
        assertEquals("123456", cleanCode("12a34567"))
    }
}
