# Đo hiệu năng U3: Web và Android

Ngày đo: 2026-11-30. Ngân sách lấy từ `thiet-ke-giao-dien.md` mục 6. Mọi số dưới đây có lệnh chạy lại ở mục 5.

## 1. Kết quả so với ngân sách

| Chỉ số | Ngân sách | Kết quả | Cách đo | Trạng thái |
|---|---|---|---|---|
| Web: LCP | < 2,5 giây | **1,39 giây** | Lighthouse 13.6 thật, Chrome thật, mạng di động giả lập (RTT 150 ms, 1,6 Mbps), CPU chậm 4 lần | Đạt (xem lưu ý 1) |
| Web: JS ban đầu, nén | < 100 KB | **44,5 KB** (brotli) / 48,0 KB (gzip) | Lighthouse; cộng tay mọi file `.js` | Đạt |
| Web: chặn luồng chính (TBT) | không đặt | 0 ms | Lighthouse | Tốt |
| Web: xô lệch bố cục (CLS) | không đặt | 0 | Lighthouse | Tốt |
| Web: điểm hiệu năng / truy cập / thực hành | không đặt | 100 / 100 / 100 | Lighthouse | Tốt |
| Web: tổng truyền tải trang danh sách | không đặt | 48,4 KB | Lighthouse | |
| Android: cỡ APK release (R8) | không đặt | **1,5 MB** (debug 12,9 MB) | `assembleRelease` | |
| Android: khởi động nguội | < 1 giây | **chưa đo** | cần thiết bị | Chưa kiểm |
| Android: cuộn 60 khung/giây | không rớt | **chưa đo** | cần thiết bị | Chưa kiểm |
| API danh sách p95 | < 200 ms | **chưa đo** | cần backend chạy | Chưa kiểm |

Chưa đo vì lý do cụ thể: máy này không có máy ảo Android (không có system image) và không có thiết bị adb;
backend không chạy ở đây (bạn không cho dùng Docker nên không có Postgres và Redis). Công cụ đo cho ba mục này đã viết
xong (mục 5). Công cụ `bench_api.py` đã kiểm bằng máy chủ giả (4 test); `android_measure.sh` mới kiểm cú pháp và nhánh
"không có thiết bị".

### Lưu ý khi đọc số của web

1. **LCP bằng FCP (1394 ms)**: phần tử lớn nhất được vẽ là lần vẽ đầu tiên. Lighthouse không đo riêng thời điểm
   danh sách đơn hiện ra. Số này nói về tải và chạy JS, chưa nói "bao lâu tới khi thấy đơn".
2. **API giả**: dữ liệu đơn do máy chủ mẫu trong `web_lighthouse.mjs` trả ngay lập tức. Số đo là chi phí phía client.
   Độ trễ thật của server nằm ở `bench_api.py`.
3. Giả lập mạng (Lighthouse "simulate") tính trên một lần tải. Điểm số có dao động giữa các lần chạy.

## 2. Thứ tự gọi khi mở web (đọc từ báo cáo Lighthouse)

```
HTML ─► JS (14 file, 44,5 KB) ─► POST /auth/refresh ─► GET /me      (song song)
                                                    └─► GET /orders
```

Sau khi có JS còn **hai vòng chờ nối tiếp** (làm mới token, rồi lấy dữ liệu). Trên mạng di động RTT 150 ms,
đó là khoảng 300 ms chỉ riêng chờ mạng. Ứng viên tối ưu, chưa làm vì cần số đo thật trước:

| Ý tưởng | Lợi | Giá |
|---|---|---|
| Cookie báo hiệu "đã đăng nhập" (không HttpOnly, không chứa bí mật) để bỏ gọi `refresh` với người chưa đăng nhập | bớt 1 vòng chờ ở màn đăng nhập | thêm một cookie và một nhánh logic |
| Lấy `/me` và danh sách bằng một lời gọi | bớt 1 yêu cầu | thêm API gộp, thêm coupling |

## 3. Kích thước dữ liệu: REST + JSON so với gRPC + Protobuf

Trang 20 đơn, dữ liệu mẫu giống thật, Protobuf mã hóa đúng wire format (`payload_size.py`, đã kiểm với ví dụ chuẩn
của tài liệu Protobuf):

| | Thô | gzip |
|---|---|---|
| REST + JSON | 3477 byte | **712 byte** |
| gRPC + Protobuf | 1743 byte (50%) | **578 byte** |

Sau nén, Protobuf nhỏ hơn **134 byte (19%)** mỗi trang. Cả hai đều vừa **một gói TCP** (~1448 byte). Trang 100 đơn:
2276 so với 2059 byte (chênh 10%).

Kết luận cho mốc U4: với dữ liệu kiểu này, **bật nén cho lợi hơn đổi giao thức**: từ 3477 xuống 712 byte (-80%), còn gRPC
chỉ bớt thêm 19% trên phần đã nén. Số liệu này CHƯA gồm độ trễ xử lý và chi phí phân tích dữ liệu trên máy client; U4 vẫn
cần đo thời gian thật trước khi chốt, nhưng giả thuyết "giữ REST" đang có số liệu ủng hộ.

## 4. Thay đổi đã làm từ số đo

| Thay đổi | Lý do | Kiểm tra |
|---|---|---|
| Gateway bật nén JSON (`server.compression`, ≥ 1 KB) | Trước đó không có nén: mỗi trang đơn 3477 byte thay vì ~700 | `GatewayFlowTest`: nén đúng một lần, giải nén ra đúng nội dung, cả phản hồi có và không có `Content-Length`; phản hồi lỗi nhỏ của Gateway không bị nén |

Ghi chú về cách kiểm: `WebTestClient` tự giải nén và bỏ header `Content-Encoding`, nên bản thử đầu báo "không nén" sai.
Test dùng `HttpClient` của JDK (không tự giải nén).

### Điều chỉnh thiết kế

`thiet-ke-giao-dien.md` mục 5 có "ETag + `If-None-Match` (trả 304)". Số đo cho thấy **không đáng làm bây giờ**:
phản hồi đã nén chỉ ~700 byte, một lần 304 tiết kiệm ~600 byte và không bớt vòng chờ mạng nào. Thêm vào đó, Spring Security
đặt mặc định `Cache-Control: no-cache, no-store` cho API có xác thực (thấy trong phản hồi test), là lựa chọn an toàn cho dữ
liệu riêng tư; bật ETag nghĩa là phải đổi chính sách đó. Giữ `no-store`, bỏ ETag khỏi danh sách.

## 5. Chạy lại

```bash
# Web: cần Chrome. Tự dựng máy chủ tĩnh + Gateway giả, không cần backend.
cd clients/web && npm run build && cd ../..
node clients/perf/web_lighthouse.mjs /            # trang danh sách đã đăng nhập (dữ liệu giả)
node clients/perf/web_lighthouse.mjs /login       # trang đăng nhập

# Kích thước dữ liệu REST so với gRPC
python3 clients/perf/payload_size.py 20

# API thật qua Gateway: cần Gateway, identity, order đang chạy (mật khẩu qua biến môi trường, không qua tham số)
BENCH_PASSWORD='<mật khẩu admin>' python3 clients/perf/bench_api.py --base http://localhost:8000 --requests 300 --concurrency 4

# Android: cần thiết bị hoặc máy ảo; cài bản release và đăng nhập sẵn trước khi đo
cd clients/android && ./gradlew :app:installRelease -PapiBaseUrl=http://10.0.2.2:8000 && cd ../..   # release cần đường dẫn HTTPS thật
sh clients/perf/android_measure.sh 10

# Kiểm công cụ đo
python3 -m unittest clients/perf/test_bench_api.py
```

Lưu ý `installRelease` cần chữ ký; với máy ảo thử có thể đo bản debug (`installDebug`) và nhớ rằng debug chậm hơn nhiều.
`bench_api.py` chạy cùng máy với backend thì độ trễ mạng gần 0: số đo là chi phí xử lý của server, không phải
trải nghiệm trên mạng di động.

## 6. Việc còn lại để đóng U3

| Việc | Cần |
|---|---|
| p50/p95/p99 của `GET /api/v1/orders` | bạn chạy backend rồi chạy `bench_api.py` |
| Khởi động nguội và độ giật Android | máy ảo hoặc máy thật, chạy `android_measure.sh` |
| Thời gian tới khi danh sách hiện ra (web) | đo trên backend thật, qua mạng giới hạn tốc độ |
