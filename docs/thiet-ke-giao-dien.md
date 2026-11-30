# Thiết kế giao diện: Web và Android (bản chuẩn để triển khai)

Phạm vi: **Web và Android.** iOS để sau, không thiết kế lúc này.
Nguyên tắc: mỗi nền tảng một mã nguồn riêng, native, ưu tiên hiệu năng và việc học. Chi phí phát triển không phải ràng buộc.
Cái được chia sẻ là hợp đồng và dữ liệu, không phải mã.

## 1. Công nghệ đã chốt

| Nền tảng | Ngôn ngữ + UI | Mạng | Cất token | Đo hiệu năng |
|---|---|---|---|---|
| Android | Kotlin + Jetpack Compose | OkHttp + Retrofit + coroutines | Android Keystore | Macrobenchmark, Baseline Profiles, Perfetto |
| Web | TypeScript + Svelte 5 (SvelteKit chế độ SPA) | `fetch` | Refresh trong cookie HttpOnly, access trong RAM | Lighthouse, Web Vitals, Chrome Performance |

- Phiên bản cụ thể tra thật lúc bắt đầu, không đoán trước.
- Web không bọc trong WebView. Android là app Kotlin thật.
- Đổi Svelte sang SolidJS, hay Retrofit sang Ktor, là việc nhỏ, làm được trước U1 hoặc U2.

## 2. Phần chia sẻ (không chia sẻ mã nguồn)

```
clients/
  contract/          <- nguồn duy nhất
    openapi.yaml       (sinh từ backend)
    design-tokens.json (màu, cỡ chữ, khoảng cách)
    strings.json       (chuỗi tiếng Việt, mã lỗi -> thông báo)
    auth-flow.md       (máy trạng thái đăng nhập/làm mới)
    test-vectors/      (JSON dùng chung để kiểm hành vi)
  android/
  web/
```

| Chia sẻ | Cách | Kết quả |
|---|---|---|
| Hợp đồng API | `openapi.yaml` → sinh kiểu dữ liệu riêng từng nền tảng | Hai app cùng kiểu, không viết tay |
| Giao diện | `design-tokens.json` → script sinh Kotlin và CSS | Cùng màu, cùng khoảng cách |
| Chuỗi, mã lỗi | `strings.json` → sinh | Cùng thông báo lỗi |
| Hành vi | `auth-flow.md` + `test-vectors/` | Mỗi app tự viết, cùng bộ ca kiểm |

## 3. Màn hình cho F1

| Màn | Việc | Ghi chú hiệu năng |
|---|---|---|
| Đăng nhập | Nhập tài khoản, mật khẩu | Không chặn luồng giao diện |
| Danh sách đơn | Liệt kê, kéo để tải lại, tải thêm khi cuộn | Danh sách ảo (LazyColumn, virtual list); phân trang bằng con trỏ |
| Chi tiết đơn | Xem một đơn | Hiện dữ liệu cũ trước, làm mới sau |
| Cá nhân | Tên, nút đăng xuất | Lấy từ `GET /api/v1/me` |
| Trạng thái lỗi | Mất mạng, 401, 403, 503 | Mỗi lỗi một thông báo, có nút thử lại |

Ẩn/hiện nút theo quyền từ `/me` chỉ để dễ dùng. Server luôn kiểm quyền thật.

## 4. Quy tắc mạng và đăng nhập (cả hai app)

1. Mỗi request gắn `Authorization: Bearer` và `X-Correlation-Id` mới.
2. Gặp 401: làm mới token **một lần duy nhất** dù nhiều request cùng lỗi (single-flight), rồi thử lại request cũ.
3. Làm mới thất bại → xóa token, về màn đăng nhập.
4. Ghi refresh mới trước khi dùng. Không giữ refresh cũ.
5. Mọi request có timeout. Dùng HTTP/2, nén gzip hoặc brotli, ETag cho danh sách.
6. Không ghi token hay mật khẩu vào log. Không nhúng khóa trong app.

## 5. Đánh giá: nâng REST lên gRPC cho client?

**Kết luận: giữ REST + JSON cho Web và Android. gRPC chỉ ở nội bộ giữa các service (đã có).**

| Câu hỏi | Trả lời |
|---|---|
| Hiệu năng có tốt hơn không? | Có, nhưng nhỏ với dữ liệu của F1. Protobuf gọn và nhanh phân tích hơn JSON. Nhưng thời gian chờ mạng (RTT) chiếm phần lớn, không đổi. Danh sách 20-50 đơn qua HTTP/2 + nén chỉ chênh vài chục mili giây (ước tính chung, cần đo thật) |
| Khi nào gRPC đáng? | Dữ liệu lớn và gọi dày, hoặc cần stream hai chiều. F1 không có |
| Web có dùng gRPC trực tiếp được không? | **Không.** Trình duyệt không điều khiển HTTP/2 đủ để nói gRPC. Phải dùng gRPC-Web hoặc Connect, thêm một lớp dịch (proxy) |
| Gateway có chạy được không? | Gateway hiện là Spring Cloud Gateway (WebFlux). Chạy gRPC xuyên qua cần bật HTTP/2 và TLS, kiểm riêng. Phải làm thêm, và web vẫn cần lớp dịch |
| Mất gì? | Bộ nhớ đệm HTTP (ETag, CDN), dễ gỡ lỗi bằng curl và trình duyệt, Swagger |
| Học được gì? | Nhiều: Protobuf, streaming, Connect. Nhưng đã học ở phía nội bộ rồi |

### Chi phí ước tính

| Hạng mục | REST (giữ) | gRPC cho client |
|---|---|---|
| Backend | 0 | Thêm lớp gRPC-Web hoặc Connect cho Web; kiểm gRPC qua Gateway |
| Android | Retrofit + sinh từ OpenAPI | grpc-kotlin + sinh từ proto |
| Web | `fetch` (0 KB thêm) | thư viện Connect/gRPC-Web (thêm JS), cần proxy |
| Hợp đồng | OpenAPI | Thêm proto cho client, giữ song song hoặc bỏ OpenAPI |
| Gỡ lỗi | curl, DevTools | công cụ riêng |
| Khối lượng | nhỏ | vừa đến lớn, nhiều ở phần web |

### Cách tăng tốc truy vấn mà không đổi giao thức

1. Phân trang bằng con trỏ (keyset), không dùng offset.
2. Chọn trường (`fields=`) để không trả dữ liệu thừa.
3. ~~ETag + `If-None-Match` cho danh sách và chi tiết (trả 304).~~ Bỏ sau khi đo (U3, `do-hieu-nang.md` mục 4): phản hồi đã nén chỉ ~700 byte nên 304 gần như không lợi, và API có xác thực giữ `no-store`.
4. Nén brotli/gzip, HTTP/2 giữa client và Gateway.
5. Chỉ mục DB đúng cho truy vấn danh sách.
6. Hiện dữ liệu cũ trước, làm mới sau (client).

### Khi nào xem lại gRPC cho client

Chỉ khi đo thật (mốc U4) thấy một trong các điều sau:
- Thời gian phân tích JSON hoặc kích thước dữ liệu là điểm nghẽn rõ rệt.
- Cần stream thời gian thực. Trước khi dùng gRPC, thử SSE hoặc WebSocket cho Web, hoặc server streaming riêng cho Android.
- Có một API dùng cho dữ liệu rất lớn.

Lúc đó chỉ đổi **từng API đó**, không đổi cả hệ thống.

**Kết quả U4 (đã đo):** với API danh sách, gRPC + gzip không nhanh hơn REST HTTP/2 + gzip (chênh dưới 0,5 ms ở kết nối ấm
trên mạng thật, thua nửa RTT ở kết nối lạnh). Giữ REST. Chi tiết và giới hạn: `u4-grpc-vs-rest.md`.

## 6. Ngân sách hiệu năng (đo thật, không đoán)

| Chỉ số | Mục tiêu bắt đầu |
|---|---|
| Android: khởi động nguội | dưới 1 giây, máy tầm trung |
| Android: cuộn danh sách | 60 khung/giây, không rớt |
| Web: LCP | dưới 2,5 giây |
| Web: JS ban đầu | dưới 100 KB nén |
| API đọc danh sách (p95) | dưới 200 ms, mạng nội bộ |
| Kích thước dữ liệu danh sách | đo lúc U4, ghi cả JSON thô và JSON đã nén |

Đây là điểm bắt đầu để đo. Chỉnh sau khi có số thật.

## 7. Mốc

| Mốc | Việc | Điều kiện |
|---|---|---|
| U0 | Tạo `clients/contract` + sinh client từ OpenAPI | Backend F1-5 xong |
| U1 | Web: đăng nhập + danh sách đơn | Chạy với backend thật |
| U2 | Android: cùng chức năng | Qua bộ test-vectors |
| U3 | Đo hiệu năng cả hai app, so ngân sách | Có bảng số liệu |
| U4 | Thử nghiệm gRPC so với REST cho API danh sách (chỉ để học và đo) | Có số đo, quyết định dựa trên số |

Thứ tự: Web trước (vòng phản hồi nhanh), Android sau.

## 8. Việc còn cần kiểm khi bắt đầu

- Máy có Android Studio, JDK cho Android, Node chưa (mình chưa kiểm).
- Phiên bản Svelte, Compose, Retrofit: tra thật lúc làm U1 và U2.
