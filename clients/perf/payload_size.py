#!/usr/bin/env python3
"""So kích thước một trang danh sách đơn: JSON (REST) và Protobuf (gRPC), thô và nén. Chỉ dùng thư viện chuẩn.

    python3 clients/perf/payload_size.py [số đơn mỗi trang, mặc định 20]

Dữ liệu mẫu có dạng giống thật (UUIDv7, mã đơn, số tiền, thời gian). Phần Protobuf được mã hóa tay đúng quy tắc
wire format, nên đây là kích thước thật của bản mã hóa Protobuf, không phải ước đoán theo phần trăm.
Đầu vào cho mốc U4 (so REST với gRPC). Kích thước chỉ là MỘT mặt của hiệu năng: xem thêm độ trễ ở bench_api.py.
"""
import gzip
import json
import sys
import zlib
from datetime import datetime, timedelta, timezone

ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
STATUS = ["NEW", "PAID", "CANCELLED"]


def sample_orders(n):
    base = datetime(2026, 11, 30, 12, 0, 0, 123000, tzinfo=timezone.utc)
    orders = []
    for i in range(n):
        orders.append({
            "id": f"0192f3a4-{7000 + i:04x}-7c1e-9a3b-{10**11 + i * 7919:012x}"[:36],
            "code": "ORD-" + "".join(ALPHABET[(i * 7 + k * 13) % len(ALPHABET)] for k in range(10)),
            "status": STATUS[i % 3],
            "totalAmount": 50000 + i * 12500.5,
            "currency": "USD" if i % 5 == 0 else "VND",
            "createdAt": (base - timedelta(hours=i)),
        })
    return orders


def rest_json(orders, next_cursor):
    items = [{**o, "createdAt": o["createdAt"].strftime("%Y-%m-%dT%H:%M:%S.%f")[:-3] + "Z"} for o in orders]
    envelope = {"traceId": "7f33e8de1bc6467998eb0b08759f507d", "code": "COMMON-0000", "message": "Success",
                "data": {"items": items, "nextCursor": next_cursor}}
    return json.dumps(envelope, separators=(",", ":"), ensure_ascii=False).encode()


# ---- Protobuf wire format (https://protobuf.dev/programming-guides/encoding/) ----
def varint(value):
    out = bytearray()
    while True:
        byte = value & 0x7F
        value >>= 7
        if value:
            out.append(byte | 0x80)
        else:
            out.append(byte)
            return bytes(out)


def field_len(number, payload):
    return varint(number << 3 | 2) + varint(len(payload)) + payload


def field_varint(number, value):
    return varint(number << 3 | 0) + varint(value)


def field_double(number, value):
    import struct
    return varint(number << 3 | 1) + struct.pack("<d", value)


def proto_order(o):
    """message Order { string id=1; string code=2; Status status=3; double total_amount=4; string currency=5; Timestamp created_at=6; }"""
    seconds = int(o["createdAt"].timestamp())
    nanos = o["createdAt"].microsecond * 1000
    timestamp = field_varint(1, seconds) + (field_varint(2, nanos) if nanos else b"")
    return (field_len(1, o["id"].encode()) + field_len(2, o["code"].encode()) +
            field_varint(3, STATUS.index(o["status"]) + 1) + field_double(4, o["totalAmount"]) +
            field_len(5, o["currency"].encode()) + field_len(6, timestamp))


def grpc_page(orders, next_cursor):
    """message ListOrdersResponse { repeated Order items=1; string next_cursor=2; } + 5 byte khung gRPC."""
    body = b"".join(field_len(1, proto_order(o)) for o in orders)
    if next_cursor:
        body += field_len(2, next_cursor.encode())
    return b"\x00" + len(body).to_bytes(4, "big") + body


def sizes(payload):
    return len(payload), len(gzip.compress(payload, 6)), len(zlib.compress(payload, 9))


def main():
    n = int(sys.argv[1]) if len(sys.argv) > 1 else 20
    orders = sample_orders(n)
    cursor = orders[-1]["id"]
    json_bytes, proto_bytes = rest_json(orders, cursor), grpc_page(orders, cursor)

    print(f"Trang {n} đơn (mẫu giống thật). Kích thước thân phản hồi, đơn vị byte:\n")
    print(f"{'':20}{'thô':>9}{'gzip':>9}  {'so với JSON thô':>16}")
    for name, payload in (("REST + JSON", json_bytes), ("gRPC + Protobuf", proto_bytes)):
        raw, gz, _ = sizes(payload)
        print(f"{name:20}{raw:9d}{gz:9d}  {raw / len(json_bytes):15.0%}  (gzip còn {gz / len(json_bytes):.0%})")
    saved = sizes(json_bytes)[1] - sizes(proto_bytes)[1]
    print(f"\nSau gzip, Protobuf nhỏ hơn JSON {saved} byte ({saved / sizes(json_bytes)[1]:.0%}).")
    print("Chưa tính tiêu đề HTTP/2 (HPACK nén tiêu đề lặp lại cho cả hai) và độ trễ mạng.")


if __name__ == "__main__":
    main()
