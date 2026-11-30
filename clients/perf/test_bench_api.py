"""Kiểm công cụ đo trên một máy chủ giả (không cần backend). Chạy: python3 -m unittest clients/perf/test_bench_api.py"""
import gzip
import json
import os
import sys
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

sys.path.insert(0, os.path.dirname(__file__))
import bench_api  # noqa: E402

PAGE = json.dumps({"code": "COMMON-0000", "message": "ok",
                   "data": {"items": [{"id": str(i), "code": f"ORD-{i}"} for i in range(30)], "nextCursor": None}}).encode()


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"  # keep-alive như Gateway thật

    def log_message(self, *args):
        pass

    def _send(self, status, body, extra=None):
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        length = int(self.headers.get("Content-Length", 0))
        creds = json.loads(self.rfile.read(length))
        if creds.get("password") == "ok":
            self._send(200, json.dumps({"data": {"accessToken": "tok"}}).encode())
        else:
            self._send(401, b'{"code":"IDENTITY-4011"}')

    def do_GET(self):
        if self.headers.get("Authorization") != "Bearer tok":
            return self._send(401, b'{"code":"COMMON-4010"}')
        if "gzip" in self.headers.get("Accept-Encoding", ""):
            return self._send(200, gzip.compress(PAGE), {"Content-Encoding": "gzip", "ETag": '"v1"'})
        self._send(200, PAGE)


class BenchTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        threading.Thread(target=cls.server.serve_forever, daemon=True).start()
        cls.base = f"http://127.0.0.1:{cls.server.server_address[1]}"

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()

    def test_percentile_nearest_rank(self):
        values = list(range(1, 101))
        self.assertEqual(bench_api.percentile(values, 50), 50)
        self.assertEqual(bench_api.percentile(values, 95), 95)
        self.assertEqual(bench_api.percentile(values, 99), 99)
        self.assertEqual(bench_api.percentile([7], 95), 7)
        with self.assertRaises(ValueError):
            bench_api.percentile([], 50)

    def test_login_returns_token_and_exits_on_wrong_password(self):
        self.assertEqual(bench_api.login(self.base, "u", "ok"), "tok")
        with self.assertRaises(SystemExit):
            bench_api.login(self.base, "u", "bad")

    def test_sequential_measures_latency_and_sees_compression(self):
        times, (headers, wire, decoded) = bench_api.run_sequential(self.base, "tok", "/api/v1/orders?limit=20", 20, warmup=2)
        self.assertEqual(len(times), 20)
        self.assertTrue(all(t > 0 for t in times))
        self.assertEqual(headers["Content-Encoding"], "gzip")
        self.assertEqual(decoded, PAGE)
        self.assertLess(len(wire), len(decoded))  # nén thật sự nhỏ hơn

    def test_concurrent_counts_every_request_and_reports_errors(self):
        times, errors, wall = bench_api.run_concurrent(self.base, "tok", "/api/v1/orders", 40, 4)
        self.assertEqual(len(times), 40)
        self.assertEqual(errors, [])
        self.assertGreater(wall, 0)
        _, bad, _ = bench_api.run_concurrent(self.base, "wrong", "/api/v1/orders", 8, 2)
        self.assertEqual(len(bad), 8)  # 401 được ghi nhận là lỗi, không bị tính vào độ trễ


if __name__ == "__main__":
    unittest.main()
