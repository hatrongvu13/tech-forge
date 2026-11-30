// Đo hiệu năng bản web đã build bằng Lighthouse thật (Chrome thật, giả lập mạng di động chậm + CPU chậm 4 lần).
//
//   cd clients/web && npm run build
//   node clients/perf/web_lighthouse.mjs [đường-dẫn-trang, mặc định /]
//
// Script tự dựng một máy chủ trong tiến trình: phục vụ thư mục build/ (nén brotli/gzip như môi trường thật)
// và một Gateway GIẢ trả dữ liệu mẫu, để đo được cả trang danh sách đã đăng nhập mà không cần backend.
// Vì vậy số đo là chi phí phía client (tải, chạy JS, vẽ). Độ trễ của máy chủ thật đo riêng bằng bench_api.py.
//
// Ngân sách (xem docs/thiet-ke-giao-dien.md mục 6): LCP < 2,5 giây; JS ban đầu < 100 KB nén.
// Thoát với mã 1 nếu vượt ngân sách.
import { spawn } from 'node:child_process';
import { createServer } from 'node:http';
import { existsSync, readFileSync, statSync, mkdtempSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { extname, join, normalize } from 'node:path';
import { fileURLToPath } from 'node:url';
import { brotliCompressSync, gzipSync } from 'node:zlib';

const LIGHTHOUSE = 'lighthouse@13.6.0'; // ghim phiên bản để số đo so sánh được giữa các lần
const BUDGET = { lcpMs: 2500, jsBytes: 100 * 1024 };

const build = fileURLToPath(new URL('../web/build/', import.meta.url));
if (!existsSync(join(build, 'index.html'))) {
	console.error('Chưa có clients/web/build. Chạy: cd clients/web && npm run build');
	process.exit(2);
}
const pagePath = process.argv[2] ?? '/';

// ---------------------------------------------------------------- dữ liệu mẫu
const ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
function order(i) {
	const code = Array.from({ length: 10 }, (_, k) => ALPHABET[(i * 7 + k * 13) % ALPHABET.length]).join('');
	return {
		id: `0192f3a4-${(7000 + i).toString(16).padStart(4, '0')}-7c1e-9a3b-${(1e11 + i).toString(16).padStart(12, '0')}`,
		code: `ORD-${code}`,
		status: ['NEW', 'PAID', 'CANCELLED'][i % 3],
		totalAmount: 50000 + i * 12500.5,
		currency: i % 5 === 0 ? 'USD' : 'VND',
		createdAt: new Date(Date.UTC(2026, 10, 30, 12, 0, 0) - i * 3_600_000).toISOString()
	};
}
const page = (from, n, next) => ({ items: Array.from({ length: n }, (_, i) => order(from + i)), nextCursor: next });
const envelope = (data) => ({ traceId: 'perf', code: 'COMMON-0000', message: 'Success', data });

function fakeApi(req, res) {
	const url = new URL(req.url, 'http://x');
	const json = (status, body) => {
		const raw = Buffer.from(JSON.stringify(body));
		send(req, res, status, 'application/json', raw);
	};
	if (req.method === 'POST' && url.pathname === '/api/v1/auth/refresh') {
		return json(200, envelope({ accessToken: 'perf-token', tokenType: 'Bearer', expiresIn: 300 }));
	}
	if (url.pathname === '/api/v1/me') {
		return json(200, envelope({ id: 'u1', username: 'perf', fullName: 'Perf', permissions: ['order:read', 'order:create'] }));
	}
	if (url.pathname === '/api/v1/orders') {
		const limit = Number(url.searchParams.get('limit') ?? 20);
		return json(200, envelope(url.searchParams.get('cursor') ? page(limit, 5, null) : page(0, limit, 'next')));
	}
	return json(404, { code: 'COMMON-4040', message: 'not found' });
}

// ------------------------------------------------------------- máy chủ tĩnh
const TYPES = {
	'.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.css': 'text/css', '.json': 'application/json',
	'.svg': 'image/svg+xml', '.txt': 'text/plain'
};
function send(req, res, status, type, body, extra = {}) {
	const accept = String(req.headers['accept-encoding'] ?? '');
	const compressible = /text|json|javascript|svg/.test(type) && body.length > 1024;
	const headers = { 'Content-Type': type, ...extra };
	if (compressible && /\bbr\b/.test(accept)) {
		body = brotliCompressSync(body);
		headers['Content-Encoding'] = 'br';
	} else if (compressible && /\bgzip\b/.test(accept)) {
		body = gzipSync(body);
		headers['Content-Encoding'] = 'gzip';
	}
	headers['Content-Length'] = body.length;
	res.writeHead(status, headers);
	res.end(body);
}

const server = createServer((req, res) => {
	const url = new URL(req.url, 'http://x');
	if (url.pathname.startsWith('/api/')) return fakeApi(req, res);
	let file = normalize(join(build, url.pathname));
	if (!file.startsWith(build) || !existsSync(file) || statSync(file).isDirectory()) file = join(build, 'index.html'); // SPA
	const cache = file.includes('/immutable/') ? 'public, max-age=31536000, immutable' : 'no-cache';
	send(req, res, 200, TYPES[extname(file)] ?? 'application/octet-stream', readFileSync(file), { 'Cache-Control': cache });
});

await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
const origin = `http://127.0.0.1:${server.address().port}`;
const out = join(mkdtempSync(join(process.env.KIROCREW_SCRATCH ?? tmpdir(), 'lh-')), 'report.json');

// ---------------------------------------------------------------- Lighthouse
const args = [
	'--yes', LIGHTHOUSE, origin + pagePath, '--quiet', '--output=json', `--output-path=${out}`,
	'--only-categories=performance,accessibility,best-practices',
	'--chrome-flags=--headless=new --no-sandbox'
];
console.log(`Đo ${origin}${pagePath} bằng ${LIGHTHOUSE} (mạng di động chậm, CPU chậm 4 lần)…`);
const code = await new Promise((resolve) => spawn('npx', args, { stdio: ['ignore', 'inherit', 'inherit'] }).on('close', resolve));
server.close();
if (code !== 0) {
	console.error('Lighthouse lỗi, mã', code);
	process.exit(2);
}

const report = JSON.parse(readFileSync(out, 'utf-8'));
const audit = (id) => report.audits[id]?.numericValue;
const byType = Object.fromEntries(
	(report.audits['resource-summary']?.details?.items ?? []).map((i) => [i.resourceType, i.transferSize])
);
const rows = [
	['Điểm hiệu năng', Math.round(report.categories.performance.score * 100), '/100'],
	['Điểm truy cập (a11y)', Math.round(report.categories.accessibility.score * 100), '/100'],
	['Điểm thực hành tốt', Math.round(report.categories['best-practices'].score * 100), '/100'],
	['FCP', Math.round(audit('first-contentful-paint')), 'ms'],
	['LCP', Math.round(audit('largest-contentful-paint')), 'ms'],
	['TBT (thời gian chặn luồng chính)', Math.round(audit('total-blocking-time')), 'ms'],
	['CLS (xô lệch bố cục)', Number(audit('cumulative-layout-shift').toFixed(3)), ''],
	['Speed Index', Math.round(audit('speed-index')), 'ms'],
	['JS truyền tải', Math.round((byType.script ?? 0) / 1024 * 10) / 10, 'KB (đã nén)'],
	['Tổng truyền tải', Math.round((audit('total-byte-weight') ?? 0) / 1024 * 10) / 10, 'KB']
];
console.log('\n' + rows.map(([k, v, u]) => `${k.padEnd(36)} ${String(v).padStart(8)} ${u}`).join('\n'));

const failures = [];
if (audit('largest-contentful-paint') > BUDGET.lcpMs) failures.push(`LCP vượt ${BUDGET.lcpMs} ms`);
if ((byType.script ?? 0) > BUDGET.jsBytes) failures.push(`JS vượt ${BUDGET.jsBytes / 1024} KB`);
console.log(failures.length ? `\nVƯỢT NGÂN SÁCH: ${failures.join('; ')}` : '\nTrong ngân sách (LCP, JS).');
console.log('Báo cáo đầy đủ:', out);
process.exit(failures.length ? 1 : 0);
