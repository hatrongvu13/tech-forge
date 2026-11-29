-- order-service: lược đồ đơn hàng.
-- Quy ước giống identity: bảng số ít, tiền tố ord_; khóa chính uuid (UUIDv7, tăng dần theo thời gian);
-- cột của BaseEntity (id, version) và AuditableEntity (created_at, updated_at, created_by, updated_by).

CREATE TABLE ord_order (
    id             uuid          PRIMARY KEY,
    version        bigint        NOT NULL DEFAULT 0,
    created_at     timestamptz   NOT NULL,
    updated_at     timestamptz   NOT NULL,
    created_by     varchar(100),
    updated_by     varchar(100),
    code           varchar(32)   NOT NULL,
    owner_user_id  uuid          NOT NULL,
    status         varchar(20)   NOT NULL,
    total_amount   numeric(19,2) NOT NULL,
    currency       varchar(3)    NOT NULL,
    CONSTRAINT ux_ord_order_code UNIQUE (code),
    CONSTRAINT ck_ord_order_status CHECK (status IN ('NEW', 'PAID', 'CANCELLED')),
    CONSTRAINT ck_ord_order_amount CHECK (total_amount > 0)
);

-- Danh sách theo con trỏ sắp xếp theo id giảm dần (UUIDv7 = mới nhất trước); khóa chính đã đủ,
-- index theo người tạo phục vụ việc lọc theo chủ đơn khi cần.
CREATE INDEX ix_ord_order_owner ON ord_order (owner_user_id, id DESC);
