/**
 * Quyền đã cấp có bao trùm quyền cần không? Cùng quy tắc với server (PermissionCodes.covers):
 * "*" bao mọi quyền; "miền:*" bao mọi quyền trong miền; ngoài ra phải trùng chính xác.
 * Chỉ dùng để ẩn/hiện chức năng. Server luôn kiểm quyền thật.
 */
export function covers(granted: string, required: string): boolean {
	if (granted === '*' || granted === required) return true;
	return granted.endsWith(':*') && required.startsWith(granted.slice(0, -1));
}

export function can(granted: readonly string[], required: string): boolean {
	return granted.some((g) => covers(g, required));
}
