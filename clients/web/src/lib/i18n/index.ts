import strings from './strings.json';

const table = strings as Record<string, string>;

/** Tra chuỗi theo khóa; thiếu khóa thì trả chính khóa (dễ thấy khi quên khai báo). Tham số dạng {tên}. */
export function t(key: string, params?: Record<string, string | number>): string {
	const text = table[key] ?? key;
	if (!params) return text;
	return text.replace(/\{(\w+)\}/g, (_, name: string) => String(params[name] ?? `{${name}}`));
}

export function hasString(key: string): boolean {
	return key in table && !key.startsWith('$');
}
