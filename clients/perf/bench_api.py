#!/usr/bin/env python3
"""Đo độ trễ và kích thước của API danh sách đơn qua Gateway thật. Chỉ dùng thư viện chuẩn.

    BENCH_PASSWORD='<mật khẩu admin>' python3 clients/perf/bench_api.py \
        --base http://localhost:8000 --user admin --requests 300 --concurrency 4

Cần Gateway, identity, order đang chạy (xem README các mốc F1). Mật khẩu chỉ nhận qua biến môi trường BENCH_PASSWORD,
không nhận qua tham số dòng lệnh (tránh lộ trong lịch sử shell và danh sách tiến trình).

Đo:
  - độ trễ từ lúc gửi tới lúc nhận đủ thân phản hồi (p50, p95, p99, lớn nhất), tuần tự và đồng thời;
  - kích thước thân phản hồi trên đường truyền và sau khi giải nén; có nén hay không (Content-Encoding);
  - có ETag và Cache-Control hay không (khả năng lưu đệm phía client).
Ngân sách (docs/thiet-ke-giao-dien.md mục 6): p95 dưới 200 ms trong mạng nội bộ. Thoát mã 1 nếu vượt.

Lưu ý khi đọc kết quả: chạy cùng máy với backend thì độ trễ mạng gần 0, nên số này là chi phí xử lý của server,
không phải trải nghiệm trên mạng di động.
"""
import argparse
import gzip
import http.client
import json
import math
import os
import statistics
import sys
import threading
import time
from urllib.parse import urlparse

BUDGET_P95_MS = 200.0


def percentile(values, p):
    """Phân vị theo thứ hạng gần nhất (nearest-rank). p trong (0, 100]."""
    if not values:
        raise ValueError("không có số liệu")
    ordered = sorted(values)
    rank = max(1, math.ceil(p / 100 * len(ordered)))
    return ordered[rank - 1]


class Client:
    """Một kết nối HTTP giữ sống (keep-alive) như app thật."""

    def __init__(self, base):
        parsed = urlparse(base)
        self.host, self.port, self.scheme = parsed.hostname, parsed.port, parsed.scheme
        self.conn = None

    def _connect(self):
        cls = http.client.HTTPSConnection if self.scheme == "https" else http.client.HTTPConnection
        self.conn = cls(self.host, self.port, timeout=15)

    def request(self, method, path, headers=None, body=None):
        """Trả (status, headers, thân_trên_đường, thân_đã_giải_nén, giây)."""
        if self.conn is None:
            self._connect()
        start = time.perf_counter()
        try:
            self.conn.request(method, path, body=body, headers=headers or {})
            response = self.conn.getresponse()
            wire = response.read()
        except (http.client.HTTPException, OSError):
            self.conn.close()
            self.conn = None
            raise
        elapsed = time.perf_counter() - start
        decoded = gzip.decompress(wire) if response.getheader("Content-Encoding") == "gzip" else wire
        return response.status, dict(response.getheaders()), wire, decoded, elapsed


def login(base, user, password):
    client = Client(base)
    body = json.dumps({"username": user, "password": password})
    status, _, _, decoded, _ = client.request(
        "POST", "/api/v1/auth/login",
        {"Content-Type": "application/json", "X-Client-Type": "android"}, body)
    if status != 200:
        sys.exit(f"đăng nhập thất bại: HTTP {status} {decoded[:200]!r}")
    return json.loads(decoded)["data"]["accessToken"]


def list_path(limit):
    return f"/api/v1/orders?limit={limit}"


def run_sequential(base, token, path, count, warmup=10):
    client = Client(base)
    headers = {"Authorization": f"Bearer {token}", "Accept": "application/json", "Accept-Encoding": "gzip"}
    for _ in range(warmup):
        client.request("GET", path, headers)
    times, last = [], None
    for _ in range(count):
        status, response_headers, wire, decoded, elapsed = client.request("GET", path, headers)
        if status != 200:
            sys.exit(f"GET {path} trả HTTP {status}")
        times.append(elapsed * 1000)
        last = (response_headers, wire, decoded)
    if client.conn is not None:
        client.conn.close()
    return times, last


def run_concurrent(base, token, path, count, workers):
    headers = {"Authorization": f"Bearer {token}", "Accept": "application/json", "Accept-Encoding": "gzip"}
    per_worker = max(1, count // workers)
    times, errors, lock = [], [], threading.Lock()

    def work():
        client = Client(base)
        for _ in range(per_worker):
            try:
                status, _, _, _, elapsed = client.request("GET", path, headers)
                with lock:
                    (times if status == 200 else errors).append(elapsed * 1000 if status == 200 else status)
            except (http.client.HTTPException, OSError) as e:
                with lock:
                    errors.append(type(e).__name__)

    started = time.perf_counter()
    threads = [threading.Thread(target=work) for _ in range(workers)]
    for t in threads:
        t.start()
    for t in threads:
        t.join()
    return times, errors, time.perf_counter() - started


def summarize(times):
    return {
        "n": len(times),
        "p50": percentile(times, 50),
        "p95": percentile(times, 95),
        "p99": percentile(times, 99),
        "max": max(times),
        "mean": statistics.fmean(times),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--base", default="http://localhost:8000", help="địa chỉ Gateway")
    parser.add_argument("--user", default="admin")
    parser.add_argument("--requests", type=int, default=300)
    parser.add_argument("--concurrency", type=int, default=4)
    parser.add_argument("--limit", type=int, default=20, help="số đơn mỗi trang")
    args = parser.parse_args()

    password = os.environ.get("BENCH_PASSWORD")
    if not password:
        sys.exit("đặt mật khẩu bằng biến môi trường BENCH_PASSWORD")

    token = login(args.base, args.user, password)
    path = list_path(args.limit)

    seq, (headers, wire, decoded) = run_sequential(args.base, token, path, args.requests)
    conc, errors, wall = run_concurrent(args.base, token, path, args.requests, args.concurrency)

    lower = {k.lower(): v for k, v in headers.items()}
    items = len(json.loads(decoded)["data"]["items"])
    print(f"GET {path}  ({items} đơn)\n")
    print(f"{'':22}{'p50':>8}{'p95':>8}{'p99':>8}{'max':>8}   (ms)")
    for name, times in (("tuần tự", seq), (f"đồng thời x{args.concurrency}", conc)):
        s = summarize(times)
        print(f"{name:22}{s['p50']:8.1f}{s['p95']:8.1f}{s['p99']:8.1f}{s['max']:8.1f}   n={s['n']}")
    print(f"\nThông lượng đồng thời: {len(conc) / wall:.0f} yêu cầu/giây, lỗi: {len(errors)}")
    print(f"Thân phản hồi: {len(decoded)} byte sau giải nén, {len(wire)} byte trên đường truyền")
    print(f"Content-Encoding: {lower.get('content-encoding', 'KHÔNG NÉN')}   "
          f"ETag: {'có' if 'etag' in lower else 'KHÔNG'}   Cache-Control: {lower.get('cache-control', 'KHÔNG')}")

    p95 = summarize(seq)["p95"]
    over = p95 > BUDGET_P95_MS or errors
    print(f"\n{'VƯỢT NGÂN SÁCH' if over else 'Trong ngân sách'}: p95 tuần tự {p95:.1f} ms (ngân sách {BUDGET_P95_MS:.0f} ms)")
    sys.exit(1 if over else 0)


if __name__ == "__main__":
    main()
