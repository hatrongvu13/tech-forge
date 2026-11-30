import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { ApiError } from './errors';
import { send } from './http';
import { t } from '$lib/i18n';

const vectors = JSON.parse(
	readFileSync(new URL('../../../../contract/test-vectors/error-mapping.json', import.meta.url), 'utf-8')
).cases as {
	name: string;
	response: { status?: number; body?: unknown; rawBody?: string; networkError?: boolean; timeout?: boolean };
	expect: { kind: string; status: number; code: string | null; traceId: string | null; messageKey: string };
}[];

describe('error mapping (test-vectors/error-mapping.json)', () => {
	for (const c of vectors) {
		it(c.name, async () => {
			const fetchImpl = (async (_url: unknown, init?: RequestInit) => {
				if (c.response.networkError) throw new TypeError('Failed to fetch');
				if (c.response.timeout) {
					// phản hồi không bao giờ đến: chờ tới khi tín hiệu hết hạn của client bắt
					await new Promise((_, reject) =>
						init?.signal?.addEventListener('abort', () => reject(new DOMException('aborted', 'AbortError')))
					);
				}
				const raw = c.response.rawBody ?? JSON.stringify(c.response.body);
				return new Response(raw, { status: c.response.status });
			}) as typeof fetch;

			const error = await send({ baseUrl: '', fetch: fetchImpl, timeoutMs: c.response.timeout ? 20 : 1000, clientType: 'web' }, 'GET', '/x').then(
				() => null,
				(e) => e as ApiError
			);

			expect(error).toBeInstanceOf(ApiError);
			expect({
				kind: error!.kind,
				status: error!.status,
				code: error!.code,
				traceId: error!.traceId,
				messageKey: error!.messageKey
			}).toEqual(c.expect);
		});
	}

	it('mọi messageKey trong bộ kiểm đều có chuỗi tiếng Việt', () => {
		for (const c of vectors) expect(t(c.expect.messageKey)).not.toBe(c.expect.messageKey);
	});
});

describe('send', () => {
	it('gắn X-Client-Type, X-Trace-Id an toàn và Bearer; trả data của phong bì', async () => {
		let captured: RequestInit | undefined;
		let url = '';
		const fetchImpl = (async (u: string, init?: RequestInit) => {
			url = u;
			captured = init;
			return new Response(JSON.stringify({ code: 'COMMON-0000', message: 'ok', data: { a: 1 } }), { status: 200 });
		}) as unknown as typeof fetch;

		const data = await send<{ a: number }>(
			{ baseUrl: '', fetch: fetchImpl, timeoutMs: 1000, clientType: 'web' },
			'GET',
			'/api/v1/orders',
			{ token: 'tok', query: { limit: 5, cursor: undefined } }
		);

		const headers = captured!.headers as Record<string, string>;
		expect(data).toEqual({ a: 1 });
		expect(url).toBe('/api/v1/orders?limit=5');
		expect(headers['X-Client-Type']).toBe('web');
		expect(headers.Authorization).toBe('Bearer tok');
		expect(headers['X-Trace-Id']).toMatch(/^[A-Za-z0-9._-]{1,64}$/);
		expect(captured!.credentials).toBe('include');
	});
});
