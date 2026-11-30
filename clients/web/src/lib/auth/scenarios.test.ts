import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { ApiError } from '$lib/api/errors';
import { Session } from './session';

/**
 * Chạy bộ kịch bản dùng chung của hợp đồng (clients/contract/test-vectors) trên Session thật,
 * với một máy chủ giả. Android phải chạy cùng bộ kịch bản này.
 */
const scenarios = JSON.parse(
	readFileSync(new URL('../../../../contract/test-vectors/auth-scenarios.json', import.meta.url), 'utf-8')
).scenarios as Scenario[];

interface Rule {
	when: string;
	bearer?: string;
	respond: { status: number; code?: string; issues?: string };
}
interface Scenario {
	name: string;
	start: 'anonymous' | { accessToken: string; expiresInSeconds: number };
	server: Rule[];
	calls: { do: string; count: number }[];
	expect: {
		results: string[];
		requests: Record<string, number>;
		sessionLost: number;
		finalState: string;
	};
}

function fakeServer(rules: Rule[]) {
	const counts: Record<string, number> = {};
	const fetchImpl = async (input: RequestInfo | URL, init?: RequestInit): Promise<Response> => {
		const url = new URL(String(input), 'http://same-origin');
		const key = `${init?.method ?? 'GET'} ${url.pathname}`;
		counts[key] = (counts[key] ?? 0) + 1;
		const auth = (init?.headers as Record<string, string>)?.Authorization;
		const rule = rules.find(
			(r) => r.when === key && (r.bearer === undefined || auth === `Bearer ${r.bearer}`)
		);
		await Promise.resolve(); // như mạng thật: phản hồi đến sau, không đồng bộ
		if (!rule) {
			return new Response(JSON.stringify({ code: 'COMMON-4040', message: 'no rule', traceId: 'x' }), { status: 404 });
		}
		const { status, code, issues } = rule.respond;
		const body =
			status < 400
				? { code: 'COMMON-0000', message: 'Success', data: issues ? { accessToken: issues, tokenType: 'Bearer', expiresIn: 300 } : {} }
				: { traceId: 't', code, message: 'x' };
		return new Response(JSON.stringify(body), { status });
	};
	return { fetchImpl: fetchImpl as typeof fetch, counts };
}

describe('auth scenarios (test-vectors/auth-scenarios.json)', () => {
	for (const scenario of scenarios) {
		it(scenario.name, async () => {
			const server = fakeServer(scenario.server);
			let lost = 0;
			const session = new Session({
				http: { baseUrl: '', fetch: server.fetchImpl, timeoutMs: 5000, clientType: 'web' },
				onSessionLost: () => lost++,
				lock: (task) => task()
			});
			if (scenario.start !== 'anonymous') {
				session.setAccess(scenario.start.accessToken, scenario.start.expiresInSeconds);
			} else {
				// anonymous: đã biết là chưa đăng nhập
				await session.logout();
			}
			server.counts['POST /api/v1/auth/logout'] = 0; // việc dựng trạng thái ban đầu không tính

			const pending: Promise<string>[] = [];
			for (const call of scenario.calls) {
				const [method, path] = call.do.split(' ');
				for (let i = 0; i < call.count; i++) {
					const run = path === '/api/v1/auth/login'
						? session.login('u', 'p')
						: session.api(method, path);
					pending.push(
						run.then(
							() => 'ok',
							(e) => (e instanceof ApiError ? e.signature : `unexpected:${String(e)}`)
						)
					);
				}
			}
			const results = await Promise.all(pending);

			expect(results).toEqual(scenario.expect.results);
			for (const [key, count] of Object.entries(scenario.expect.requests)) {
				expect(server.counts[key] ?? 0, `số request ${key}`).toBe(count);
			}
			expect(lost, 'số lần mất phiên').toBe(scenario.expect.sessionLost);
			expect(session.state).toBe(scenario.expect.finalState);
		});
	}
});
