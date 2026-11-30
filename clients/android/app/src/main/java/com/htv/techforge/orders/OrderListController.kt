package com.htv.techforge.orders

import com.htv.techforge.api.ApiError
import com.htv.techforge.api.CursorPageOrderView
import com.htv.techforge.api.OrderView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ListStatus { IDLE, LOADING, LOADING_MORE, READY, ERROR }

data class OrderListState(
    val items: List<OrderView> = emptyList(),
    val nextCursor: String? = null,
    val status: ListStatus = ListStatus.IDLE,
    val error: ApiError? = null,
) {
    val hasMore: Boolean get() = nextCursor != null
}

/** Cách lấy một trang đơn. Cài đặt thật gọi Session.api; bài kiểm dùng bản giả. */
fun interface OrderPageSource {
    suspend fun page(limit: Int, cursor: String?): CursorPageOrderView
}

/**
 * Danh sách đơn phân trang theo con trỏ (cùng hành vi với web: OrderList). Mỗi lần [load] bắt đầu một "thế hệ" mới:
 * kết quả của lần gọi cũ về muộn bị bỏ, nên không ghi đè dữ liệu mới. Gộp theo `id` để dòng trùng không hiện hai lần.
 */
class OrderListController(private val source: OrderPageSource, private val pageSize: Int = 20) {

    private val _state = MutableStateFlow(OrderListState())
    val state: StateFlow<OrderListState> = _state.asStateFlow()

    @Volatile
    private var generation = 0

    suspend fun load() {
        val mine = ++generation
        _state.update { it.copy(status = ListStatus.LOADING, error = null) }
        try {
            val page = source.page(pageSize, null)
            if (mine != generation) return
            _state.value = OrderListState(page.items, page.nextCursor, ListStatus.READY, null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (mine != generation) return
            _state.update { it.copy(status = ListStatus.ERROR, error = e.asApiError()) }
        }
    }

    suspend fun loadMore() {
        val current = _state.value
        val cursor = current.nextCursor
        if (cursor == null || current.status != ListStatus.READY) return
        val mine = generation
        _state.update { it.copy(status = ListStatus.LOADING_MORE) }
        try {
            val page = source.page(pageSize, cursor)
            if (mine != generation) return
            _state.update { s ->
                val known = s.items.mapTo(HashSet()) { it.id }
                s.copy(
                    items = s.items + page.items.filter { it.id !in known },
                    nextCursor = page.nextCursor,
                    status = ListStatus.READY,
                    error = null,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (mine != generation) return
            // giữ dữ liệu đã có; lỗi hiện kèm nút thử lại
            _state.update { it.copy(status = ListStatus.READY, error = e.asApiError()) }
        }
    }

    /** Đưa đơn vừa tạo lên đầu danh sách. */
    fun prepend(order: OrderView) {
        _state.update { it.copy(items = listOf(order) + it.items.filter { o -> o.id != order.id }) }
    }

    private fun Exception.asApiError(): ApiError = this as? ApiError ?: ApiError.network()
}
