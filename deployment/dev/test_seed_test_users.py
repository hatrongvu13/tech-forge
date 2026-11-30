"""Kiểm công cụ tạo người dùng thử trên máy chủ giả (không cần backend).
Chạy: python3 -m unittest deployment/dev/test_seed_test_users.py"""
import json
import os
import sys
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(__file__))
import seed_test_users as seed  # noqa: E402


class FakeIdentity(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    state = {}

    def log_message(self, *args):
        pass

    def _send(self, status, body):
        raw = json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def _body(self):
        length = int(self.headers.get("Content-Length", 0))
        return json.loads(self.rfile.read(length)) if length else {}

    def do_POST(self):
        s = FakeIdentity.state
        body = self._body()
        s["calls"].append(("POST", self.path))
        if self.path == "/api/v1/auth/login":
            if body["password"] == "admin-pw":
                return self._send(200, {"data": {"accessToken": "tok"}})
            return self._send(401, {"code": "IDENTITY-4011"})
        if self.headers.get("Authorization") != "Bearer tok":
            return self._send(401, {"code": "COMMON-4010"})
        if self.path == "/api/v1/roles":
            if body["code"] in s["roles"]:
                return self._send(409, {"code": "IDENTITY-4092"})
            s["roles"][body["code"]] = {"id": f"role-{body['code']}", "code": body["code"], "permissions": body["permissions"]}
            return self._send(201, {"data": s["roles"][body["code"]]})
        if self.path == "/api/v1/users":
            if body["username"] in s["users"]:
                return self._send(409, {"code": "IDENTITY-4091"})
            assert len(body["password"]) >= 12
            s["users"][body["username"]] = {"id": f"user-{body['username']}", "roles": []}
            return self._send(201, {"data": {"id": f"user-{body['username']}"}})
        if self.path.startswith("/api/v1/users/") and self.path.endswith("/roles"):
            user_id = self.path.split("/")[4]
            for user in s["users"].values():
                if user["id"] == user_id:
                    user["roles"].append(body["roleId"])
                    return self._send(201, {"data": {"assignmentId": "a1"}})
        self._send(404, {})

    def do_GET(self):
        s = FakeIdentity.state
        if self.headers.get("Authorization") != "Bearer tok":
            return self._send(401, {"code": "COMMON-4010"})
        if self.path == "/api/v1/roles":
            return self._send(200, {"data": list(s["roles"].values())})
        self._send(404, {})


class SeedTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server = ThreadingHTTPServer(("127.0.0.1", 0), FakeIdentity)
        threading.Thread(target=cls.server.serve_forever, daemon=True).start()
        cls.base = f"http://127.0.0.1:{cls.server.server_address[1]}"

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()

    def setUp(self):
        FakeIdentity.state = {"roles": {}, "users": {}, "calls": []}

    def test_creates_roles_users_and_assigns_each_user_its_role(self):
        created = seed.seed(seed.Api(self.base), "admin", "admin-pw", "a-strong-password")

        s = FakeIdentity.state
        self.assertEqual(created, ["reader", "limited"])
        self.assertEqual(s["roles"]["ORDER_READER"]["permissions"], ["order:read"])
        self.assertEqual(s["roles"]["NO_ACCESS"]["permissions"], [])
        self.assertEqual(s["users"]["reader"]["roles"], ["role-ORDER_READER"])
        self.assertEqual(s["users"]["limited"]["roles"], ["role-NO_ACCESS"])

    def test_running_twice_is_safe_and_does_not_reassign_roles(self):
        seed.seed(seed.Api(self.base), "admin", "admin-pw", "a-strong-password")
        created = seed.seed(seed.Api(self.base), "admin", "admin-pw", "a-strong-password")

        s = FakeIdentity.state
        self.assertEqual(created, [])
        self.assertEqual(s["users"]["reader"]["roles"], ["role-ORDER_READER"])  # vẫn một lần gán
        self.assertEqual(len(s["roles"]), 2)

    def test_wrong_admin_password_stops_before_changing_anything(self):
        with self.assertRaises(SystemExit):
            seed.seed(seed.Api(self.base), "admin", "wrong", "a-strong-password")
        self.assertEqual(FakeIdentity.state["roles"], {})
        self.assertEqual(FakeIdentity.state["users"], {})


if __name__ == "__main__":
    unittest.main()
