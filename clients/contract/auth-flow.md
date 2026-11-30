# Luồng đăng nhập của client (Web, Android)

Mỗi app tự viết, nhưng phải cho cùng hành vi. Bộ kiểm chung: `test-vectors/auth-scenarios.json` và `test-vectors/error-mapping.json`.

## Trạng thái

```
unknown ──khởi động, thử khôi phục──► authenticated
   │                                      │
   └──────────────không khôi phục được──► anonymous ◄── mất phiên / đăng xuất
```

| Trạng thái | Nghĩa |
|---|---|
| `unknown` | Mới mở app, chưa biết đã đăng nhập chưa. Hiện màn chờ, chưa chuyển trang. |
| `authenticated` | Có access token (trong RAM) và biết người dùng. |
| `anonymous` | Chưa đăng nhập hoặc đã mất phiên. Đưa về màn đăng nhập. |

## Cất token

| | Access token (5 phút) | Refresh token (tối đa 14 ngày) |
|---|---|---|
| Web | Chỉ trong RAM | Cookie `HttpOnly; Secure; SameSite=Strict`, JavaScript không đọc được. Client không giữ giá trị |
| Android | Chỉ trong RAM | Android Keystore. Client gửi trong body |

Gửi header `X-Client-Type: web` hoặc `android` ở `login`, `refresh`, `logout`. Không ghi token hay mật khẩu vào log.

## Đăng nhập có MFA (xác thực hai lớp)

`POST /api/v1/auth/login` trả `status`:

| `status` | Làm gì |
|---|---|
| `AUTHENTICATED` | Có token như trước. Gọi `GET /api/v1/me`, sang `authenticated` |
| `MFA_REQUIRED` | Chưa có token. Hiện ô nhập mã 6 số (hoặc mã khôi phục), gửi `POST /api/v1/auth/mfa/verify {challengeId, code}` hoặc `{challengeId, recoveryCode}` |
| `MFA_ENROLLMENT_REQUIRED` | Bị bắt buộc mà chưa bật. `POST /api/v1/auth/mfa/enroll {challengeId}` lấy `otpauthUri` (web vẽ QR; Android mở ứng dụng xác thực) và `secret`; rồi `POST /api/v1/auth/mfa/enroll/confirm {challengeId, code}` trả token và `recoveryCodes` |

- Giữ nguyên `X-Client-Type` của lần đăng nhập: bước MFA gắn với kênh.
- `IDENTITY-4013`: mã sai, cho nhập lại. `IDENTITY-4014`: bước đã hết hạn hoặc sai quá 5 lần, quay về màn mật khẩu.
- Mã khôi phục chỉ có một lần: hiện cho tới khi người dùng bấm "Tôi đã cất mã", không để chuyển trang làm mất.
- Không có `status` (máy chủ cũ) mà có `accessToken`: coi như `AUTHENTICATED`.

## Khởi động (khôi phục phiên)

1. Trạng thái `unknown`.
2. Gọi `POST /api/v1/auth/refresh` (web: cookie tự đi kèm; Android: gửi refresh trong body nếu có).
3. Thành công: lưu access token, gọi `GET /api/v1/me`, sang `authenticated`.
4. 401: sang `anonymous`. Lỗi mạng hoặc 5xx: giữ `unknown` và cho người dùng bấm "Thử lại" (không coi là đăng xuất).

## Gọi API

1. Gắn `Authorization: Bearer <access>` và `X-Trace-Id` mới (chuỗi ngắn, `[A-Za-z0-9._-]`, tối đa 64 ký tự).
2. Mọi request có timeout (đề xuất 15 giây).
3. **Làm mới trước** nếu access token còn dưới 30 giây.
4. Gặp **401** ở API thường (không phải `login`/`refresh`/`logout`): làm mới **một lần**, rồi gửi lại request đó **đúng một lần**. Còn 401 thì trả lỗi, không lặp.
5. Gặp 403, 404, 5xx: không làm mới. Trả lỗi.

### Gộp các lần làm mới (single-flight)

Refresh token chỉ dùng một lần. Hai lần làm mới cùng lúc bằng một token bị server coi là bị lộ và **thu hồi cả phiên**.

- Trong một app: mọi request cần làm mới phải chờ **cùng một** lời gọi `refresh` đang chạy.
- Web nhiều tab: dùng khóa liên tab (Web Locks API, tên `tech-forge-refresh`) để các tab làm mới lần lượt. Khi vào khóa, dùng cookie hiện tại (tab trước đã xoay xong).

### Khi làm mới thất bại

| Kết quả của `refresh` | Việc cần làm |
|---|---|
| 401 (`IDENTITY-4012`) | Mất phiên: xóa token, sang `anonymous`, báo "mất phiên" **một lần**. Mọi request đang chờ trả `sessionExpired` |
| Lỗi mạng, 5xx (kể cả 503) | Giữ nguyên phiên. Các request đang chờ trả chính lỗi đó. Không đăng xuất |

## Đăng nhập, đăng xuất

- `login` sai: 401 `IDENTITY-4011` (không nói sai tên hay sai mật khẩu). Sai nhiều lần: 429 `IDENTITY-4291`. Hai lỗi này không kích hoạt làm mới.
- `logout`: gọi `POST /api/v1/auth/logout` rồi xóa token ở máy, **kể cả khi gọi lỗi**. Server idempotent.

## Hiển thị lỗi

Xem `test-vectors/error-mapping.json`: ưu tiên mã lỗi (`code`) tra `strings.json` khóa `errors.<code>`; mã lạ dùng `errors.default`; không có phản hồi là `errors.network`; quá hạn là `errors.timeout`. Luôn giữ `traceId` để người dùng báo lỗi.

## Quyền trên giao diện

`GET /api/v1/me` trả danh sách quyền để ẩn/hiện nút. Server vẫn kiểm quyền thật; 403 phải được xử lý đẹp.
