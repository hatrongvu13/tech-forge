# Hợp đồng API cho client (Web, Android)

`openapi.json` là nguồn duy nhất cho kiểu dữ liệu và đường dẫn của client. File được **sinh từ controller thật**, không viết tay.
Địa chỉ server là Gateway (`http://localhost:8000`).

## Sinh lại sau khi đổi API

Từ thư mục gốc repo:

```bash
mvn -o test -Dtest=OpenApiExportTest -Dsurefire.failIfNoSpecifiedTests=false \
    -pl services/identity-service,services/order-service -am
python3 clients/contract/tools/merge_openapi.py
```

Test xuất spec từng service vào `target/openapi/`. Script gộp thành `openapi.json` và dừng nếu trùng đường dẫn,
trùng `operationId`, hai schema cùng tên khác nội dung, hoặc có `$ref` hỏng. Cần commit `openapi.json` cùng thay đổi API.

## Sinh mã cho client

```bash
python3 clients/contract/tools/gen_tokens.py web      # CSS cho web
python3 clients/contract/tools/gen_android.py         # Kotlin cho Android (kiểu dữ liệu, màu, chuỗi)
(cd clients/web && npm run gen)                       # kiểu TypeScript, chuỗi, CSS cho web
```

## Quy ước

- Mọi phản hồi thành công: `BaseResponse {traceId, code, message, data}`. Lỗi: `ErrorResponse` (400, 401, 403, 500, 503).
- Mặc định mọi thao tác cần `Authorization: Bearer <JWT>`. Thao tác công khai khai báo `security: []`.
- Đăng nhập, làm mới, đăng xuất gửi header `X-Client-Type: web | android` (xem mô tả từng thao tác).
- Danh sách phân trang theo con trỏ: gửi lại nguyên văn `nextCursor` làm `cursor`. `nextCursor` rỗng là trang cuối.
