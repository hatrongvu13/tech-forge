import { describe, expect, it } from 'vitest';
import { ApiError } from '$lib/api/errors';
import { cleanCode, qrPath, QUIET_ZONE, toPath } from '$lib/mfa/qr';
import { Session } from './session';

type Reply = { status: number; data?: unknown; code?: string };

/** Máy chủ giả: trả lần lượt theo đường dẫn, ghi lại body đã gửi. */
function server(routes: Record<string, Reply[]>) {
	const sent: { path: string; body: unknown }[] = [];
	const fetchImpl = async (input: RequestInfo | URL, init?: RequestInit): Promise<Response> => {
		const path = new URL(String(input), 'http://same-origin').pathname;
		sent.push({ path, body: init?.body ? JSON.parse(String(init.body)) : undefined });
		const reply = routes[path]?.shift() ?? { status: 404, code: 'COMMON-4040' };
		const body =
			reply.status < 400
				? { code: 'COMMON-0000', message: 'Success', data: reply.data }
				: { traceId: 't', code: reply.code, message: 'x' };
		return new Response(JSON.stringify(body), { status: reply.status });
	};
	const session = new Session({ http: { baseUrl: '', fetch: fetchImpl as typeof fetch, timeoutMs: 1000, clientType: 'web' } });
	return { session, sent };
}

const tokens = { status: 'AUTHENTICATED', accessToken: 'jwt', tokenType: 'Bearer', expiresIn: 300 };

describe('đăng nhập có MFA', () => {
	it('mật khẩu đúng nhưng cần mã: chưa đăng nhập, trả bước MFA', async () => {
		const { session } = server({
			'/api/v1/auth/login': [{ status: 200, data: { status: 'MFA_REQUIRED', challengeId: 'c1', challengeExpiresIn: 300 } }]
		});
		const outcome = await session.login('alice', 'pw');
		expect(outcome).toEqual({ kind: 'mfa', purpose: 'verify', challengeId: 'c1', expiresInSeconds: 300 });
		expect(session.state).toBe('unknown');
	});

	it('nhập mã đúng thì đăng nhập; gửi đúng một loại mã', async () => {
		const { session, sent } = server({ '/api/v1/auth/mfa/verify': [{ status: 200, data: tokens }, { status: 200, data: tokens }] });
		await session.verifyMfa('c1', { code: '123456' });
		expect(session.state).toBe('authenticated');
		await session.verifyMfa('c2', { recoveryCode: 'ABCDE-FGHJK' });
		expect(sent.map((s) => s.body)).toEqual([
			{ challengeId: 'c1', code: '123456' },
			{ challengeId: 'c2', recoveryCode: 'ABCDE-FGHJK' }
		]);
	});

	it('mã sai giữ nguyên trạng thái và báo đúng mã lỗi', async () => {
		const { session } = server({ '/api/v1/auth/mfa/verify': [{ status: 401, code: 'IDENTITY-4013' }] });
		const error = await session.verifyMfa('c1', { code: '000000' }).catch((e) => e);
		expect(error).toBeInstanceOf(ApiError);
		expect((error as ApiError).code).toBe('IDENTITY-4013');
		expect((error as ApiError).messageKey).toBe('errors.IDENTITY-4013');
		expect(session.state).toBe('unknown');
	});

	it('bị bắt buộc đăng ký: lấy QR, xác nhận mã đầu tiên, nhận mã khôi phục', async () => {
		const { session } = server({
			'/api/v1/auth/login': [{ status: 200, data: { status: 'MFA_ENROLLMENT_REQUIRED', challengeId: 'c9', challengeExpiresIn: 120 } }],
			'/api/v1/auth/mfa/enroll': [{ status: 200, data: { secret: 'ABC', otpauthUri: 'otpauth://totp/x', expiresAt: 'z' } }],
			'/api/v1/auth/mfa/enroll/confirm': [{ status: 200, data: { login: tokens, recoveryCodes: ['A', 'B'] } }]
		});
		expect((await session.login('alice', 'pw')).kind).toBe('mfa');
		expect((await session.beginEnrollment('c9')).otpauthUri).toBe('otpauth://totp/x');
		expect(await session.confirmEnrollment('c9', '123456')).toEqual(['A', 'B']);
		expect(session.state).toBe('authenticated');
	});

	it('đăng nhập không cần MFA vẫn như trước (kể cả máy chủ cũ không gửi status)', async () => {
		const { session } = server({
			'/api/v1/auth/login': [{ status: 200, data: tokens }, { status: 200, data: { accessToken: 'jwt', expiresIn: 300 } }]
		});
		expect(await session.login('alice', 'pw')).toEqual({ kind: 'authenticated' });
		expect(await session.login('alice', 'pw')).toEqual({ kind: 'authenticated' });
	});
});

describe('mã QR và ô nhập mã', () => {
	it('vẽ ô đen thành hình vuông có viền trắng', () => {
		const d = toPath(2, (r, c) => r === c);
		expect(d.size).toBe(2 + QUIET_ZONE * 2);
		expect(d.path).toBe(`M${QUIET_ZONE} ${QUIET_ZONE}h1v1h-1zM${QUIET_ZONE + 1} ${QUIET_ZONE + 1}h1v1h-1z`);
	});

	it('mã hóa được một otpauth URI thật', async () => {
		const d = await qrPath('otpauth://totp/Tech%20Forge:alice?secret=MZXW6YTBOI&issuer=Tech%20Forge');
		expect(d.size).toBeGreaterThanOrEqual(21 + QUIET_ZONE * 2);
		expect(d.path.length).toBeGreaterThan(100);
	});

	it('chỉ giữ 6 chữ số', () => {
		expect(cleanCode(' 123 456 ')).toBe('123456');
		expect(cleanCode('12a34567')).toBe('123456');
	});
});
