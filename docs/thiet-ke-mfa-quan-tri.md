# Thiết kế: MFA và quản trị identity đầy đủ (Phase 7)

Trạng thái: **đã làm** (M7-1 đến M7-7), jaxmac duyệt D1 đến D7 như đề xuất. Khác bản thiết kế ban đầu:

| Chỗ | Thiết kế | Đã làm | Lý do |
|---|---|---|---|
| Sửa hồ sơ | `PATCH` | `PUT` (thay cả ba trường) | Record Java không phân biệt "không gửi" với "gửi null" |
| Tắt MFA | `DELETE /me/mfa` có body | `POST /me/mfa/disable` | Nhiều client và proxy bỏ body của DELETE |
| Mã lỗi thêm | | `IDENTITY-4047` (phiên không có), `IDENTITY-4097` (đã bật MFA) | |
| Android | QR | Nút mở ứng dụng xác thực (`otpauth://`) và chép khóa | Điện thoại không quét được QR trên chính nó |

Phạm vi:

1. MFA (xác thực hai lớp) bằng ứng dụng TOTP và mã khôi phục. **Mặc định tắt.**
2. Admin xem, bắt buộc, và khôi phục (reset) MFA cho **người dùng cấp dưới**.
3. Hoàn thiện thêm, sửa, xóa cho người dùng, role, lần gán role, phiên đăng nhập, nhật ký. Lấp các chỗ trống ghi ở
   `docs/quan-tri-nguoi-dung.md` mục "Chưa có".

Không làm: SMS, email OTP (cần nhà cung cấp gửi tin), WebAuthn/passkey, cây tổ chức, multi-tenant, quên mật khẩu qua
email (chưa có notification-service).

---

## 1. Quyết định cần duyệt

| # | Câu hỏi | Đề xuất | Phương án khác |
|---|---|---|---|
| D1 | "Cấp dưới" là gì? | Người gọi **giữ mọi quyền** người kia đang có, và người kia **không phải chính mình** | Cây tổ chức (`manager_id`): cần bảng và màn hình riêng, URD chưa có |
| D2 | Loại MFA | TOTP (RFC 6238, Google Authenticator, Authy...) + 10 mã khôi phục dùng một lần | SMS/email: cần dịch vụ gửi tin, kém an toàn hơn |
| D3 | "Mặc định tắt" nghĩa là | Cờ toàn hệ thống `htv.identity.mfa.enabled=false`, **và** từng người dùng mặc định chưa bật | Chỉ cờ theo người dùng |
| D4 | Bắt buộc MFA đặt ở đâu | Theo **người dùng** (`mfa_required`) và theo **role** (`mfa_required`, ví dụ mọi role quản trị) | Chỉ theo người dùng |
| D5 | Thư viện TOTP | Tự viết bằng `javax.crypto.Mac` (khoảng 60 dòng), kiểm bằng vector chuẩn RFC 6238 | Thư viện ngoài: thêm phụ thuộc cho việc nhỏ |
| D6 | Xóa người dùng | Xóa mềm: trạng thái `DELETED`, giữ dòng cho nhật ký, tên đăng nhập không dùng lại | Xóa cứng: mất liên kết nhật ký và lần gán |
| D7 | Phản hồi đăng nhập khi cần MFA | `200` kèm `status: MFA_REQUIRED` và `challengeId`, chưa có token | `401` kèm dữ liệu: client khó phân biệt với sai mật khẩu |

Hệ quả của D1: `SUPER_ADMIN` (giữ `*`) là cấp trên của mọi người, kể cả `SUPER_ADMIN` khác. Không ai tự reset MFA hay
tự khóa mình qua API quản trị; việc của chính mình đi qua `/api/v1/me/...`.

---

## 2. Luật chung cho mọi thao tác quản trị

Áp dụng cho mọi API ghi lên một người dùng khác (sửa, đổi trạng thái, xóa, đặt mật khẩu, MFA, thu hồi phiên):

| Luật | Lỗi khi vi phạm | Ghi chú |
|---|---|---|
| Có quyền của API (`@RequirePermission`) | `COMMON-4030` (403, từ Gateway hoặc identity) | Như hiện nay |
| Người kia là cấp dưới (D1) | `IDENTITY-4032` (403) | Lớp mới `SubordinateGuard`, dùng lại `PermissionCodes.anyCovers` của `EscalationGuard` |
| Không chặn chính mình (khóa, xóa, reset MFA chính mình) | `IDENTITY-4032` | Việc của mình dùng `/me` |
| Không làm mất `SUPER_ADMIN` cuối cùng còn hoạt động | `IDENTITY-4095` (409) | Áp cho: khóa, tắt, xóa người dùng, thu hồi role, bỏ `*` khỏi role, xóa role |
| Không cấp quyền mình không có | `IDENTITY-4031` (403) | `EscalationGuard` có sẵn |
| Sửa đồng thời | `IDENTITY-4094` (409) | Body gửi kèm `version`; cột `version` đã có ở mọi bảng |
| Ghi nhật ký | | Một dòng `iam_audit_log` trong cùng giao dịch |
| Xóa cache quyền khi quyền đổi | | `PermissionCacheInvalidator` sau COMMIT, như hiện nay |
| Thu hồi phiên khi trạng thái bảo mật đổi | | Khóa, tắt, xóa, đặt mật khẩu, reset MFA: thu hồi mọi phiên và refresh token của người kia |

Người dùng `DELETED` không sửa được nữa (`IDENTITY-4041`, coi như không tồn tại), trừ khi đọc nhật ký.

---

## 3. MFA

### 3.1 Trạng thái của một người dùng

```mermaid
stateDiagram-v2
    [*] --> NONE
    NONE --> PENDING: tự đăng ký TOTP
    PENDING --> ACTIVE: nhập đúng mã đầu tiên
    PENDING --> NONE: hết hạn 10 phút hoặc hủy
    ACTIVE --> NONE: tự tắt, cần mã hiện tại
    ACTIVE --> NONE: admin reset
```

"Cần MFA khi đăng nhập" = cờ toàn hệ thống bật **và** (người dùng `ACTIVE` MFA **hoặc** `mfa_required` của người dùng
**hoặc** một role hiệu lực có `mfa_required`).

| Cờ hệ thống | MFA người dùng | Bắt buộc | Khi đăng nhập |
|---|---|---|---|
| tắt | bất kỳ | bất kỳ | Chỉ mật khẩu (như hiện nay) |
| bật | NONE | không | Chỉ mật khẩu |
| bật | ACTIVE | bất kỳ | Mật khẩu rồi mã MFA |
| bật | NONE | có | Mật khẩu rồi **bắt đăng ký** MFA, xong mới có token |

Tắt cờ hệ thống sau khi đã có người dùng bật MFA thì MFA bị bỏ qua. Identity ghi cảnh báo lúc khởi động nếu còn
factor `ACTIVE`.

### 3.2 Luồng đăng nhập

```mermaid
sequenceDiagram
    participant C as Client
    participant G as Gateway
    participant I as identity
    participant R as Redis
    C->>G: POST /auth/login
    G->>I: chuyển tiếp
    I->>I: kiểm mật khẩu như hiện nay
    alt không cần MFA
        I-->>C: 200 status AUTHENTICATED + token
    else cần MFA
        I->>R: lưu challenge 5 phút, tối đa 5 lần thử
        I-->>C: 200 status MFA_REQUIRED hoặc MFA_ENROLLMENT_REQUIRED + challengeId
        C->>G: POST /auth/mfa/verify challengeId + code
        G->>I: chuyển tiếp
        I->>R: lấy và kiểm challenge
        I->>I: kiểm TOTP hoặc mã khôi phục
        I-->>C: 200 status AUTHENTICATED + token
    end
```

- `challengeId`: 32 byte ngẫu nhiên, Redis chỉ giữ băm SHA-256 (giống refresh token). Gắn với người dùng, kênh
  (`web`/native), IP, user agent. Dùng một lần; sai quá 5 lần thì xóa challenge, phải đăng nhập lại.
- Sai mã MFA cũng tính vào `LoginAttemptLimiter` của người dùng đó. Như vậy đoán mã không vượt quá giới hạn sai mật khẩu.
- Chống dùng lại mã: lưu `last_used_step` (bước 30 giây). Mã có bước nhỏ hơn hay bằng bị từ chối.
- Cửa sổ chấp nhận: bước hiện tại ±1 (lệch đồng hồ điện thoại tới 30 giây).
- Lỗi chung cho mã sai hay mã đã dùng: `IDENTITY-4013` (401). Challenge sai hay hết hạn: `IDENTITY-4014` (401).
- `MFA_ENROLLMENT_REQUIRED`: challenge loại `ENROLL` chỉ dùng được cho hai API đăng ký TOTP ở 3.4 (gửi `challengeId`
  thay cho JWT). Xác nhận xong là có token luôn.

JWT thêm claim `amr` theo RFC 8176: `["pwd"]` hoặc `["pwd","otp"]`. Phiên lưu `amr` để refresh giữ đúng giá trị. Gateway
chưa dùng claim này; sau này có thể đòi `otp` cho route nhạy cảm.

### 3.3 Hợp đồng đăng nhập (đổi có cộng thêm)

`POST /api/v1/auth/login` trả `LoginResponse`:

| Trường | Khi `AUTHENTICATED` | Khi `MFA_REQUIRED` / `MFA_ENROLLMENT_REQUIRED` |
|---|---|---|
| `status` | `AUTHENTICATED` | như tên |
| `accessToken`, `tokenType`, `expiresIn`, `refreshToken` | như `TokenResponse` hiện nay | `null` |
| `challengeId` | `null` | có |
| `challengeExpiresIn` | `null` | giây còn lại |
| `methods` | `null` | `["TOTP","RECOVERY_CODE"]` |

`POST /api/v1/auth/mfa/verify` (công khai, như `/login`): body `{challengeId, code?, recoveryCode?}` (đúng một trong hai),
trả `LoginResponse` với `AUTHENTICATED`, đặt cookie refresh cho web như `/login`.

Client web và Android phải sửa: đọc `status`, hiện màn hình nhập mã. Khi cờ tắt, phản hồi chỉ thêm `status`, client cũ
vẫn chạy.

### 3.4 API tự quản MFA (`/api/v1/me/mfa`, cần JWT, không cần quyền riêng)

| API | Việc | Xác nhận lại |
|---|---|---|
| `GET /api/v1/me/mfa` | Trạng thái, số mã khôi phục còn, có bị bắt buộc không | |
| `POST /api/v1/me/mfa/totp` | Bắt đầu đăng ký: trả `secret` (base32) và `otpauthUri` để client vẽ QR. Factor `PENDING`, hết hạn 10 phút | Mật khẩu |
| `POST /api/v1/me/mfa/totp/confirm` | Body `{code}`. Đúng thì `ACTIVE`, trả **10 mã khôi phục một lần duy nhất** | Mã TOTP |
| `POST /api/v1/me/mfa/recovery-codes` | Tạo lại 10 mã mới, mã cũ hết hiệu lực | Mã TOTP |
| `POST /api/v1/me/mfa/disable` | Tắt MFA. Bị bắt buộc thì từ chối `IDENTITY-4033` (403) | Mật khẩu + mã TOTP |

Hai API đầu cũng nhận `challengeId` loại `ENROLL` thay cho JWT (luồng bắt đăng ký ở 3.2). Bật hay tắt MFA thu hồi
mọi phiên **khác** của chính người đó.

### 3.5 API quản trị MFA (cần quyền + cấp dưới)

| API | Quyền | Việc |
|---|---|---|
| `GET /api/v1/users/{id}/mfa` | `mfa:read` | Trạng thái, ngày bật, lần dùng cuối, số mã khôi phục còn, bắt buộc từ người dùng hay từ role nào |
| `PUT /api/v1/users/{id}/mfa/requirement` | `mfa:require` | Body `{required, version}`. Bật thì lần đăng nhập sau bị bắt đăng ký |
| `POST /api/v1/users/{id}/mfa/reset` | `mfa:reset` | **Khôi phục**: xóa factor và mọi mã khôi phục, thu hồi mọi phiên. Lần đăng nhập sau: bắt đăng ký lại nếu bị bắt buộc, nếu không thì chỉ mật khẩu |
| `PUT /api/v1/roles/{id}` (trường `mfaRequired`) | `role:update` | Bắt MFA cho mọi người mang role |

`GET` cũng theo luật cấp dưới: không xem được MFA của người mạnh hơn mình. Admin **không bao giờ** thấy secret hay mã
khôi phục. Khôi phục MFA không đặt lại mật khẩu; hai việc tách riêng.

Nhật ký: `MFA_ENROLLED`, `MFA_DISABLED`, `MFA_RECOVERY_REGENERATED`, `MFA_RECOVERY_USED`, `MFA_REQUIREMENT_CHANGED`,
`MFA_RESET`, `MFA_FAILED` (mã sai, không ghi mã).

### 3.6 Lưu bí mật

| Thứ | Cách lưu | Lý do |
|---|---|---|
| Secret TOTP (20 byte) | Mã hóa AES-256-GCM, khóa từ Secret `identity-mfa-keys`, lưu kèm `key_id` | Phải giải mã để kiểm mã, nên không băm được. Lộ DB không lộ secret |
| Mã khôi phục | HMAC-SHA256 với khóa riêng (pepper) trong cùng Secret | Mã 10 ký tự base32 (50 bit) đủ ngẫu nhiên, không cần BCrypt chậm |
| Challenge | Băm SHA-256 trong Redis, TTL 5 phút | Như refresh token |

Xoay khóa mã hóa: tệp khóa chứa nhiều khóa, khóa đầu để mã hóa, mọi khóa để giải mã (giống `gen_jwks.mjs`). Thêm lệnh
`--mfa` vào công cụ sinh khóa hoặc công cụ riêng `gen_mfa_keys.mjs`. Cờ bật mà thiếu tệp khóa: identity **không khởi
động** (báo lỗi rõ).

---

## 4. Quản trị identity đầy đủ

API có sẵn đánh dấu "có". Còn lại là mới. Mọi danh sách dùng `CursorPage` (như order-service), mặc định 20, tối đa 100.

### 4.1 Người dùng (`/api/v1/users`)

| API | Quyền | Việc |
|---|---|---|
| `POST /users` | `user:create` | có. Thêm `phone`, `mfaRequired` (tùy chọn) |
| `GET /users?q=&status=&roleId=&cursor=&size=` | `user:read` | Tìm theo tên đăng nhập, email, họ tên. Không trả `DELETED` trừ khi `status=DELETED` |
| `GET /users/{id}` | `user:read` | Chi tiết + lần gán role + tóm tắt MFA |
| `PUT /users/{id}` | `user:update` | Thay `email`, `phone`, `fullName` (bỏ trống là xóa). Kèm `version` |
| `PUT /users/{id}/status` | `user:change-status` | `ACTIVE`, `INACTIVE`, `LOCKED`. Kèm `version` |
| `POST /users/{id}/password` | `user:reset-password` | Admin đặt mật khẩu mới theo luật mật khẩu hiện có |
| `DELETE /users/{id}` | `user:delete` | Xóa mềm (D6): `DELETED`, kết thúc mọi lần gán (`effective_to = now`), xóa factor MFA |

Đổi trạng thái hợp lệ:

| Từ \ Sang | ACTIVE | INACTIVE | LOCKED | DELETED |
|---|---|---|---|---|
| ACTIVE | | được | được | qua `DELETE` |
| INACTIVE | được | | được | qua `DELETE` |
| LOCKED | được | được | | qua `DELETE` |
| DELETED | không | không | không | |

Sai: `IDENTITY-4004` (400). `LOCKED` khác khóa tạm vì sai mật khẩu (Redis, tự hết): `LOCKED` chỉ admin mở.

### 4.2 Tự quản tài khoản (`/api/v1/me`)

| API | Việc |
|---|---|
| `GET /me` | có |
| `PUT /me` | Thay `email`, `phone`, `fullName` của mình (bỏ trống là xóa) |
| `PUT /me/password` | Body `{currentPassword, newPassword}`. Thu hồi mọi phiên khác |
| `GET /me/sessions` | Phiên đang mở của mình (thiết bị, IP, thời gian) |
| `DELETE /me/sessions/{sessionId}` | Đăng xuất một thiết bị |

### 4.3 Role (`/api/v1/roles`)

| API | Quyền | Việc |
|---|---|---|
| `GET /roles` | `role:read` | có. Thêm `mfaRequired`, số người đang mang |
| `GET /roles/{id}` | `role:read` | Chi tiết |
| `POST /roles` | `role:create` | có. Thêm `mfaRequired` |
| `PUT /roles/{id}` | `role:update` | Sửa `name`, `description`, `mfaRequired`. Kèm `version`. Mã `code` không đổi |
| `PUT /roles/{id}/permissions` | `role:update` | Thay cả tập quyền. Thêm và bớt đều qua `EscalationGuard`. Khóa dòng role (tăng `version`) để hai lần thay chạy lần lượt |
| `DELETE /roles/{id}` | `role:delete` | Từ chối role hệ thống (`IDENTITY-4096`, 409) và role còn người mang (`IDENTITY-4093`, 409) |

Sửa role mà người gọi không giữ đủ quyền của role đó cũng bị `IDENTITY-4031` (không sửa được role mạnh hơn mình).

### 4.4 Lần gán role

| API | Quyền | Việc |
|---|---|---|
| `GET /users/{id}/roles` | `user:read` | Mọi lần gán, kể cả đã hết hạn (`active` true/false) |
| `POST /users/{id}/roles` | `user:assign-role` | có. Thêm luật cấp dưới |
| `DELETE /users/{id}/roles/{assignmentId}` | `user:assign-role` | có. Thêm luật cấp dưới và `SUPER_ADMIN` cuối |

Không có "sửa lần gán": thu hồi rồi gán lại, nhật ký rõ hơn.

### 4.5 Quyền, phiên, nhật ký

| API | Quyền | Việc |
|---|---|---|
| `GET /api/v1/permissions?service=` | `permission:read` | Danh mục quyền, chỉ đọc. Service tự đăng ký như hiện nay, không có thêm/xóa tay |
| `GET /users/{id}/sessions` | `session:read` | Phiên đang mở của người kia |
| `DELETE /users/{id}/sessions` | `session:revoke` | Đăng xuất người kia khỏi mọi thiết bị |
| `GET /api/v1/audit-logs?actorId=&entityType=&entityId=&action=&from=&to=&cursor=` | `audit:read` | Đọc nhật ký, mới nhất trước |

Access token còn sống tối đa 5 phút sau khi thu hồi phiên (JWT không thu hồi được). Chấp nhận như hiện nay.

### 4.6 Quyền mới

`user:read`, `user:update`, `user:change-status`, `user:reset-password`, `user:delete`, `role:update`, `role:delete`,
`permission:read`, `session:read`, `session:revoke`, `audit:read`, `mfa:read`, `mfa:require`, `mfa:reset`.

Tự đăng ký vào danh mục khi identity khởi động (quét `@RequirePermission`). `SUPER_ADMIN` có sẵn nhờ `*`. Gateway thêm
route cho các đường dẫn mới (`identity-admin` mở rộng, `identity-me`).

Gợi ý role mẫu (tạo bằng `seed_test_users.py`, không có trong migration):

| Role | Quyền | `mfaRequired` |
|---|---|---|
| `USER_ADMIN` | `user:*`, `session:*`, `mfa:*`, `role:read` | có |
| `AUDITOR` | `audit:read`, `user:read`, `role:read`, `permission:read` | không |

---

## 5. Dữ liệu (`V3__mfa_and_admin.sql`)

```sql
ALTER TABLE iam_user         ADD COLUMN mfa_required boolean NOT NULL DEFAULT false;
ALTER TABLE iam_role         ADD COLUMN mfa_required boolean NOT NULL DEFAULT false;
ALTER TABLE iam_user_session ADD COLUMN amr varchar(50) NOT NULL DEFAULT 'pwd';

CREATE TABLE iam_mfa_factor (
    id                uuid         PRIMARY KEY,
    version           bigint       NOT NULL DEFAULT 0,
    created_at        timestamptz  NOT NULL,
    updated_at        timestamptz  NOT NULL,
    created_by        varchar(100),
    updated_by        varchar(100),
    user_id           uuid         NOT NULL REFERENCES iam_user (id),
    type              varchar(20)  NOT NULL,
    status            varchar(20)  NOT NULL,
    secret_ciphertext bytea        NOT NULL,
    secret_key_id     varchar(64)  NOT NULL,
    last_used_step    bigint,
    confirmed_at      timestamptz,
    last_used_at      timestamptz,
    pending_expires_at timestamptz,
    CONSTRAINT ck_iam_mfa_factor_type   CHECK (type IN ('TOTP')),
    CONSTRAINT ck_iam_mfa_factor_status CHECK (status IN ('PENDING', 'ACTIVE')),
    CONSTRAINT ux_iam_mfa_factor_user_type UNIQUE (user_id, type)
);

CREATE TABLE iam_mfa_recovery_code (
    id          uuid         PRIMARY KEY,
    created_at  timestamptz  NOT NULL,
    user_id     uuid         NOT NULL REFERENCES iam_user (id),
    code_hash   varchar(64)  NOT NULL,
    used_at     timestamptz,
    CONSTRAINT ux_iam_mfa_recovery_code UNIQUE (user_id, code_hash)
);

-- Đọc nhật ký theo thời gian, và tìm người dùng
CREATE INDEX ix_iam_audit_log_created ON iam_audit_log (created_at DESC);
CREATE INDEX ix_iam_user_status       ON iam_user (status);
ALTER TABLE iam_audit_log ADD COLUMN detail varchar(500);  -- ví dụ "status ACTIVE->LOCKED", không chứa bí mật
```

Reset hay tắt MFA **xóa** dòng factor và mã khôi phục (không giữ bí mật cũ). Nhật ký vẫn ghi lại việc đó.

Tìm người dùng theo `q` dùng `lower(...) LIKE 'q%'` trên chỉ mục có sẵn; không thêm tìm kiếm toàn văn (số người dùng
nhỏ, YAGNI).

---

## 6. Cấu hình

```yaml
htv:
  identity:
    mfa:
      enabled: ${IDENTITY_MFA_ENABLED:false}
      issuer-name: ${IDENTITY_MFA_ISSUER_NAME:Tech Forge}   # tên hiện trong ứng dụng TOTP
      keys-location: ${IDENTITY_MFA_KEYS_LOCATION:}         # bắt buộc khi enabled=true
      challenge-ttl: 5m
      max-attempts: 5
      enrollment-ttl: 10m
      recovery-code-count: 10
```

TOTP cố định SHA-1, 6 chữ số, bước 30 giây: đây là cấu hình mọi ứng dụng TOTP hỗ trợ.

Kubernetes: thêm `IDENTITY_MFA_ENABLED: "false"` vào ConfigMap, Secret `identity-mfa-keys` mount vào
`/etc/identity/mfa`, mẫu trong `examples/secrets.example.yaml`. Công cụ `check_manifests.mjs` tự bắt nếu gõ sai tên biến.

---

## 7. Mã lỗi mới

| Mã | HTTP | Khi nào |
|---|---|---|
| `IDENTITY-4004` | 400 | Đổi trạng thái không hợp lệ |
| `IDENTITY-4005` | 400 | Gửi cả `code` và `recoveryCode`, hoặc không gửi cái nào |
| `IDENTITY-4013` | 401 | Mã MFA sai hoặc đã dùng |
| `IDENTITY-4014` | 401 | Challenge sai, hết hạn hoặc hết lượt thử |
| `IDENTITY-4032` | 403 | Người kia không phải cấp dưới, hoặc là chính mình |
| `IDENTITY-4033` | 403 | Tự tắt MFA khi đang bị bắt buộc |
| `IDENTITY-4045` | 404 | Chưa đăng ký MFA (xác nhận, tạo lại mã khôi phục) |
| `IDENTITY-4046` | 404 | Tính năng MFA đang tắt (mọi API MFA) |
| `IDENTITY-4093` | 409 | Xóa role còn người mang |
| `IDENTITY-4094` | 409 | `version` cũ (người khác vừa sửa) |
| `IDENTITY-4095` | 409 | Sẽ không còn `SUPER_ADMIN` nào hoạt động |
| `IDENTITY-4096` | 409 | Sửa mã hay xóa role hệ thống |

---

## 8. Cấu trúc code (theo lớp hiện có)

| Lớp | Thêm |
|---|---|
| `domain/model` | `mfa/MfaFactorEntity`, `mfa/MfaRecoveryCodeEntity`; trường `mfaRequired` ở `UserEntity`, `RoleEntity`; `amr` ở `UserSessionEntity` |
| `domain/repository` | `MfaFactorRepository`, `MfaRecoveryCodeRepository`; hàm tìm, đếm ở `UserRepository`, `AuditLogRepository`, `SessionRepository` |
| `application` | `SubordinateGuard`, `LastSuperAdminGuard`, `MfaPolicy` (quyết định "cần MFA"), `Totp` (RFC 6238, thuần Java) |
| `application/port` | `SecretCipher` (AES-GCM), `RecoveryCodeHasher`, `MfaChallengeStore` |
| `application/usecase` | `Verify/Enroll/ConfirmMfa`, `Disable/RegenerateRecovery`, `AdminMfa` (read, require, reset), `ListUsers`, `GetUser`, `UpdateUser`, `ChangeUserStatus`, `AdminSetPassword`, `DeleteUser`, `ChangeOwnPassword`, `Sessions`, `UpdateRole`, `ReplaceRolePermissions`, `DeleteRole`, `ListPermissions`, `ListAuditLogs` |
| `infrastructure/security` | `AesGcmSecretCipher`, `HmacRecoveryCodeHasher`, `RedisMfaChallengeStore`, `MfaProperties`, `MfaKeys` |
| `interfaces/rest` | `MfaController` (`/auth/mfa`), `MeMfaController`, `MeController` mở rộng, `UserAdminController` và `RoleAdminController` mở rộng, `UserMfaAdminController`, `PermissionController`, `AuditLogController` |

`LoginUseCase` chỉ đổi ở cuối: sau khi kiểm mật khẩu, hỏi `MfaPolicy`; cần thì tạo challenge thay vì mở phiên. Phần mở
phiên và phát token tách ra `SessionIssuer` để `/login` và `/auth/mfa/verify` dùng chung.

---

## 9. Kiểm thử

| Nhóm | Ca chính |
|---|---|
| `Totp` | Vector RFC 6238 (SHA-1, 6 chữ số), cửa sổ ±1, từ chối bước đã dùng |
| Đăng nhập | Cờ tắt: không đổi gì. Có MFA: không có token khi chưa nhập mã. Mã đúng: có token, `amr` có `otp`. Sai 5 lần: challenge mất. Mã khôi phục dùng hai lần: lần hai sai. Challenge của người A không dùng cho người B |
| Bắt buộc | Từ người dùng, từ role. Chưa đăng ký thì bắt đăng ký, xong có token |
| Cấp dưới | Admin `user:*` reset MFA người chỉ có `order:read`: được. Reset MFA `SUPER_ADMIN`: `4032`. Tự reset: `4032` |
| `SUPER_ADMIN` cuối | Khóa, xóa, thu hồi role, bỏ `*`, xóa role: đều `4095` |
| CRUD | Mỗi API: đúng quyền, thiếu quyền, `version` cũ, nhật ký có dòng, phiên bị thu hồi khi cần |
| Bí mật | Secret TOTP trong DB khác bản gốc; không có trong phản hồi admin, log, nhật ký |
| Repository | Truy vấn mới chạy trên Postgres thật (Testcontainers nếu có Docker, nếu không thì jaxmac chạy tay) |

---

## 10. Thứ tự làm

| Mốc | Nội dung | Phụ thuộc |
|---|---|---|
| M7-1 | Migration V3, luật chung (`SubordinateGuard`, `SUPER_ADMIN` cuối, `version`), CRUD người dùng, role, lần gán | |
| M7-2 | `/me`, phiên, danh mục quyền, nhật ký | M7-1 |
| M7-3 | Lõi MFA: `Totp`, mã hóa, khóa, cấu hình, công cụ sinh khóa | |
| M7-4 | Đăng nhập có MFA, tự đăng ký, mã khôi phục, `amr` | M7-3 |
| M7-5 | API quản trị MFA, `mfaRequired` theo role | M7-1, M7-4 |
| M7-6 | Gateway route mới, OpenAPI, sinh lại hợp đồng client, K8s ConfigMap/Secret | M7-2, M7-5 |
| M7-7 | Web và Android: màn hình nhập mã, đăng ký (QR), mã khôi phục; trang quản trị tối thiểu | M7-6 |

Thư viện vẽ QR cho web và Android: tra version thật ở npm và Maven trước khi chọn (chưa chọn ở bản thiết kế này).

## 11. Rủi ro

| Rủi ro | Cách giảm |
|---|---|
| Mất khóa `identity-mfa-keys` = mọi người mất MFA | Sao lưu Secret; admin reset được từng người |
| Admin bị mất điện thoại và là `SUPER_ADMIN` duy nhất | Mã khôi phục; nếu mất cả mã: tắt cờ hệ thống tạm thời (ghi nhật ký) rồi đăng ký lại |
| Luật cấp dưới theo quyền: hai admin cùng quyền là cấp dưới của nhau | Đúng với D1. Muốn chặt hơn thì cần cây tổ chức (ngoài phạm vi) |
| Access token sống 5 phút sau khi khóa hay reset | Chấp nhận (như hiện nay); muốn nhanh hơn cần danh sách thu hồi ở Gateway |
| Client cũ không hiểu `MFA_REQUIRED` | Chỉ xảy ra khi bật cờ; cập nhật client trước khi bật |
