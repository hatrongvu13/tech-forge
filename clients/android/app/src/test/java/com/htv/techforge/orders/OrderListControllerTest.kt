package com.htv.techforge.orders

import com.htv.techforge.api.ApiError
import com.htv.techforge.api.ApiErrorKind
import com.htv.techforge.api.CursorPageOrderView
import com.htv.techforge.api.OrderView
import com.htv.techforge.api.OrderViewStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest

class OrderListControllerTest {

    private fun order(id: String) = OrderView(
        code = "ORD-$id", createdAt = "2026-11-30T00:00:00Z", currency = "VND", id = id, totalAmount = 1.0,
        status = OrderViewStatus.NEW,
    )

    private fun page(vararg ids: String, next: String? = null) = CursorPageOrderView(ids.map(::order), next)

    private class Recorder(private val pages: List<CursorPageOrderView>) : OrderPageSource {
        val calls = mutableListOf<Pair<Int, String?>>()
        private var i = 0
        override suspend fun page(limit: Int, cursor: String?): CursorPageOrderView {
            calls += limit to cursor
            return pages[minOf(i++, pages.lastIndex)]
        }
    }

    @Test
    fun loadsFirstPageThenNextByCursor() = runTest {
        val source = Recorder(listOf(page("3", "2", next = "c2"), page("1")))
        val list = OrderListController(source, pageSize = 2)

        list.load()
        assertEquals(ListStatus.READY, list.state.value.status)
        assertEquals(true, list.state.value.hasMore)
        list.loadMore()

        assertEquals(listOf("3", "2", "1"), list.state.value.items.map { it.id })
        assertEquals(false, list.state.value.hasMore)
        assertEquals(listOf(2 to null, 2 to "c2"), source.calls)
    }

    @Test
    fun doesNotShowAnOrderTwiceWhenTheNextPageRepeatsIt() = runTest {
        val list = OrderListController(Recorder(listOf(page("2", next = "c"), page("2", "1"))))
        list.load()
        list.loadMore()

        assertEquals(listOf("2", "1"), list.state.value.items.map { it.id })
    }

    @Test
    fun loadMoreDoesNothingWhenThereIsNoMoreData() = runTest {
        val source = Recorder(listOf(page("1")))
        val list = OrderListController(source)
        list.load()
        list.loadMore()

        assertEquals(1, source.calls.size)
    }

    @Test
    fun firstLoadErrorGivesErrorStatusAndCanBeReloaded() = runTest {
        var fail = true
        val list = OrderListController(OrderPageSource { _, _ -> if (fail) throw ApiError.network() else page("1") })

        list.load()
        assertEquals(ListStatus.ERROR, list.state.value.status)
        assertEquals("errors.network", list.state.value.error?.messageKey)

        fail = false
        list.load()
        assertEquals(ListStatus.READY, list.state.value.status)
        assertNull(list.state.value.error)
    }

    @Test
    fun errorWhileLoadingMoreKeepsTheExistingData() = runTest {
        var n = 0
        val list = OrderListController(OrderPageSource { _, _ -> if (n++ == 0) page("1", next = "c") else throw ApiError.timeout() })
        list.load()
        list.loadMore()

        val s = list.state.value
        assertEquals(1, s.items.size)
        assertEquals(ListStatus.READY, s.status)
        assertEquals(ApiErrorKind.TIMEOUT, s.error?.kind)
        assertEquals(true, s.hasMore)
    }

    @Test
    fun aLateResultOfAnOlderLoadDoesNotOverwriteANewerOne() = runTest {
        val gates = mutableListOf<CompletableDeferred<CursorPageOrderView>>()
        val list = OrderListController(OrderPageSource { _, _ -> CompletableDeferred<CursorPageOrderView>().also { gates += it }.await() })

        val first = async { list.load() }
        val second = async { list.load() }
        testScheduler.runCurrent()
        gates[1].complete(page("new"))
        second.await()
        gates[0].complete(page("old"))
        first.await()

        assertEquals(listOf("new"), list.state.value.items.map { it.id })
    }

    @Test
    fun prependPutsTheNewOrderFirstWithoutDuplicating() = runTest {
        val list = OrderListController(Recorder(listOf(page("1"))))
        list.load()
        list.prepend(order("2"))
        list.prepend(order("2"))

        assertEquals(listOf("2", "1"), list.state.value.items.map { it.id })
    }
}
