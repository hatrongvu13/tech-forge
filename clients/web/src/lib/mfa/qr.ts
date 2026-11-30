/**
 * Mã QR thành một đường vẽ SVG (mỗi ô đen là một hình vuông 1x1, có viền trắng 4 ô theo chuẩn QR). Tự vẽ thay vì
 * chèn HTML của thư viện: không có chuỗi HTML nào đi vào trang.
 */
export async function qrPath(value: string): Promise<{ size: number; path: string }> {
	const { default: qrcode } = await import('qrcode-generator');
	const qr = qrcode(0, 'M'); // 0 = tự chọn kích thước; M = sửa lỗi ~15%, đủ cho màn hình
	qr.addData(value, 'Byte');
	qr.make();
	return toPath(qr.getModuleCount(), (r, c) => qr.isDark(r, c));
}

export const QUIET_ZONE = 4;

export function toPath(count: number, isDark: (row: number, col: number) => boolean): { size: number; path: string } {
	const parts: string[] = [];
	for (let r = 0; r < count; r++) {
		for (let c = 0; c < count; c++) {
			if (isDark(r, c)) parts.push(`M${c + QUIET_ZONE} ${r + QUIET_ZONE}h1v1h-1z`);
		}
	}
	return { size: count + QUIET_ZONE * 2, path: parts.join('') };
}

/** Mã 6 số: bỏ mọi thứ không phải chữ số (người dùng hay dán kèm dấu cách). */
export function cleanCode(input: string): string {
	return input.replace(/\D/g, '').slice(0, 6);
}
