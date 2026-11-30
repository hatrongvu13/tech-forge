#!/usr/bin/env python3
"""Tạo hai người dùng thử cho ca bị từ chối (403) trên web và Android. Chỉ thư viện chuẩn. CHỈ DÙNG KHI PHÁT TRIỂN.

    SEED_ADMIN_PASSWORD='<mật khẩu admin>' python3 deployment/dev/seed_test_users.py

Cần Gateway, identity, order đang chạy. Biến môi trường:
  SEED_ADMIN_PASSWORD  bắt buộc, mật khẩu của người dùng quản trị (tên mặc định: admin, đổi bằng SEED_ADMIN_USER)
  SEED_BASE            địa chỉ Gateway, mặc định http://localhost:8000
  SEED_USER_PASSWORD   mật khẩu cho hai người dùng thử; bỏ trống thì sinh ngẫu nhiên và in ra MỘT lần

Tạo:
  role ORDER_READER (quyền order:read) và role NO_ACCESS (không quyền nào)
  người dùng 'reader'  mang ORDER_READER -> thấy danh sách đơn, không thấy ô tạo đơn
  người dùng 'limited' mang NO_ACCESS    -> đăng nhập được nhưng danh sách đơn trả 403

Chạy lại được: role đã có thì dùng lại; người dùng đã có thì bỏ qua (không gán lại role, vì chưa có API tra người dùng).
Muốn làm lại từ đầu thì dùng tên khác hoặc xóa dữ liệu dev.
"""
import http.client
import json
import os
import secrets
import sys
from urllib.parse import urlparse

ROLES = [
    ("ORDER_READER", "Xem đơn hàng", "Chỉ xem đơn (dùng để thử)", ["order:read"]),
    ("NO_ACCESS", "Không quyền", "Đăng nhập được nhưng không có quyền nào (dùng để thử 403)", []),
]
USERS = [("reader", "ORDER_READER", "Người xem đơn"), ("limited", "NO_ACCESS", "Người không có quyền")]


class Api:
    def __init__(self, base):
        parsed = urlparse(base)
        self.conn = http.client.HTTPConnection(parsed.hostname, parsed.port, timeout=15)
        self.token = None

    def call(self, method, path, body=None):
        headers = {"Accept": "application/json", "X-Client-Type": "android"}
        if self.token:
            headers["Authorization"] = f"Bearer {self.token}"
        data = None
        if body is not None:
            data = json.dumps(body)
            headers["Content-Type"] = "application/json"
        self.conn.request(method, path, body=data, headers=headers)
        response = self.conn.getresponse()
        raw = response.read()
        try:
            parsed = json.loads(raw) if raw else {}
        except ValueError:
            parsed = {}
        return response.status, parsed


def fail(message):
    sys.exit("seed_test_users: " + message)


def seed(api, admin_user, admin_password, user_password):
    status, body = api.call("POST", "/api/v1/auth/login", {"username": admin_user, "password": admin_password})
    if status != 200:
        fail(f"đăng nhập admin thất bại: HTTP {status} {body.get('code')}")
    api.token = body["data"]["accessToken"]

    status, body = api.call("GET", "/api/v1/roles")
    if status == 403:
        fail("tài khoản này thiếu quyền role:read; cần dùng quản trị (giữ quyền '*')")
    if status != 200:
        fail(f"không lấy được danh sách role: HTTP {status}")
    role_ids = {r["code"]: r["id"] for r in body["data"]}

    for code, name, description, permissions in ROLES:
        if code in role_ids:
            print(f"role {code}: đã có, dùng lại")
            continue
        status, body = api.call("POST", "/api/v1/roles",
                                {"code": code, "name": name, "description": description, "permissions": permissions})
        if status != 201:
            fail(f"tạo role {code} thất bại: HTTP {status} {body.get('code')}")
        role_ids[code] = body["data"]["id"]
        print(f"role {code}: đã tạo ({', '.join(permissions) or 'không quyền'})")

    created = []
    for username, role_code, full_name in USERS:
        status, body = api.call("POST", "/api/v1/users",
                                {"username": username, "password": user_password, "fullName": full_name})
        if status == 409:
            print(f"người dùng {username}: đã có, bỏ qua")
            continue
        if status != 201:
            fail(f"tạo người dùng {username} thất bại: HTTP {status} {body.get('code')}")
        user_id = body["data"]["id"]
        status, body = api.call("POST", f"/api/v1/users/{user_id}/roles", {"roleId": role_ids[role_code]})
        if status != 201:
            fail(f"gán role {role_code} cho {username} thất bại: HTTP {status} {body.get('code')}")
        created.append(username)
        print(f"người dùng {username}: đã tạo và gán {role_code}")
    return created


def main():
    admin_password = os.environ.get("SEED_ADMIN_PASSWORD")
    if not admin_password:
        fail("đặt mật khẩu admin bằng biến môi trường SEED_ADMIN_PASSWORD")
    base = os.environ.get("SEED_BASE", "http://localhost:8000")
    generated = "SEED_USER_PASSWORD" not in os.environ
    user_password = os.environ.get("SEED_USER_PASSWORD") or secrets.token_urlsafe(16)

    created = seed(Api(base), os.environ.get("SEED_ADMIN_USER", "admin"), admin_password, user_password)

    if created:
        print("\nĐăng nhập thử trên web và Android:")
        for username, role, _ in USERS:
            if username in created:
                print(f"  {username:8} / {user_password}   ({role})")
        if generated:
            print("  Mật khẩu sinh ngẫu nhiên, chỉ in lần này.")
        print("\nKỳ vọng:")
        print("  reader   thấy danh sách đơn; KHÔNG thấy ô 'Tạo đơn mới' (thiếu order:create)")
        print("  limited  vào được app nhưng danh sách đơn báo 'Bạn không có quyền thực hiện thao tác này.'")
        print("           kèm 'Mã tham chiếu'; không có nút Thử lại")


if __name__ == "__main__":
    main()
