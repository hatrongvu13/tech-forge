// Sinh khóa ký JWT (EC P-256, ES256) cho identity-service, dạng JWKS có phần riêng.
//
//   node deployment/k8s/tools/gen_jwks.mjs <tệp-ra>             # tạo tệp mới
//   node deployment/k8s/tools/gen_jwks.mjs <tệp-ra> --rotate    # thêm khóa mới lên ĐẦU tệp có sẵn, giữ khóa cũ
//
// Khóa ĐẦU TIÊN dùng để ký; mọi khóa đều được công bố ở /.well-known/jwks.json (chỉ phần công khai).
// Luân chuyển khóa: chạy --rotate, cập nhật Secret, khởi động lại identity; giữ khóa cũ ít nhất bằng tuổi thọ tối đa của
// access token (5 phút) rồi mới gỡ.
//
// Khóa riêng KHÔNG bao giờ in ra màn hình. Tệp tạo với quyền 600 và không ghi đè tệp có sẵn.
// Sau đó tạo Secret từ tệp:
//   kubectl -n tech-forge create secret generic identity-jwt-keys --from-file=jwks.json=<tệp-ra>
import { createHash, generateKeyPairSync } from 'node:crypto';
import { existsSync, readFileSync, renameSync, writeFileSync } from 'node:fs';

const [, , target, flag] = process.argv;
if (!target || (flag && flag !== '--rotate')) {
	console.error('Dùng: node gen_jwks.mjs <tệp-ra> [--rotate]');
	process.exit(2);
}
const rotate = flag === '--rotate';
if (existsSync(target) && !rotate) {
	console.error(`${target} đã có. Dùng --rotate để thêm khóa mới, hoặc chọn tệp khác. Không ghi đè khóa đang dùng.`);
	process.exit(1);
}
if (!existsSync(target) && rotate) {
	console.error(`${target} chưa có, không thể --rotate.`);
	process.exit(1);
}

const { privateKey } = generateKeyPairSync('ec', { namedCurve: 'P-256' });
const jwk = privateKey.export({ format: 'jwk' }); // {kty, crv, x, y, d}

// kid = SHA-256 của dạng chuẩn của phần công khai (RFC 7638), mã hóa base64url
const canonical = JSON.stringify({ crv: jwk.crv, kty: jwk.kty, x: jwk.x, y: jwk.y });
const kid = createHash('sha256').update(canonical).digest('base64url');
const key = { ...jwk, kid, use: 'sig', alg: 'ES256' };

let keys = [key];
if (rotate) {
	const existing = JSON.parse(readFileSync(target, 'utf-8'));
	if (!Array.isArray(existing.keys) || existing.keys.length === 0) {
		console.error(`${target} không phải JWKS hợp lệ.`);
		process.exit(1);
	}
	keys = [key, ...existing.keys];
}

const temp = `${target}.tmp`;
writeFileSync(temp, JSON.stringify({ keys }, null, 2) + '\n', { mode: 0o600, flag: 'w' });
renameSync(temp, target); // ghi nguyên tử: không để lại tệp dở dang
console.log(`Đã ghi ${target} (quyền 600). Khóa ký mới: kid=${kid}. Tổng số khóa: ${keys.length}.`);
