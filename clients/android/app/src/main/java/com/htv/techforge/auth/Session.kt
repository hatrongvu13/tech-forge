package com.htv.techforge.auth

import com.htv.techforge.api.ApiError
import com.htv.techforge.api.ApiErrorKind
import com.htv.techforge.api.ApiJson
import com.htv.techforge.api.EnrolledLoginResponse
import com.htv.techforge.api.EnrollmentResponse
import com.htv.techforge.api.Http
import com.htv.techforge.api.LoginRequest
import com.htv.techforge.api.LoginResponse
import com.htv.techforge.api.LoginResponseStatus
import com.htv.techforge.api.MfaChallengeRequest
import com.htv.techforge.api.MfaEnrollConfirmRequest
import com.htv.techforge.api.MfaVerifyRequest
import com.htv.techforge.api.RefreshRequest
import com.htv.techforge.api.TokenResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.serializer

enum class AuthState { UNKNOWN, AUTHENTICATED, ANONYMOUS }

/** Sau mật khẩu: đã vào hệ thống, hoặc còn bước MFA (nhập mã, hay phải đăng ký trước). */
sealed interface LoginOutcome {
    data object Authenticated : LoginOutcome
    data class Mfa(val enroll: Boolean, val challengeId: String, val expiresInSeconds: Long) : LoginOutcome
}

private const val REFRESH = "/api/v1/auth/refresh"
private const val LOGIN = "/api/v1/auth/login"
private const val LOGOUT = "/api/v1/auth/logout"
private const val MFA_VERIFY = "/api/v1/auth/mfa/verify"
private const val MFA_ENROLL = "/api/v1/auth/mfa/enroll"
private const val MFA_ENROLL_CONFIRM = "/api/v1/auth/mfa/enroll/confirm"

/**
 * Phiên đăng nhập của Android. Hành vi được mô tả ở clients/contract/auth-flow.md và kiểm bằng
 * test-vectors/auth-scenarios.json (cùng bộ với web).
 *
 * Access token chỉ nằm trong RAM. Refresh token nằm trong [RefreshTokenStore] (Android Keystore).
 *
 * @param scope phạm vi chạy lời gọi làm mới. Lời gọi làm mới KHÔNG bị hủy khi một người chờ bị hủy: bị cắt giữa chừng
 *   thì refresh cũ đã bị xoay ở máy chủ mà refresh mới chưa kịp lưu, người dùng mất phiên.
 */
class Session(
    private val http: Http,
    private val store: RefreshTokenStore,
    private val scope: CoroutineScope,
    private val onSessionLost: () -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
    private val refreshSkewMs: Long = 30_000,
) {
    private class Access(val token: String, val expiresAt: Long)

    private val _state = MutableStateFlow(AuthState.UNKNOWN)
    val state: StateFlow<AuthState> = _state.asStateFlow()

    @Volatile
    private var access: Access? = null
    private val gate = Mutex()
    private var inflight: Deferred<Unit>? = null

    /** Đặt access token mới và coi như đã đăng nhập. */
    fun setAccess(token: String, expiresInSeconds: Long) {
        access = Access(token, now() + expiresInSeconds * 1000)
        _state.value = AuthState.AUTHENTICATED
    }

    private fun loseSession() {
        val wasAuthenticated = _state.value == AuthState.AUTHENTICATED
        access = null
        store.set(null)
        _state.value = AuthState.ANONYMOUS
        if (wasAuthenticated) onSessionLost()
    }

    // ------------------------------------------------------------ đăng nhập

    suspend fun login(username: String, password: String): LoginOutcome {
        val body = ApiJson.encodeToString(LoginRequest.serializer(), LoginRequest(password = password, username = username))
        val res = http.send("POST", LOGIN, LoginResponse.serializer(), jsonBody = body)
            ?: throw ApiError.fromHttp(200, null)
        val mfa = res.status == LoginResponseStatus.MFA_REQUIRED || res.status == LoginResponseStatus.MFA_ENROLLMENT_REQUIRED
        if (mfa && res.challengeId != null) {
            return LoginOutcome.Mfa(res.status == LoginResponseStatus.MFA_ENROLLMENT_REQUIRED, res.challengeId,
                res.challengeExpiresIn ?: 0)
        }
        accept(res)
        return LoginOutcome.Authenticated
    }

    /** Bước MFA: mã 6 số hoặc một mã khôi phục (đúng một trong hai). */
    suspend fun verifyMfa(challengeId: String, code: String?, recoveryCode: String?) {
        val body = ApiJson.encodeToString(MfaVerifyRequest.serializer(), MfaVerifyRequest(challengeId, code, recoveryCode))
        accept(http.send("POST", MFA_VERIFY, LoginResponse.serializer(), jsonBody = body) ?: throw ApiError.fromHttp(200, null))
    }

    /** Bị bắt buộc bật MFA: lấy secret và otpauth URI. */
    suspend fun beginEnrollment(challengeId: String): EnrollmentResponse {
        val body = ApiJson.encodeToString(MfaChallengeRequest.serializer(), MfaChallengeRequest(challengeId))
        return http.send("POST", MFA_ENROLL, EnrollmentResponse.serializer(), jsonBody = body)
            ?: throw ApiError.fromHttp(200, null)
    }

    /** Xác nhận mã đầu tiên: vào hệ thống. Trả mã khôi phục (chỉ có một lần). */
    suspend fun confirmEnrollment(challengeId: String, code: String): List<String> {
        val body = ApiJson.encodeToString(MfaEnrollConfirmRequest.serializer(), MfaEnrollConfirmRequest(challengeId, code))
        val res = http.send("POST", MFA_ENROLL_CONFIRM, EnrolledLoginResponse.serializer(), jsonBody = body)
            ?: throw ApiError.fromHttp(200, null)
        accept(res.login)
        return res.recoveryCodes
    }

    /** Đăng xuất: xóa token ở máy kể cả khi gọi máy chủ lỗi (máy chủ idempotent). */
    suspend fun logout() {
        try {
            val refresh = store.get()
            http.send<Unit>("POST", LOGOUT, null, jsonBody = bodyOf(refresh))
        } catch (_: ApiError) {
            // vẫn đăng xuất ở máy
        } finally {
            access = null
            store.set(null)
            _state.value = AuthState.ANONYMOUS
        }
    }

    /**
     * Khôi phục phiên lúc mở app bằng refresh token đã lưu. Không có hoặc bị từ chối thì sang ANONYMOUS.
     * Lỗi mạng hoặc 5xx: giữ UNKNOWN và ném lỗi để giao diện cho thử lại, không coi là đăng xuất.
     */
    suspend fun restore() {
        try {
            refreshOnce()
        } catch (e: ApiError) {
            if (e.kind == ApiErrorKind.SESSION_EXPIRED) return // đã sang ANONYMOUS
            throw e
        }
    }

    // ----------------------------------------------------------- gọi API

    /** Gọi API cần đăng nhập. Tự làm mới trước (token sắp hết hạn) hoặc sau (gặp 401) đúng một lần. */
    suspend fun <T> api(
        method: String,
        path: String,
        dataSerializer: KSerializer<T>?,
        query: Map<String, Any?> = emptyMap(),
        jsonBody: String? = null,
    ): T? {
        val current = access
        if (current != null && current.expiresAt - now() < refreshSkewMs) refreshOnce()
        val used = access?.token
        try {
            return http.send(method, path, dataSerializer, query, jsonBody, used)
        } catch (e: ApiError) {
            if (e.status != 401 || access == null) throw e
            // Token đã đổi trong lúc chờ (một lời gọi khác vừa làm mới): chỉ cần gửi lại, không làm mới nữa.
            if (access?.token == used) refreshOnce()
            return http.send(method, path, dataSerializer, query, jsonBody, access?.token)
        }
    }

    suspend inline fun <reified T> apiGet(path: String, query: Map<String, Any?> = emptyMap()): T =
        api("GET", path, serializer<T>(), query) ?: throw ApiError.fromHttp(200, null)

    suspend inline fun <reified B, reified T> apiPost(path: String, body: B): T =
        api("POST", path, serializer<T>(), jsonBody = ApiJson.encodeToString(serializer<B>(), body))
            ?: throw ApiError.fromHttp(200, null)

    /**
     * Làm mới token. Refresh token chỉ dùng một lần; dùng lại bị máy chủ coi là lộ và thu hồi cả phiên.
     * Nên mọi người chờ chung MỘT lời gọi đang chạy (single-flight).
     */
    private suspend fun refreshOnce() {
        val shared = gate.withLock {
            inflight ?: scope.async {
                try {
                    doRefresh()
                } finally {
                    gate.withLock { inflight = null }
                }
            }.also { inflight = it }
        }
        shared.await()
    }

    private suspend fun doRefresh() {
        val refresh = store.get()
        if (refresh == null) {
            loseSession()
            throw ApiError.sessionExpired()
        }
        try {
            val tokens = http.send("POST", REFRESH, TokenResponse.serializer(), jsonBody = bodyOf(refresh))
                ?: throw ApiError.fromHttp(200, null)
            accept(tokens)
        } catch (e: ApiError) {
            if (e.kind == ApiErrorKind.API && e.status == 401) {
                loseSession()
                throw ApiError.sessionExpired()
            }
            throw e // mạng, 5xx: giữ nguyên phiên
        }
    }

    /** Lưu refresh mới TRƯỚC khi dùng access mới: refresh cũ đã bị xoay, mất bản mới là mất phiên. */
    private fun accept(tokens: TokenResponse) {
        tokens.refreshToken?.let(store::set)
        setAccess(tokens.accessToken, tokens.expiresIn)
    }

    private fun accept(res: LoginResponse) {
        val token = res.accessToken
        val expiresIn = res.expiresIn
        if (token == null || expiresIn == null) throw ApiError.fromHttp(200, null) // không đúng hợp đồng
        res.refreshToken?.let(store::set)
        setAccess(token, expiresIn)
    }

    private fun bodyOf(refreshToken: String?): String =
        ApiJson.encodeToString(RefreshRequest.serializer(), RefreshRequest(refreshToken))
}
