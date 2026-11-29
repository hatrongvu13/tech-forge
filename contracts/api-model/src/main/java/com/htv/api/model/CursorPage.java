package com.htv.api.model;

import java.util.List;

/**
 * Một trang theo con trỏ (keyset), đặt trong {@code BaseResponse.data}. Dùng cho danh sách dài, thay cho
 * {@link PageResponse}: không đếm tổng, không bị lệch khi có dòng mới chen vào.
 *
 * <pre>
 * { "items": [...], "nextCursor": "0192..." }   // nextCursor = null khi hết dữ liệu
 * </pre>
 *
 * <p>Con trỏ là chuỗi mờ với client: gửi lại nguyên văn trong tham số {@code cursor} để lấy trang kế tiếp.
 *
 * @param items      phần tử của trang (không null)
 * @param nextCursor con trỏ trang sau, null nếu đây là trang cuối
 */
public record CursorPage<T>(List<T> items, String nextCursor) {

    public CursorPage {
        items = List.copyOf(items == null ? List.of() : items);
    }

    public boolean hasNext() {
        return nextCursor != null;
    }
}
