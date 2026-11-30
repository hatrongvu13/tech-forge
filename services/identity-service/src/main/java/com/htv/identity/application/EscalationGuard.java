package com.htv.identity.application;

import com.htv.identity.domain.IdentityErrorCode;
import com.htv.shared.auth.PermissionCodes;
import com.htv.shared.common.BusinessException;
import java.util.Collection;

/**
 * Chặn leo thang đặc quyền: người quản trị chỉ được cấp, thu hồi hay đưa vào role những quyền mà chính họ đang có
 * (kể cả qua {@code *} hay {@code miền:*}). Không có luật này thì ai giữ quyền gán role đều tự gán cho mình role
 * mạnh nhất (ví dụ {@code SUPER_ADMIN}, giữ {@code *}) và mọi lớp phân quyền còn lại vô nghĩa.
 */
public final class EscalationGuard {

    private EscalationGuard() {
    }

    public static void requireCovers(Collection<String> held, Collection<String> required) {
        for (String code : required) {
            if (!PermissionCodes.anyCovers(held, code)) {
                throw new BusinessException(IdentityErrorCode.PRIVILEGE_ESCALATION,
                        "caller lacks permission " + code);
            }
        }
    }
}
