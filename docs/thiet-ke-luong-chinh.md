# Thiết kế luồng chính F1 (chờ duyệt, chưa code)

Mục tiêu: chạy thật, từ đầu đến cuối, một luồng: **đăng nhập → gọi API qua Gateway → service kiểm quyền → trả dữ liệu**.
Không đa tenant. Giữ thiết kế `thiet-ke-phase2.md`, trừ chỗ đính chính ở mục 1.

## 1. Đính chính so với Phase 2

Phase 2, D5 ghi token "đã có trên Spring Authorization Server". **Sai với repo này.** Khảo sát lại cho thấy:

| Thành phần | Thực tế |
|---|---|
| identity: đăng nhập, phát token, JWKS, REST | **Chưa có** (thư mục `interfaces/rest` rỗng, không có Spring Security) |
| identity: bảng `iam_user_session`, `iam_user_token` (chỉ REFRESH, lưu băm) | Có trong V1 |
| identity: gRPC lấy quyền + đồng bộ danh mục, xóa cache Redis | Có |
| identity: người dùng quản trị đầu tiên | Chưa có (V2 chỉ tạo role `SUPER_ADMIN`) |
| gateway | 1 file, chưa có cấu hình |
| order-service | Chỉ có khung package, chưa có endpoint |
| Docker daemon | Chưa chạy (có `colima`, chưa khởi động) |

## 2. Luồng F1

```mermaid
sequenceDiagram
    participant C as Client
    participant G as Gateway
    participant I as Identity
    participant R as Redis
    participant O as order-service
    C->>G: POST /api/v1/auth/login
    G->>I: chuyển tiếp
    I-->>C: access JWT (5 phút) + refresh
    C->>G: GET /api/v1/orders (Bearer)
    G->>G: kiểm JWT bằng JWKS
    G->>O: chuyển tiếp JWT + correlation-id
    O->>O: kiểm JWT, @RequirePermission("order:read")
    O->>R: quyền của user
    alt Redis thiếu
        O->>I: gRPC GetUserPermissions
        I->>R: ghi lại
    end
    O-->>C: danh sách đơn (qua Gateway)
```

Kiểm thật 5 tình huống: (1) đúng quyền → 200, (2) thiếu quyền → 403, (3) token hết hạn → 401, (4) tắt Identity khi Redis còn khóa → vẫn 200, (5) tắt Identity và Redis thiếu khóa → 503 (từ chối).

## 3. Cách phát token: ĐÃ CHỌN A (jaxmac duyệt). Bảng so sánh giữ để tham khảo

Phạm vi client: Web và Android (iOS để sau). Client giữ REST + JSON, xem `thiet-ke-giao-dien.md` mục 5.

| | A. Mỏng, tự viết trên thư viện ký | B. Spring Authorization Server (OAuth2 + PKCE) |
|---|---|---|
| Hợp bảng V1 hiện có | Có, dùng đúng `iam_user_session/token` | Không, dùng bảng riêng của SAS, bỏ bảng V1 |
| Lượng code | ~400 dòng, 4 endpoint | Ít code, nhiều cấu hình |
| Chuẩn cho app native | Đăng nhập bằng form trong app, gọi API | Mở trình duyệt hệ thống + PKCE (chuẩn RFC 8252, thư viện AppAuth) |
| Rủi ro | Code bảo mật tự viết, cần test kỹ | Ít rủi ro hơn, khó học hơn |
| Học được | Hiểu sâu phát token, xoay refresh | Hiểu OAuth2/OIDC chuẩn ngành |
| Đổi sang cái kia sau này | Dễ: service chỉ thấy JWT + JWKS, không đổi | Dễ, vì lý do trên |

**Đề xuất: A** cho F1 (nhỏ, khớp thiết kế đã duyệt, ký bằng thư viện Nimbus sẵn có qua resource-server). Chuyển sang B sau không ảnh hưởng Gateway và service.

### Thiết kế A

Endpoint (identity, công khai qua Gateway):

| Method + đường dẫn | Việc |
|---|---|
| `POST /api/v1/auth/login` | `{username, password}` → access + refresh |
| `POST /api/v1/auth/refresh` | đổi refresh cũ lấy cặp mới (xoay vòng) |
| `POST /api/v1/auth/logout` | thu hồi phiên |
| `GET /.well-known/jwks.json` | khóa công khai (có `kid`) |
| `GET /api/v1/me` | thông tin user + danh sách quyền, **chỉ để ẩn/hiện giao diện** (server vẫn kiểm quyền thật) |

Quy tắc:
- Access token: ES256 hoặc RS256, 5 phút. Claim: `sub, iss, aud, iat, exp, jti, sid`. **Không có quyền.**
- Refresh token: 256 bit ngẫu nhiên, lưu SHA-256 (đã có cột `token_hash`), 14 ngày, **xoay vòng**. Dùng lại refresh cũ = coi như bị lộ → thu hồi cả phiên.
- Mật khẩu: BCrypt/Argon2 của Spring Security. Sai 5 lần khóa tạm 15 phút. Trả lỗi chung, không nói "sai tên" hay "sai mật khẩu".
- Khóa ký: nạp từ file/Secret (biến môi trường), không nằm trong repo. Dev: tự sinh khi khởi động (chỉ profile dev).
- Web: refresh nằm trong cookie `HttpOnly; Secure; SameSite=Strict`. App native: refresh trả trong body, cất ở Keychain/Keystore.
- Người dùng quản trị đầu tiên: nếu bảng user rỗng và có biến `BOOTSTRAP_ADMIN_PASSWORD`, tạo `admin` gán `SUPER_ADMIN`. Không có mật khẩu mặc định trong repo.

## 4. Việc cần làm (mỗi mốc nhỏ, chạy test nền trước, không commit khi chưa yêu cầu)

| Mốc | Việc | Kiểm tra |
|---|---|---|
| F1-0 | `deployment/docker/compose.yml`: Postgres + Redis, khởi động `colima` | `docker compose ps` khỏe |
| F1-1 | Identity: REST đăng nhập/làm mới/đăng xuất, JWKS, bootstrap admin | Gọi thật bằng curl |
| F1-2 | order-service: `GET /api/v1/orders` có `@RequirePermission("order:read")`, DB riêng + Flyway | Khởi động, catalog tự đăng ký |
| F1-3 | Gateway: route, kiểm JWT, xóa header giả, chuyển tiếp | Tình huống 1-3 |
| F1-4 | Gateway/service: retry, breaker, từ chối khi không có quyền | Tình huống 4-5 |
| F1-5 | OpenAPI cho giao diện (xem `thiet-ke-giao-dien.md`) | File spec sinh ra, kiểm bằng công cụ |

## 5. Rủi ro

- Khởi động `colima` dùng RAM/CPU máy bạn. Hoàn tác: `colima stop`.
- Tự viết phát token là phần nhạy cảm nhất. Cần test: hết hạn, sai chữ ký, `aud` sai, dùng lại refresh.
- Chưa có cụm K8s thật, nên F1 chạy bằng compose ở máy. K8s kiểm bằng dry-run ở Phase 6.
