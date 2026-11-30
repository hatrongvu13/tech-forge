package com.htv.techforge.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.htv.techforge.api.ApiError
import com.htv.techforge.api.CreateOrderRequest
import com.htv.techforge.api.CursorPageOrderView
import com.htv.techforge.api.EnrollmentResponse
import com.htv.techforge.api.MeResponse
import com.htv.techforge.api.OrderView
import com.htv.techforge.auth.AuthState
import com.htv.techforge.auth.LoginOutcome
import com.htv.techforge.auth.Session
import com.htv.techforge.auth.can
import com.htv.techforge.orders.OrderListController
import com.htv.techforge.orders.OrderPageSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Trạng thái đăng nhập cho giao diện. Logic thật nằm ở [Session]; lớp này giữ thông tin người dùng. */
class AuthViewModel(private val session: Session) : ViewModel(), LoginActions {

    val state: StateFlow<AuthState> = session.state

    private val _user = MutableStateFlow<MeResponse?>(null)
    val user: StateFlow<MeResponse?> = _user.asStateFlow()

    /** Lỗi khi khôi phục phiên lúc mở app (mạng, 5xx). Có lỗi thì cho người dùng bấm thử lại. */
    private val _startError = MutableStateFlow<ApiError?>(null)
    val startError: StateFlow<ApiError?> = _startError.asStateFlow()

    init {
        start()
        // Mất phiên hay đăng xuất: bỏ thông tin người dùng.
        viewModelScope.launch { state.collect { if (it != AuthState.AUTHENTICATED) _user.value = null } }
    }

    fun start() {
        viewModelScope.launch {
            _startError.value = null
            try {
                session.restore()
                if (session.state.value == AuthState.AUTHENTICATED) loadMe()
            } catch (e: ApiError) {
                _startError.value = e
            }
        }
    }

    /**
     * Mã khôi phục vừa tạo, chờ người dùng xác nhận đã cất. Có giá trị thì giao diện che mọi màn hình bằng danh sách
     * mã: mã chỉ có một lần.
     */
    private val _recoveryCodes = MutableStateFlow<List<String>>(emptyList())
    val recoveryCodes: StateFlow<List<String>> = _recoveryCodes.asStateFlow()

    /** Còn bước MFA thì trả về để màn hình đăng nhập hiện bước tiếp theo. */
    override suspend fun login(username: String, password: String): LoginOutcome {
        val outcome = session.login(username, password)
        if (outcome == LoginOutcome.Authenticated) afterLogin()
        return outcome
    }

    override suspend fun verifyMfa(challengeId: String, code: String?, recoveryCode: String?) {
        session.verifyMfa(challengeId, code, recoveryCode)
        afterLogin()
    }

    override suspend fun beginEnrollment(challengeId: String): EnrollmentResponse = session.beginEnrollment(challengeId)

    override suspend fun confirmEnrollment(challengeId: String, code: String) {
        _recoveryCodes.value = session.confirmEnrollment(challengeId, code)
        afterLogin()
    }

    fun dismissRecoveryCodes() {
        _recoveryCodes.value = emptyList()
    }

    private suspend fun afterLogin() {
        try {
            loadMe()
        } catch (e: ApiError) {
            session.logout() // đăng nhập được nhưng không đọc được hồ sơ: không để nửa chừng
            _recoveryCodes.value = emptyList()
            throw e
        }
    }

    fun logout() {
        _recoveryCodes.value = emptyList()
        viewModelScope.launch { session.logout() }
    }

    fun can(permission: String): Boolean = can(_user.value?.permissions ?: emptyList(), permission)

    private suspend fun loadMe() {
        _user.value = session.apiGet<MeResponse>("/api/v1/me")
    }
}

class OrdersViewModel(private val session: Session) : ViewModel() {

    private val list = OrderListController(
        OrderPageSource { limit, cursor ->
            session.apiGet<CursorPageOrderView>("/api/v1/orders", mapOf("limit" to limit, "cursor" to cursor))
        },
    )

    val state = list.state

    private val _createError = MutableStateFlow<ApiError?>(null)
    val createError: StateFlow<ApiError?> = _createError.asStateFlow()

    private val _creating = MutableStateFlow(false)
    val creating: StateFlow<Boolean> = _creating.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch { list.load() }
    }

    fun loadMore() {
        viewModelScope.launch { list.loadMore() }
    }

    /** @return true nếu tạo được (để giao diện xóa ô nhập). */
    suspend fun create(amount: Double, currency: String): Boolean {
        if (_creating.value) return false
        _creating.value = true
        _createError.value = null
        return try {
            list.prepend(session.apiPost<CreateOrderRequest, OrderView>("/api/v1/orders", CreateOrderRequest(currency, amount)))
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiError) {
            _createError.value = e
            false
        } finally {
            _creating.value = false
        }
    }
}

class OrderDetailViewModel(private val session: Session, private val id: String) : ViewModel() {

    data class State(val loading: Boolean = true, val order: OrderView? = null, val error: ApiError? = null)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.value = State(loading = true)
            _state.value = try {
                State(loading = false, order = session.apiGet<OrderView>("/api/v1/orders/$id"))
            } catch (e: ApiError) {
                State(loading = false, error = e)
            }
        }
    }
}
