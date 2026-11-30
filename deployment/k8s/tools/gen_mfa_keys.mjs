// Sinh khóa MFA cho identity-service: khóa mã hóa secret TOTP (AES-256) và khóa HMAC của mã khôi phục.
//
//   node deployment/k8s/tools/gen_mfa_keys.mjs <tệp-ra>             # tạo tệp mới
//   node deployment/k8s/tools/gen_mfa_keys.mjs <tệp-ra> --rotate    # thêm khóa mã hóa mới lên ĐẦU, giữ khóa cũ
//
// Khóa mã hóa ĐẦU TIÊN mã hóa secret mới; mọi khóa đều giải mã được secret cũ. Đừng gỡ khóa cũ khi còn người dùng
// đăng ký MFA bằng nó (gỡ là họ phải được admin reset MFA). Khóa HMAC của mã khôi phục KHÔNG xoay (--rotate giữ nguyên).
//
// Khóa không bao giờ in ra màn hình. Tệp tạo với quyền 600 và không ghi đè tệp có sẵn. Sau đó tạo Secret từ tệp:
//   kubectl -n tech-forge create secret generic identity-mfa-keys --from-file=mfa-keys.json=<tệp-ra>
// Mất tệp này = mọi người dùng mất MFA (secret TOTP không giải mã được). Sao lưu cẩn thận.
import { randomBytes } from 'node:crypto';
import { existsSync, readFileSync, renameSync, writeFileSync } from 'node:fs';

const [, , target, flag] = process.argv;
if (!target || (flag && flag !== '--rotate')) {
	console.error('Dùng: node gen_mfa_keys.mjs <tệp-ra> [--rotate]');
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

const key32 = () => randomBytes(32).toString('base64');
// kid theo ngày tạo + 4 byte ngẫu nhiên: dễ đọc khi xoay khóa, không trùng
const kid = `${new Date().toISOString().slice(0, 10)}-${randomBytes(4).toString('hex')}`;

let file = { encryptionKeys: [{ kid, key: key32() }], recoveryKey: key32() };
if (rotate) {
	const existing = JSON.parse(readFileSync(target, 'utf-8'));
	if (!Array.isArray(existing.encryptionKeys) || existing.encryptionKeys.length === 0 || !existing.recoveryKey) {
		console.error(`${target} không phải tệp khóa MFA hợp lệ.`);
		process.exit(1);
	}
	file = { encryptionKeys: [{ kid, key: key32() }, ...existing.encryptionKeys], recoveryKey: existing.recoveryKey };
}

const temp = `${target}.tmp`;
writeFileSync(temp, JSON.stringify(file, null, 2) + '\n', { mode: 0o600, flag: 'w' });
renameSync(temp, target); // ghi nguyên tử: không để lại tệp dở dang
console.log(`Đã ghi ${target} (quyền 600). Khóa mã hóa mới: kid=${kid}. Tổng số khóa mã hóa: ${file.encryptionKeys.length}.`);
