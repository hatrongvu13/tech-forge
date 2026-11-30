import { ApiError } from './errors';

export interface HttpConfig {
	/** Rỗng = cùng origin (dev dùng proxy của Vite, production đi qua cùng tên miền với Gateway). */
	baseUrl: string;
	fetch: typeof fetch;
	timeoutMs: number;
	clientType: 'web';
}

export interface SendOptions {
	body?: unknown;
	query?: Record<string, string | number | undefined>;
	/** Access token; bỏ trống với các đường dẫn công khai. */
	token?: string;
	signal?: AbortSignal;
}

/** Mã truy vết ngắn, chỉ ký tự an toàn (khớp quy tắc của Gateway: [A-Za-z0-9._-]{1,64}). */
export function newTraceId(): string {
	return crypto.randomUUID().replaceAll('-', '');
}

/**
 * Một lời gọi HTTP. Trả `data` của BaseResponse khi 2xx; mọi lỗi thành {@link ApiError}.
 * Không biết gì về đăng nhập hay làm mới token: việc đó nằm ở Session.
 */
export async function send<T>(config: HttpConfig, method: string, path: string, options: SendOptions = {}): Promise<T> {
	const url = new URL(config.baseUrl + path, config.baseUrl ? undefined : 'http://same-origin');
	for (const [key, value] of Object.entries(options.query ?? {})) {
		if (value !== undefined && value !== '') url.searchParams.set(key, String(value));
	}
	const target = config.baseUrl ? url.toString() : url.pathname + url.search;

	const headers: Record<string, string> = {
		Accept: 'application/json',
		'X-Client-Type': config.clientType,
		'X-Trace-Id': newTraceId()
	};
	if (options.token) headers.Authorization = `Bearer ${options.token}`;
	if (options.body !== undefined) headers['Content-Type'] = 'application/json';

	const timeout = AbortSignal.timeout(config.timeoutMs);
	const signal = options.signal ? AbortSignal.any([options.signal, timeout]) : timeout;

	let response: Response;
	try {
		response = await config.fetch(target, {
			method,
			headers,
			body: options.body === undefined ? undefined : JSON.stringify(options.body),
			credentials: 'include', // cookie refresh của web đi theo
			signal
		});
	} catch (e) {
		if (timeout.aborted) throw ApiError.timeout();
		if (options.signal?.aborted) throw e; // người gọi chủ động hủy: để nguyên AbortError
		throw ApiError.network();
	}

	const text = await response.text();
	let parsed: unknown;
	try {
		parsed = text ? JSON.parse(text) : undefined;
	} catch {
		parsed = undefined; // ví dụ trang HTML lỗi của proxy
	}
	if (!response.ok) throw ApiError.fromHttp(response.status, parsed);
	return (parsed as { data?: T } | undefined)?.data as T;
}
