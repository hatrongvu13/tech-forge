#!/usr/bin/env python3
"""Gộp OpenAPI của các service thành một hợp đồng công khai duy nhất cho client (Web, Android).

Đầu vào: các file do test OpenApiExportTest xuất ra từ chính controller:
    services/identity-service/target/openapi/identity.json
    services/order-service/target/openapi/order.json
Đầu ra: clients/contract/openapi.json (địa chỉ server là Gateway).

Chạy từ thư mục gốc repo:
    mvn -o test -Dtest=OpenApiExportTest -Dsurefire.failIfNoSpecifiedTests=false \
        -pl services/identity-service,services/order-service -am
    python3 clients/contract/tools/merge_openapi.py

Dừng với lỗi nếu: trùng đường dẫn/phương thức, trùng operationId, hai schema cùng tên mà khác nội dung,
hoặc có $ref trỏ vào chỗ không tồn tại. Chỉ dùng thư viện chuẩn của Python.
"""
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
SOURCES = [
    ROOT / "services/identity-service/target/openapi/identity.json",
    ROOT / "services/order-service/target/openapi/order.json",
]
OUTPUT = ROOT / "clients/contract/openapi.json"
GATEWAY_URL = "http://localhost:8000"


def fail(message):
    sys.exit("merge_openapi: " + message)


def load(path):
    if not path.exists():
        fail(f"thiếu {path}. Chạy test OpenApiExportTest trước (xem đầu file này).")
    return json.loads(path.read_text(encoding="utf-8"))


def refs(node):
    if isinstance(node, dict):
        for key, value in node.items():
            if key == "$ref" and isinstance(value, str):
                yield value
            else:
                yield from refs(value)
    elif isinstance(node, list):
        for item in node:
            yield from refs(item)


def main():
    merged = {
        "openapi": None,
        "info": {
            "title": "tech-forge API",
            "version": "1.0.0",
            "description": "REST công khai qua Gateway. Mọi phản hồi có dạng BaseResponse "
                           "{traceId, code, message, data}. Lỗi dùng ErrorResponse.",
        },
        "servers": [{"url": GATEWAY_URL, "description": "Gateway (chạy local)"}],
        "tags": [],
        "paths": {},
        "components": {"schemas": {}, "securitySchemes": {}},
    }
    operation_ids = {}
    tag_names = set()

    for source in SOURCES:
        spec = load(source)
        merged["openapi"] = merged["openapi"] or spec["openapi"]
        if spec["openapi"] != merged["openapi"]:
            fail(f"{source.name}: phiên bản OpenAPI khác ({spec['openapi']} so với {merged['openapi']})")

        for path, item in spec.get("paths", {}).items():
            target = merged["paths"].setdefault(path, {})
            for method, operation in item.items():
                if method in target:
                    fail(f"trùng {method.upper()} {path} ({source.name})")
                op_id = operation.get("operationId")
                if op_id in operation_ids:
                    fail(f"trùng operationId '{op_id}' ({source.name} và {operation_ids[op_id]})")
                operation_ids[op_id] = source.name
                target[method] = operation

        for name, schema in spec.get("components", {}).get("schemas", {}).items():
            existing = merged["components"]["schemas"].get(name)
            if existing is not None and existing != schema:
                fail(f"schema '{name}' có hai định nghĩa khác nhau ({source.name})")
            merged["components"]["schemas"][name] = schema

        for name, scheme in spec.get("components", {}).get("securitySchemes", {}).items():
            existing = merged["components"]["securitySchemes"].get(name)
            if existing is not None and existing != scheme:
                fail(f"securityScheme '{name}' có hai định nghĩa khác nhau ({source.name})")
            merged["components"]["securitySchemes"][name] = scheme

        for tag in spec.get("tags", []):
            if tag["name"] not in tag_names:
                tag_names.add(tag["name"])
                merged["tags"].append(tag)

    # mặc định mọi thao tác cần bearerAuth, trừ thao tác đã khai báo security rỗng (công khai)
    merged["security"] = [{"bearerAuth": []}]

    for ref in refs(merged):
        if not ref.startswith("#/components/schemas/"):
            fail(f"$ref lạ: {ref}")
        if ref.rsplit("/", 1)[1] not in merged["components"]["schemas"]:
            fail(f"$ref trỏ vào schema không có: {ref}")

    merged["tags"].sort(key=lambda t: t["name"])
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    OUTPUT.write_text(json.dumps(merged, indent=2, ensure_ascii=False, sort_keys=True) + "\n", encoding="utf-8")
    count = sum(len(item) for item in merged["paths"].values())
    print(f"đã ghi {OUTPUT.relative_to(ROOT)}: {len(merged['paths'])} đường dẫn, {count} thao tác, "
          f"{len(merged['components']['schemas'])} schema")


if __name__ == "__main__":
    main()
