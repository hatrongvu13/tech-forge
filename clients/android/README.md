# Android (Kotlin + Jetpack Compose)

Đăng nhập và danh sách đơn hàng. Mã nguồn riêng cho Android; chỉ dùng chung **hợp đồng** với web qua `../contract`.

## Chạy

Cần JDK 17+ và Android SDK (đường dẫn trong `local.properties`, không commit):

```bash
echo "sdk.dir=$HOME/sdk" > local.properties
./gradlew :app:testDebugUnitTest      # 14 test JVM, không cần máy ảo
./gradlew :app:assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease        # bản thu nhỏ bằng R8 (chưa ký), cần -PapiBaseUrl=https://...
```

Debug gọi Gateway ở `http://10.0.2.2:8000` (địa chỉ máy tính nhìn từ máy ảo). Máy thật hoặc địa chỉ khác:
`./gradlew assembleDebug -PapiBaseUrl=http://192.168.1.10:8000`. Chỉ bản debug được gọi HTTP thường (`src/debug`),
bản release chỉ HTTPS.

## Sinh lại từ hợp đồng

Sau khi `clients/contract` đổi:

```bash
python3 ../contract/tools/gen_android.py   # api/Models.kt, ui/theme/Tokens.kt, i18n/Strings.kt
```

Kết quả sinh ra được commit. Enum có thêm giá trị `UNKNOWN` làm mặc định, nên máy chủ thêm trạng thái mới thì app cũ không hỏng.

## Cấu trúc

| Gói | Việc |
|---|---|
| `api` | `Http` (một lời gọi, mã truy vết, đổi mọi lỗi thành `ApiError`), `Transport` (OkHttp), `Models.kt` (sinh) |
| `auth/Session.kt` | Phiên: access token trong RAM, làm mới single-flight bằng `Mutex`. Cùng hành vi với web |
| `auth/RefreshTokenStore.kt` | Refresh token mã hóa AES-GCM, khóa nằm trong Android Keystore |
| `orders/OrderListController.kt` | Danh sách theo con trỏ, bỏ kết quả cũ về muộn. Cùng hành vi với web |
| `ui` | Compose: `LoginScreen`, `OrdersScreen` (LazyColumn, kéo để tải lại, tự tải thêm), `OrderDetailScreen` |

Quy tắc đăng nhập: `../contract/auth-flow.md`. Bộ kịch bản dùng chung với web chạy trong `ScenariosTest` và `ErrorMappingTest`
(đọc thẳng từ `../contract/test-vectors`).

## Lưu ý

- `Transport` là lớp mạng tối thiểu để bài kiểm chạy bằng mạng giả, một luồng, thời gian ảo: kết quả không phụ thuộc may rủi của luồng.
- Lời gọi làm mới chạy trong phạm vi riêng (`SupervisorJob`) nên người chờ bị hủy không làm mất refresh token vừa xoay.
- Keystore và giao diện chưa kiểm trên máy thật hay máy ảo: bài kiểm JVM không có Keystore.
- Compose BOM đang ghim `2026.09.00`. Bản `2026.11.01` đòi nền tảng `android-37.1` (máy này mới có `37.0`).
