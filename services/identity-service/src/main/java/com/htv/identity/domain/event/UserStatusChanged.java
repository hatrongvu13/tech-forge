package com.htv.identity.domain.event;

import java.util.UUID;

/** Trạng thái người dùng đã đổi (khóa, tắt, mở, xóa). Người không ACTIVE không có quyền: cache quyền phải bị xóa. */
public record UserStatusChanged(UUID userId) {
}
