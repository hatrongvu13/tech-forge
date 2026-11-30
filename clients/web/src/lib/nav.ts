/**
 * Đường dẫn quay lại sau đăng nhập (tham số `next`). Chỉ nhận đường dẫn nội bộ, tránh bị lợi dụng để chuyển người dùng
 * sang trang lạ (open redirect): phải bắt đầu bằng một dấu "/" và không phải "//" hay "/\".
 */
export function safeNext(next: string | null): string {
	if (!next || !next.startsWith('/') || next.startsWith('//') || next.startsWith('/\\')) return '/';
	if (next === '/login' || next.startsWith('/login?')) return '/';
	return next;
}
