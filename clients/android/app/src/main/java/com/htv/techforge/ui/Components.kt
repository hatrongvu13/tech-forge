package com.htv.techforge.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.htv.techforge.api.ApiError
import com.htv.techforge.api.OrderViewStatus
import com.htv.techforge.i18n.t
import com.htv.techforge.ui.theme.Radius
import com.htv.techforge.ui.theme.Space
import com.htv.techforge.ui.theme.TouchTarget

/** Thông báo lỗi: nội dung theo mã lỗi, kèm mã tham chiếu (traceId) và nút thử lại nếu có. */
@Composable
fun ErrorNotice(error: ApiError, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Assertive }, // trình đọc màn hình đọc ngay khi lỗi hiện
        shape = RoundedCornerShape(Radius.sm),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.padding(Space.s3)) {
            Text(t(error.messageKey), color = MaterialTheme.colorScheme.error)
            error.traceId?.let {
                Text(
                    "Mã tham chiếu: $it",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (onRetry != null && error.status != 403) { // 403: thiếu quyền, thử lại không giúp được gì
                OutlinedButton(
                    onClick = onRetry,
                    modifier = Modifier
                        .padding(top = Space.s3)
                        .heightIn(min = TouchTarget),
                ) { Text(t("common.retry")) }
            }
        }
    }
}

@Composable
fun StatusBadge(status: OrderViewStatus) {
    val label = if (status == OrderViewStatus.UNKNOWN) "?" else t("status.${status.name}")
    val color = when (status) {
        OrderViewStatus.PAID ->
            if (isSystemInDarkTheme()) com.htv.techforge.ui.theme.DarkColors.success else com.htv.techforge.ui.theme.LightColors.success
        OrderViewStatus.CANCELLED -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(percent = 50),
        border = BorderStroke(1.dp, color),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Text(
            label,
            color = color,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = Space.s2),
        )
    }
}
