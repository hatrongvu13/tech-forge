package com.htv.techforge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.htv.techforge.format.formatDateTime
import com.htv.techforge.format.formatMoney
import com.htv.techforge.i18n.t
import com.htv.techforge.ui.theme.Space

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrderDetailScreen(viewModel: OrderDetailViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(t("orders.detail.title")) },
                navigationIcon = { TextButton(onClick = onBack) { Text("← ${t("common.back")}") } },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .padding(Space.s4)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.s4),
        ) {
            when {
                state.loading -> Text(t("common.loading"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                state.error != null -> ErrorNotice(state.error!!, onRetry = viewModel::load)
                state.order != null -> {
                    val order = state.order!!
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(Space.s4), verticalArrangement = Arrangement.spacedBy(Space.s3)) {
                            Field(t("orders.code")) { Text(order.code, style = MaterialTheme.typography.titleMedium) }
                            Field(t("orders.status")) { StatusBadge(order.status) }
                            Field(t("orders.total")) {
                                Text(formatMoney(order.totalAmount, order.currency), style = MaterialTheme.typography.titleMedium)
                            }
                            Field(t("orders.createdAt")) { Text(formatDateTime(order.createdAt)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Field(label: String, value: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        value()
    }
}
