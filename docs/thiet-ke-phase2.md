# Thiết kế Phase 2: Kiến trúc Backend Foundation (chờ duyệt)

Trạng thái: **chờ duyệt, chưa code**. Căn cứ: URD v1.0 và khảo sát Phase 1 (build `mvn -o -DskipTests verify` xanh).

## 1. Hiện trạng ngắn

| Phần | Đã có | Thiếu |
|---|---|---|
| Stack | Java 17, Boot 4.0.9, Cloud 2025.1.4, gRPC 1.85.1 | Không đổi |
| Starters | core, web, security, grpc, jpa, cached, tracing, feign + bundles | Không thêm starter mới |
| Identity | 57 file, Flyway V1/V2, 3 proto (query, catalog, identity) | Rà soát token, xóa cache |
| Cache quyền | `PermissionCacheStore` (ghi Lua, xóa), `RedisPermissionProvider`, `GrpcPermissionProvider` | Nối vào Gateway |
| Gateway | 1 file Java, pom có WebFlux + Resilience4j + Redis | Toàn bộ logic |
| Deploy | `deployment/docker`, `deployment/k8s` rỗng | Toàn bộ |
| Tài liệu | Đã xóa | Viết lại ngắn |

## 2. Quyết định cần duyệt

| # | Quyết định | Lựa chọn đề xuất | Lý do |
|---|---|---|---|
| D1 | Giữ stack và version | Giữ nguyên | Build xanh, không có lý do nâng |
| D2 | Cache quyền | **Redis duy nhất**, khóa `iam:perm:user:{userId}`, TTL 10 phút (đã có) | Giảm tải DB chính, nhiều instance cùng thấy một dữ liệu |
| D3 | Cache cấp 2 trong RAM (Caffeine) | **Không làm** | Tránh lạm dụng. Chỉ thêm khi đo thấy Redis là nút thắt |
| D4 | Cache khác (user, role, token) | **Không cache** | Chỉ quyền theo user mới đọc nhiều và ít đổi |
| D5 | Token | JWT ký bất đối xứng, có `kid`, JWKS công khai, access 5 phút, refresh xoay vòng | Đã có trên SAS. Không nhúng quyền |
| D6 | Thu hồi | Thu hồi refresh token. Access token để hết hạn (5 phút). Khóa user thì xóa cache quyền | Không cần danh sách đen, ít trạng thái |
| D7 | Cách service tin danh tính | **Cách B**: Gateway chuyển tiếp JWT, service kiểm lại bằng JWKS đã cache | Không cần tin header. Kiểm chữ ký rẻ, không gọi mạng |
| D8 | Phân quyền | Gateway: chỉ kiểm quyền thô theo route (nếu route khai báo). Service: `@RequirePermission` (đã có) | Không để Gateway là nơi duy nhất |
| D9 | gRPC nội bộ | Xác thực service bằng mTLS (đã có `PeerIdentityInterceptor`). Gắn `user-id` làm metadata | Đúng quy tắc: chữ ký user chỉ kiểm ở biên ngoài |
| D10 | Phơi ra ngoài | Chỉ Gateway và Identity (cần cho login/JWKS) | URD mục 8.1 |

## 3. Luồng chính

```mermaid
sequenceDiagram
    participant C as Client
    participant G as Gateway
    participant R as Redis
    participant I as Identity (gRPC)
    participant S as Service nghiệp vụ
    C->>G: REST + JWT
    G->>G: Xóa header X-* do client gửi
    G->>G: Kiểm chữ ký, iss, aud, exp (JWKS cache)
    G->>R: GET quyền theo userId
    alt Redis có
        R-->>G: tập quyền
    else Redis thiếu hoặc lỗi
        G->>I: GetUserPermissions (deadline 2s)
        I-->>G: tập quyền (và ghi lại Redis)
    end
    G->>S: JWT + correlation-id + trace-id + request-id
    S->>S: Kiểm JWT, đọc quyền từ Redis, @RequirePermission
    S-->>G: kết quả
    G-->>C: kết quả
```

Quyền hiệu lực của user thay đổi như sau:

```mermaid
sequenceDiagram
    participant A as Admin
    participant I as Identity
    participant DB as DB identity
    participant R as Redis
    A->>I: Đổi role / quyền / khóa user
    I->>DB: Ghi (một giao dịch)
    I->>R: Xóa khóa của user bị ảnh hưởng (sau commit)
    Note over R: Lần đọc kế tiếp thiếu -> hỏi Identity -> ghi lại
```

## 4. Chịu lỗi (Gateway gọi Identity)

| Mục | Giá trị đề xuất |
|---|---|
| Deadline mỗi RPC | 2 giây (trần URD: 3-5 giây) |
| Retry | Tối đa 2 lần, chỉ lỗi `UNAVAILABLE` và `DEADLINE_EXCEEDED`, có backoff + jitter, nằm trong deadline tổng |
| Lỗi không retry | `NOT_FOUND`, `PERMISSION_DENIED`, `INVALID_ARGUMENT` |
| Circuit breaker | Resilience4j: mở khi lỗi >50% trên 20 lời gọi; chờ 10 giây; thử 3 lời gọi |
| Fallback | Redis còn khóa chưa hết TTL thì dùng. Không có thì **từ chối** (503) route cần quyền. Không bao giờ tự cho phép |
| Stale | Không dùng dữ liệu quá TTL |
| Quan sát | Log + metric: số lần miss, lỗi Identity, trạng thái breaker |

Ghi chú: khi Redis chết, mọi request đi qua gRPC tới Identity. Breaker chặn Identity bị quá tải.

## 5. Chuẩn metadata

| Trường | HTTP header | gRPC metadata | Nguồn |
|---|---|---|---|
| user-id | (lấy từ `sub` của JWT) | `x-user-id` | Gateway, sau khi kiểm JWT |
| correlation-id | `X-Correlation-Id` | `x-correlation-id` | Gateway sinh nếu thiếu |
| request-id | `X-Request-Id` | `x-request-id` | Gateway sinh |
| trace-id | `traceparent` (W3C) | `traceparent` | Tracing-starter |
| source-service | không | `x-source-service` | Lấy từ chứng chỉ mTLS, không tin giá trị tự khai |
| roles, permissions | **không truyền** | **không truyền** | Tra từ Redis tại chỗ |
| tenant-id | không làm | không làm | Chưa có nhu cầu đa tenant |

Quy tắc: Gateway xóa mọi header `X-User-*` từ client. Service không tin header danh tính tự khai. Dùng lại `GrpcMetadataKeys`, không thêm lớp mới.

## 6. Cấu trúc module (giữ nguyên, chỉ thêm vào chỗ có sẵn)

- `apps/gateway`: thêm filter JWT, filter quyền thô, client gRPC dùng `grpc-starter`, route cấu hình bằng YAML.
- `services/identity-service`: rà soát, không viết lại.
- `services/order-service` làm **service mẫu** (không tạo module template riêng). Thêm `docs/tao-service-moi.md` ghi các bước copy.
- `deployment/docker`, `deployment/k8s`: manifest thường (Deployment, Service, ConfigMap, Secret mẫu, NetworkPolicy). Không dùng Helm hay Kustomize.

## 7. Kubernetes

| Thành phần | Nội dung |
|---|---|
| Deployment | 2 replica cho Gateway và Identity; rolling update `maxUnavailable: 0` |
| Probe | startup, readiness, liveness trên cổng quản trị (đã tách loopback ở starter) |
| Tắt êm | `server.shutdown=graceful`, `terminationGracePeriodSeconds` > thời gian shutdown gRPC (30s), `preStop` sleep ngắn |
| Tài nguyên | requests + limits cho mọi container |
| Cấu hình | ConfigMap cho tham số; Secret cho khóa ký, mật khẩu DB, Redis (chỉ file mẫu, không có giá trị thật) |
| Mạng | NetworkPolicy mặc định chặn hết, rồi mở từng đường bên dưới |

Ma trận NetworkPolicy:

| Từ | Đến | Cổng |
|---|---|---|
| Ingress | Gateway, Identity | HTTP |
| Gateway | Identity | gRPC |
| Gateway | Service nghiệp vụ | HTTP |
| Service nghiệp vụ | Identity | gRPC (đồng bộ danh mục quyền, hỏi quyền) |
| Identity, Gateway, Service | Redis | 6379 |
| Mỗi service | DB riêng | 5432 |

## 8. Kế hoạch triển khai (mỗi mốc nhỏ, chạy baseline trước, không commit khi chưa được yêu cầu)

| Mốc | Việc | Kiểm tra |
|---|---|---|
| P3 | Rà soát Identity: token không chứa quyền, JWKS + `kid`, xóa cache sau commit, deadline gRPC | Test hiện có + chạy thật login → lấy quyền |
| P4a | Gateway: route, kiểm JWT, xóa header giả | Gọi thật có/không token |
| P4b | Gateway: đọc Redis, rơi về gRPC, breaker, retry | Tắt Identity, tắt Redis, xem kết quả từ chối đúng |
| P4c | Chuẩn metadata + chuyển tiếp JWT | Service mẫu thấy đúng user |
| P5 | Service mẫu + hướng dẫn tạo service mới | Tạo thử service giả |
| P6 | Dockerfile (Jib đã có), manifest K8s | `kubectl apply --dry-run=client` |
| P7 | Build đủ, chạy thật, báo cáo nghiệm thu | Bảng tiêu chí URD mục 16 |

## 9. Rủi ro và điều chưa chắc

- Chưa có cụm K8s thật ở máy: chỉ kiểm được manifest bằng dry-run, chưa kiểm rolling update thật.
- Người dùng quản trị đầu tiên: đã có `V2__seed_super_admin.sql`, cần kiểm cách đặt mật khẩu an toàn (không để mật khẩu cố định trong repo).
- Redis chết kéo tải về Identity: breaker và deadline chặn lan, nhưng độ trễ tăng.
- Xóa cache sau commit có khe hở nhỏ (TTL 10 phút là mức chịu sai tối đa).

## 10. Phạm vi KHÔNG làm

IAM đa tầng, role kế thừa, CQRS, Event Sourcing, message broker, cache RAM cấp 2, đa tenant, Helm/Kustomize, service mesh, bộ test lớn.
