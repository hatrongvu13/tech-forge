package com.htv.techforge.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.htv.techforge.api.OrderView
import com.htv.techforge.format.formatDateTime
import com.htv.techforge.format.formatMoney
import com.htv.techforge.i18n.t
import com.htv.techforge.orders.ListStatus
import com.htv.techforge.ui.theme.Space
import com.htv.techforge.ui.theme.TouchTarget
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Còn ngần này dòng nữa tới cuối thì bắt đầu tải trang kế. */
private const val PREFETCH_DISTANCE = 4

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrdersScreen(
    viewModel: OrdersViewModel,
    canCreate: Boolean,
    onOpen: (String) -> Unit,
    onLogout: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    // Tự tải thêm khi cuộn gần tới cuối. Nút "Tải thêm" vẫn có cho người dùng bàn phím và trình đọc màn hình.
    LaunchedEffect(listState, viewModel) {
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= info.totalItemsCount - PREFETCH_DISTANCE && info.totalItemsCount > 0
        }.distinctUntilChanged().collect { nearEnd -> if (nearEnd) viewModel.loadMore() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(t("orders.title")) },
                actions = { TextButton(onClick = onLogout) { Text(t("common.logout")) } },
            )
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.status == ListStatus.LOADING && state.items.isNotEmpty(),
            onRefresh = viewModel::refresh,
            modifier = Modifier.padding(padding),
        ) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(Space.s4),
                verticalArrangement = Arrangement.spacedBy(Space.s2),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (canCreate) item(key = "create", contentType = "create") { CreateOrderCard(viewModel) }

                when {
                    state.status == ListStatus.LOADING && state.items.isEmpty() ||
                        state.status == ListStatus.IDLE ->
                        item(key = "loading", contentType = "text") {
                            Text(t("common.loading"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                    state.status == ListStatus.ERROR && state.error != null ->
                        item(key = "error", contentType = "error") { ErrorNotice(state.error!!, onRetry = viewModel::refresh) }

                    state.items.isEmpty() ->
                        item(key = "empty", contentType = "text") {
                            Text(t("orders.empty"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                    else -> items(state.items, key = { it.id }, contentType = { "order" }) { order ->
                        OrderRow(order, onClick = { onOpen(order.id) })
                    }
                }

                if (state.status != ListStatus.ERROR && state.error != null) {
                    item(key = "more-error", contentType = "error") { ErrorNotice(state.error!!, onRetry = viewModel::loadMore) }
                }
                item(key = "footer", contentType = "footer") {
                    when {
                        state.status == ListStatus.LOADING_MORE ->
                            Text(t("orders.loadingMore"), color = MaterialTheme.colorScheme.onSurfaceVariant)

                        state.hasMore ->
                            OutlinedButton(
                                onClick = viewModel::loadMore,
                                modifier = Modifier.heightIn(min = TouchTarget),
                            ) { Text(t("orders.loadMore")) }

                        state.items.isNotEmpty() ->
                            Text(t("orders.end"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun OrderRow(order: OrderView, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().heightIn(min = TouchTarget).clickable(onClick = onClick)) {
        Column(Modifier.padding(Space.s4), verticalArrangement = Arrangement.spacedBy(Space.s1)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(order.code, style = MaterialTheme.typography.titleMedium)
                Text(formatMoney(order.totalAmount, order.currency), style = MaterialTheme.typography.titleMedium)
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    formatDateTime(order.createdAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                StatusBadge(order.status)
            }
        }
    }
}

/** Tạo đơn (chỉ hiện khi có quyền; server vẫn kiểm quyền thật). */
@Composable
private fun CreateOrderCard(viewModel: OrdersViewModel) {
    var amount by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf("VND") }
    val creating by viewModel.creating.collectAsState()
    val error by viewModel.createError.collectAsState()
    val scope = rememberCoroutineScope()
    val parsed = amount.replace(',', '.').toDoubleOrNull()

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Space.s4), verticalArrangement = Arrangement.spacedBy(Space.s3)) {
            Text(t("orders.create.title"), style = MaterialTheme.typography.titleMedium)
            error?.let { ErrorNotice(it) }
            OutlinedTextField(
                value = amount,
                onValueChange = { amount = it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(20) },
                label = { Text(t("orders.create.amount")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Space.s2)) {
                listOf("VND", "USD").forEach { code ->
                    FilterChip(selected = currency == code, onClick = { currency = code }, label = { Text(code) })
                }
            }
            Button(
                onClick = {
                    val value = parsed ?: return@Button
                    scope.launch { if (viewModel.create(value, currency)) amount = "" }
                },
                enabled = !creating && parsed != null && parsed >= 0.01,
                modifier = Modifier.heightIn(min = TouchTarget),
            ) { Text(if (creating) t("orders.create.submitting") else t("orders.create.submit")) }
        }
    }
}
