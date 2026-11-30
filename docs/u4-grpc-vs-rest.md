# U4: REST so với gRPC cho API danh sách đơn

Ngày đo: 2026-11-30. Mã: `experiments/grpc-vs-rest` (chỉ để học và đo, không triển khai).

## Kết luận

**Giữ REST + JSON + gzip cho API danh sách. Không có lý do hiệu năng để chuyển sang gRPC.**

Khi so công bằng (REST cũng chạy HTTP/2, như app Android và trình duyệt thật), gRPC **không nhanh hơn** trên kết nối đang
mở, và **chậm hơn khoảng nửa RTT** ở lời gọi đầu tiên trên kết nối mới. Chênh lệch kích thước khoảng 150 byte mỗi lần gọi.

| Câu hỏi | Trả lời từ số đo |
|---|---|
| gRPC có nhanh hơn khi app đã chạy (kết nối ấm)? | Không. Chênh -0,1 đến -0,4 ms trên mọi mạng, nằm trong sai số |
| gRPC có nhanh hơn ở lời gọi đầu tiên (kết nối lạnh)? | **Chậm hơn** 22 đến 25% (+30 ms ở 4G, +75 ms ở RTT 150 ms) |
| Protobuf nhỏ hơn JSON bao nhiêu? | Thô: 50%. Sau gzip: 19% (574 so với 712 byte) |
| Tiết kiệm CPU? | 12 µs mỗi trang 20 đơn trên JVM. Không đáng kể so với chờ mạng 60 ms trở lên |
| Cái gì tạo ra khác biệt lớn nhất? | **Bật nén gzip**, không phải đổi giao thức |

## 1. Câu hỏi và cách đo

Câu hỏi: nếu đổi API `GET /api/v1/orders` từ REST + JSON sang gRPC + Protobuf, trải nghiệm trên app có nhanh hơn không?

Một chương trình Java chạy cả hai phía trên một máy, nối qua một **proxy giả lập mạng** (độ trễ và băng thông, kiểm bằng
`HarnessTest` và `Calibration`: cấu hình RTT 60 ms đo ra 60,4 ms, RTT 150 ms ra 150,9 ms). Mỗi biến thể chạy cùng một
trang 20 đơn, cùng tiêu đề, cùng JWT (~420 ký tự):

| Biến thể | Máy chủ | Client |
|---|---|---|
| REST HTTP/1.1 + JSON (+ gzip) | Tomcat nhúng (như `order-service`), Jackson 3 | Socket thô, từng byte có kiểm soát |
| **REST HTTP/2 + JSON + gzip** | cùng Tomcat, cổng h2c | OkHttp (như Android), tự xin gzip |
| gRPC + Protobuf (+ gzip) | `grpc-netty-shaded` (như `grpc-starter`) | `grpc-netty-shaded` |

Biến thể **REST HTTP/2** là phép so công bằng. Bản đo đầu của mình chỉ có REST HTTP/1.1 và cho thấy gRPC nhanh hơn khoảng
5 ms trên mạng chậm. Phần chênh đó là **tiêu đề HTTP/1.1 lặp lại** (~744 byte yêu cầu mỗi lần vì JWT), không phải
Protobuf. HTTP/2 nén tiêu đề (HPACK) nên REST trên HTTP/2 mất lợi thế đó. Ngoài đời, app và trình duyệt đều dùng
HTTP/2 qua TLS (ALPN) khi máy chủ cho phép.

Hai chế độ: **ấm** (một kết nối dùng lại cho nhiều lời gọi, như app đang chạy) và **lạnh** (kết nối mới cho mỗi lời gọi,
như vừa mở app). Thời gian tính từ lúc gửi tới lúc phân tích xong thành đối tượng.

Ba mạng giả lập: LAN (không giả lập), 4G (RTT 60 ms, 20 Mbps), chậm (RTT 150 ms, 1,6 Mbps; cùng cấu hình "slow 4G" của
Lighthouse ở U3).

## 2. Kết quả: trang 20 đơn

Chạy đầy đủ (300/60/30 lời gọi ấm, 100/30/15 lời gọi lạnh). Đơn vị: mili giây (độ trễ), byte (kích thước).

### Kích thước và CPU

| | Thô | gzip |
|---|---|---|
| JSON | 3477 | 712 |
| Protobuf (+5 byte khung gRPC) | 1738 | 574 |

| Một trang 20 đơn trên JVM | Mã hóa | Giải mã |
|---|---|---|
| JSON (Jackson 3) | 6,8 µs | 10,0 µs |
| Protobuf | 1,0 µs | 3,3 µs |

Kích thước khớp từng byte với công cụ tính tay `clients/perf/payload_size.py` (3477 và 1743 gồm khung): hai cách tính độc
lập ra cùng số.

### Độ trễ và byte trên đường truyền

**4G (RTT 60 ms, 20 Mbps)**

| | Ấm p50 | Ấm p95 | Lạnh p50 | Byte/lần gọi ấm (lên + xuống) | Byte lạnh |
|---|---|---|---|---|---|
| REST HTTP/1.1 + JSON | 62,6 | 63,2 | 124,9 | 744 + 3845 | 4589 |
| REST HTTP/1.1 + JSON + gzip | 61,5 | 62,5 | 123,9 | 767 + 1103 | 1870 |
| **REST HTTP/2 + JSON + gzip** | **61,4** | 62,1 | **122,6** | 69 + 810 | 1629 |
| gRPC + Protobuf | 61,9 | 62,5 | 153,2 | 103 + 1775 | 2832 |
| **gRPC + Protobuf + gzip** | **61,2** | 61,7 | **152,8** | 123 + 611 | 1704 |

**Chậm (RTT 150 ms, 1,6 Mbps)**

| | Ấm p50 | Ấm p95 | Lạnh p50 | Byte/lần gọi ấm (lên + xuống) | Byte lạnh |
|---|---|---|---|---|---|
| REST HTTP/1.1 + JSON | 174,8 | 175,3 | 326,4 | 744 + 3845 | 4589 |
| REST HTTP/1.1 + JSON + gzip | 161,7 | 162,1 | 313,4 | 767 + 1103 | 1870 |
| **REST HTTP/2 + JSON + gzip** | **156,6** | 157,4 | **313,3** | 61 + 807 | 1629 |
| gRPC + Protobuf | 161,6 | 165,0 | 393,4 | 103 + 1775 | 2832 |
| **gRPC + Protobuf + gzip** | **156,5** | 157,8 | **388,3** | 125 + 611 | 1704 |

LAN: mọi biến thể ấm 0,3 đến 0,4 ms; lạnh REST 0,6 đến 1,1 ms, gRPC 1,4 ms.

### So công bằng: gRPC + gzip so với REST HTTP/2 + gzip

| Mạng | Ấm (p50) | Lạnh (p50) |
|---|---|---|
| LAN | -0,1 ms | +0,3 ms |
| 4G | -0,2 ms (-0,4%) | **+30,2 ms (+24,6%)** |
| Chậm | -0,1 ms (-0,1%) | **+75,0 ms (+24,0%)** |

## 3. Kết quả: trang 200 đơn (thử xem lợi thế gRPC có lộ ra khi dữ liệu lớn)

Chạy nhanh (`--quick`, ít mẫu hơn): JSON 33 541 byte thô, 4055 gzip; Protobuf 17 038 thô, 3677 gzip. CPU: JSON mã hóa
50,5 µs và giải mã 92,6 µs; Protobuf 12,7 µs và 32,1 µs.

| Ấm p50 (ms) | 4G | Chậm |
|---|---|---|
| REST HTTP/1.1 + JSON | 74,7 | 325,4 |
| REST HTTP/2 + JSON + gzip | 63,4 | 174,3 |
| gRPC + Protobuf (không nén) | 68,1 | 237,7 |
| gRPC + Protobuf + gzip | 62,9 | 172,1 |

gRPC + gzip hơn REST HTTP/2 + gzip chỉ **0,4 ms (4G)** và **2,2 ms (mạng chậm, 1,3%)** với trang gấp 10 lần. Đáng chú ý:
**gRPC không nén chậm hơn REST có nén** (237,7 so với 174,3 ms ở mạng chậm). Nén quan trọng hơn định dạng.

## 4. Vì sao ra kết quả này

1. **Mạng quyết định, không phải định dạng.** Một lời gọi ấm tốn đúng 1 RTT (60 hay 150 ms). Cả hai giao thức đều là
   một yêu cầu một phản hồi trên kết nối đã mở. Phần byte chỉ thêm vài mili giây ở mạng 1,6 Mbps.
2. **Sau gzip, hai định dạng gần bằng nhau.** JSON lặp lại nhiều khóa nên nén rất tốt (3477 → 712). Protobuf đã gọn sẵn
   nên nén ít lợi hơn (1738 → 574). Chênh còn 138 byte.
3. **HTTP/2 lo phần tiêu đề, cho cả hai.** Lần gọi ấm sau, tiêu đề yêu cầu chỉ còn ~65 byte (HTTP/1.1: 744). Đây là phần
   lớn khác biệt giữa REST HTTP/1.1 và gRPC, và REST HTTP/2 có đủ.
4. **Lời gọi lạnh: gRPC chậm hơn nửa RTT.** REST HTTP/2 cần 2 RTT (bắt tay TCP, rồi yêu cầu/phản hồi). gRPC cần
   khoảng 2,5 RTT. Giả thuyết: client `grpc-netty` chỉ coi kênh sẵn sàng sau khi nhận SETTINGS của máy chủ, nên lời gọi đầu
   chờ thêm một lượt. OkHttp gửi yêu cầu ngay sau lời chào HTTP/2. **Chưa kiểm cơ chế này**; kiểm bằng cách bắt gói tin.
5. **CPU không đáng kể.** Chênh 12 µs (20 đơn) hay 100 µs (200 đơn) trên JVM, so với 60 ms chờ mạng. Trên điện thoại chậm
   hơn 5 đến 10 lần vẫn dưới 1 ms.

## 5. Giới hạn của phép đo (đọc trước khi trích số)

| Giới hạn | Ảnh hưởng |
|---|---|
| Không có TLS | Cộng thêm 1 RTT (TLS 1.3) cho cả hai bên như nhau; so sánh tương đối không đổi, số tuyệt đối nhỏ hơn thật |
| Client là JVM, không phải Android | Android gRPC dùng transport `grpc-okhttp`, có thể không có khoản "chờ SETTINGS" ở lời gọi lạnh. **Cần đo lại trên Android thật trước khi kết luận về lời gọi lạnh** |
| Proxy giả lập không có mất gói, TCP slow start, jitter | Mạng thật dao động hơn; số có thể lệch nhưng thiên lệch như nhau cho các biến thể |
| Một client, một kết nối | Không đo tải đồng thời nhiều client lên máy chủ (CPU máy chủ khi hàng nghìn kết nối) |
| Không đi qua Gateway | Hệ thống thật có thêm một chặng Gateway → service. gRPC tới client còn cần Gateway chuyển tiếp gRPC (chưa có) |
| Dữ liệu mẫu, một trang | Dữ liệu thật có thể ít lặp lại hơn, nén kém hơn; kích thước thật đo bằng `bench_api.py` |
| 30 đến 60 lời gọi ấm, 15 đến 30 lời gọi lạnh ở mạng chậm | p95 ít tin cậy; p50 ổn định (lệch giữa các lần chạy dưới 1 ms) |

## 6. Quyết định và việc nên làm

1. **Giữ REST + JSON cho API danh sách.** Số đo không có lợi ích hiệu năng cho gRPC; chi phí đổi (Gateway chuyển tiếp gRPC,
   web cần gRPC-Web hoặc Connect, mất công cụ `curl`/Swagger) đã nêu ở `thiet-ke-giao-dien.md` mục 5.
2. **Bảo đảm HTTP/2 giữa client và biên.** Nó mang lại phần lớn lợi ích mà ta từng gán cho gRPC. Cần: Ingress/Load balancer
   bật HTTP/2 (Nginx Ingress mặc định bật; kiểm khi triển khai Kubernetes ở Phase 6). Không có thay đổi mã.
3. **Giữ bật nén JSON ở Gateway** (đã làm ở U3). Đây là cải thiện lớn nhất đo được (-80% byte).
4. **Chỉ xem lại gRPC khi có nhu cầu mà REST không đáp ứng**, ví dụ phát sự kiện đơn hàng thời gian thực (server streaming),
   hoặc giao tiếp service với service (đã dùng gRPC cho việc này). Với phát sự kiện tới web, thử SSE trước.
5. **Việc còn mở:** đo lời gọi lạnh trên Android thật với `grpc-okhttp` (nếu muốn khép giả thuyết ở mục 4, điểm 4), và đo
   REST qua Gateway thật bằng `clients/perf/bench_api.py`.

## 7. Chạy lại

```bash
sh experiments/grpc-vs-rest/run.sh                    # đầy đủ, khoảng 3 phút
sh experiments/grpc-vs-rest/run.sh --quick            # nhanh
sh experiments/grpc-vs-rest/run.sh --quick --orders 200
mvn -o -Pperf -pl experiments/grpc-vs-rest -am test   # kiểm chính bộ đo (7 test)
```

Cần Maven và JDK 17+, không cần Docker hay backend. Lần đầu cần mạng để tải `tomcat-embed-core` và `okhttp-jvm`.

### Bộ đo được kiểm thế nào

`HarnessTest` kiểm: proxy cộng đúng RTT (ấm ~1 RTT, mở kết nối thêm ~1 RTT) và đúng băng thông; đếm byte đúng hai chiều;
kích thước JSON và Protobuf khớp công cụ tính tay; mọi API trả đúng số đơn qua proxy; HTTP/2 dùng một kết nối và tiêu đề
lần sau dưới 200 byte. Trong lúc làm, bản proxy đầu cộng thêm ~18 ms vì macOS gộp bộ hẹn giờ (`sleep` trễ); phát hiện bằng
`Calibration` và sửa bằng chờ bận đoạn cuối (xem `NetProxy`), sai số còn dưới 1,2 ms.
