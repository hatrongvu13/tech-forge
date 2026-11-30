import { hasString } from '$lib/i18n';

export type ApiErrorKind = 'api' | 'network' | 'timeout' | 'sessionExpired';

/**
 * Lỗi gọi API, đã chuẩn hóa. `messageKey` tra trong strings.json để hiển thị.
 * `code` và `traceId` giữ nguyên từ máy chủ để người dùng báo lỗi (xem test-vectors/error-mapping.json).
 */
export class ApiError extends Error {
	readonly kind: ApiErrorKind;
	readonly status: number;
	readonly code: string | null;
	readonly traceId: string | null;
	readonly messageKey: string;

	constructor(init: {
		kind: ApiErrorKind;
		status: number;
		code: string | null;
		traceId: string | null;
		messageKey: string;
		message?: string;
	}) {
		super(init.message ?? init.messageKey);
		this.name = 'ApiError';
		this.kind = init.kind;
		this.status = init.status;
		this.code = init.code;
		this.traceId = init.traceId;
		this.messageKey = init.messageKey;
	}

	/** Dạng ngắn dùng trong kịch bản kiểm: 'api:401:COMMON-4010' | 'network' | 'timeout' | 'sessionExpired'. */
	get signature(): string {
		return this.kind === 'api' ? `api:${this.status}:${this.code}` : this.kind;
	}

	/** Phản hồi HTTP lỗi. `body` là JSON đã parse (hoặc undefined nếu không phải JSON). */
	static fromHttp(status: number, body: unknown): ApiError {
		const envelope = typeof body === 'object' && body !== null ? (body as Record<string, unknown>) : {};
		const code = typeof envelope.code === 'string' ? envelope.code : null;
		const traceId = typeof envelope.traceId === 'string' ? envelope.traceId : null;
		const key = code ? `errors.${code}` : '';
		return new ApiError({
			kind: 'api',
			status,
			code,
			traceId,
			messageKey: key && hasString(key) ? key : 'errors.default',
			message: typeof envelope.message === 'string' ? envelope.message : undefined
		});
	}

	static network(): ApiError {
		return new ApiError({ kind: 'network', status: 0, code: null, traceId: null, messageKey: 'errors.network' });
	}

	static timeout(): ApiError {
		return new ApiError({ kind: 'timeout', status: 0, code: null, traceId: null, messageKey: 'errors.timeout' });
	}

	static sessionExpired(): ApiError {
		return new ApiError({
			kind: 'sessionExpired',
			status: 401,
			code: 'IDENTITY-4012',
			traceId: null,
			messageKey: 'errors.sessionExpired'
		});
	}
}
