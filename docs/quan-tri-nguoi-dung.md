# Quản trị người dùng, role và MFA

Mọi API ở identity, đi qua Gateway (`http://localhost:8000`). Mô tả đầy đủ (mã lỗi từng API) ở
`clients/contract/openapi.json`. Thiết kế và lý do: `docs/thiet-ke-mfa-quan-tri.md`.

## Luật chung cho thao tác lên người khác

| Luật | Lỗi |
|---|---|
| Có quyền của API | `COMMON-4030` (403) |
| Người kia là **cấp dưới**: mình giữ mọi quyền họ đang hoặc sắp giữ, và họ không phải chính mình | `IDENTITY-4032` (403) |
| Không cấp, thu hồi, sửa role có quyền mình không giữ | `IDENTITY-4031` (403) |
| Không làm mất người cuối cùng giữ `*` còn hoạt động | `IDENTITY-4095` (409) |
| Gửi `version` đọc được lần trước; người khác vừa sửa thì bị từ chối | `IDENTITY-4094` (409) |

Mỗi thao tác ghi một dòng `iam_audit_log` (người làm, IP, mô tả ngắn, không có bí mật). Khóa, tắt, xóa, đặt mật khẩu,
reset MFA thì đăng xuất người kia khỏi mọi thiết bị (access token cũ còn sống tối đa 5 phút).

## API

| API | Quyền | Việc |
|---|---|---|
| `POST /api/v1/users` | `user:create` | Tạo người dùng (chưa có role) |
| `GET /api/v1/users?q=&status=&roleId=&cursor=&limit=` | `user:read` | Tìm, mới nhất trước, phân trang con trỏ |
| `GET /api/v1/users/{id}` | `user:read` | Chi tiết và mọi lần gán role |
| `PUT /api/v1/users/{id}` | `user:update` | Thay email, điện thoại, họ tên |
| `PUT /api/v1/users/{id}/status` | `user:change-status` | `ACTIVE`, `INACTIVE`, `LOCKED` |
| `POST /api/v1/users/{id}/password` | `user:reset-password` | Đặt mật khẩu mới |
| `DELETE /api/v1/users/{id}` | `user:delete` | Xóa mềm (`DELETED`, không khôi phục) |
| `GET /api/v1/users/{id}/roles` | `user:read` | Lần gán role |
| `POST /api/v1/users/{id}/roles` | `user:assign-role` | Gán role |
| `DELETE /api/v1/users/{id}/roles/{assignmentId}` | `user:assign-role` | Thu hồi |
| `GET /api/v1/users/{id}/sessions` | `session:read` | Phiên đang mở |
| `DELETE /api/v1/users/{id}/sessions` | `session:revoke` | Đăng xuất khỏi mọi thiết bị |
| `GET /api/v1/users/{id}/mfa` | `mfa:read` | Trạng thái MFA |
| `PUT /api/v1/users/{id}/mfa/requirement` | `mfa:require` | Bắt hay bỏ bắt bật MFA |
| `POST /api/v1/users/{id}/mfa/reset` | `mfa:reset` | Khôi phục MFA (xóa MFA, đăng xuất) |
| `GET /api/v1/roles`, `GET /api/v1/roles/{id}` | `role:read` | Role, quyền, số người mang |
| `POST /api/v1/roles` | `role:create` | Tạo role |
| `PUT /api/v1/roles/{id}` | `role:update` | Tên, mô tả, bắt buộc MFA |
| `PUT /api/v1/roles/{id}/permissions` | `role:update` | Thay cả tập quyền |
| `DELETE /api/v1/roles/{id}` | `role:delete` | Xóa role không còn ai mang |
| `GET /api/v1/permissions` | `permission:read` | Danh mục quyền (chỉ đọc) |
| `GET /api/v1/audit-logs` | `audit:read` | Nhật ký |

Tự quản (chỉ cần JWT): `GET/PUT /api/v1/me`, `PUT /api/v1/me/password`, `GET /api/v1/me/sessions`,
`DELETE /api/v1/me/sessions/{id}`, `GET /api/v1/me/mfa`, `POST /api/v1/me/mfa/totp` (+ `/confirm`),
`POST /api/v1/me/mfa/recovery-codes`, `POST /api/v1/me/mfa/disable`.

## MFA

Mặc định **tắt** cả hệ thống (`IDENTITY_MFA_ENABLED=false`): đăng nhập chỉ cần mật khẩu, mọi API MFA trả
`IDENTITY-4046`. Bật: tạo file khóa bằng `node deployment/k8s/tools/gen_mfa_keys.mjs <tệp>`, đặt
`IDENTITY_MFA_KEYS_LOCATION=file:<tệp>` và `IDENTITY_MFA_ENABLED=true`. Khi phát triển có thể dùng
`IDENTITY_MFA_EPHEMERAL_KEYS=true` (mọi đăng ký mất khi khởi động lại).

| Tình huống | Đăng nhập |
|---|---|
| Chưa bật, không bị bắt buộc | Chỉ mật khẩu |
| Đã bật | Mật khẩu, rồi mã 6 số hoặc một mã khôi phục |
| Bị bắt buộc (bởi admin hay bởi role có `mfaRequired`) mà chưa bật | Mật khẩu, rồi phải đăng ký ngay |

Nhập mã sai tính chung với giới hạn đăng nhập sai (5 lần, khóa 15 phút). Một mã chỉ dùng một lần.

## Web

Đăng nhập có bước MFA. Bấm tên mình ở đầu trang: trang **Bảo mật tài khoản** (bật, tắt MFA, tạo lại mã khôi phục).
Người có `user:read` thấy **Quản trị người dùng**: tìm người dùng, khóa, mở khóa, bắt buộc MFA, khôi phục MFA.

## Thử ca 403

```bash
SEED_ADMIN_PASSWORD='<mật khẩu admin>' python3 deployment/dev/seed_test_users.py
```

| Người dùng | Role | Quyền | Kết quả |
|---|---|---|---|
| `reader` | `ORDER_READER` | `order:read` | Thấy danh sách đơn, không thấy "Tạo đơn mới" |
| `limited` | `NO_ACCESS` | không | Danh sách đơn báo không có quyền, không có nút Thử lại |

## Chưa có

- Android: chưa có màn bảo mật tài khoản và quản trị (có đăng nhập với MFA, bắt buộc đăng ký, mã khôi phục).
- Quên mật khẩu qua email (chưa có notification-service).
- Truy vấn mới chưa chạy trên Postgres thật (chỉ kiểm bằng mock); chạy thử trước khi dùng thật.
