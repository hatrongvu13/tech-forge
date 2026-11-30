import { ApiError } from '$lib/api/errors';
import { send, type HttpConfig, type SendOptions } from '$lib/api/http';
import type { EnrolledLoginResponse, EnrollmentResponse, LoginResponse, TokenResponse } from '$lib/api/types';

export type AuthState = 'unknown' | 'authenticated' | 'anonymous';

/** Sau mật khẩu: đã vào hệ thống, hoặc còn bước MFA (nhập mã, hay phải đăng ký trước). */
export type LoginOutcome =
	| { kind: 'authenticated' }
	| { kind: 'mfa'; purpose: 'verify' | 'enroll'; challengeId: string; expiresInSeconds: number };

export interface SessionConfig {
	http: HttpConfig;
	/** Gọi khi một phiên đang đăng nhập bị mất (refresh bị từ chối). Đúng một lần cho mỗi lần mất. */
	onSessionLost?: () => void;
	onStateChange?: (state: AuthState) => void;
	now?: () => number;
	/** Làm mới token khi access token còn dưới ngần này mili giây. */
	refreshSkewMs?: number;
	/** Khóa liên tab để các tab không làm mới cùng lúc. Mặc định: Web Locks API nếu có. */
	lock?: <T>(task: () => Promise<T>) => Promise<T>;
}

const REFRESH = '/api/v1/auth/refresh';
const LOGIN = '/api/v1/auth/login';
const LOGOUT = '/api/v1/auth/logout';
const MFA_VERIFY = '/api/v1/auth/mfa/verify';
const MFA_ENROLL = '/api/v1/auth/mfa/enroll';
const MFA_ENROLL_CONFIRM = '/api/v1/auth/mfa/enroll/confirm';
const LOCK_NAME = 'tech-forge-refresh';

function defaultLock<T>(task: () => Promise<T>): Promise<T> {
	const locks = typeof navigator !== 'undefined' ? navigator.locks : undefined;
	return locks ? locks.request(LOCK_NAME, task) : task();
}

/**
 * Phiên đăng nhập của web. Hành vi được mô tả ở clients/contract/auth-flow.md và kiểm bằng
 * test-vectors/auth-scenarios.json. Thuần TypeScript, không phụ thuộc Svelte để dễ kiểm.
 *
 * Access token chỉ nằm trong RAM. Refresh token là cookie HttpOnly, JavaScript không bao giờ thấy.
 */
export class Session {
	private access: { token: string; expiresAt: number } | null = null;
	private current: AuthState = 'unknown';
	private inflight: Promise<void> | null = null;

	constructor(private readonly config: SessionConfig) {}

	get state(): AuthState {
		return this.current;
	}

	private now(): number {
		return (this.config.now ?? Date.now)();
	}

	private setState(next: AuthState): void {
		if (this.current === next) return;
		this.current = next;
		this.config.onStateChange?.(next);
	}

	/** Đặt access token mới và coi như đã đăng nhập. */
	setAccess(token: string, expiresInSeconds: number): void {
		this.access = { token, expiresAt: this.now() + expiresInSeconds * 1000 };
		this.setState('authenticated');
	}

	private loseSession(): void {
		const wasAuthenticated = this.current === 'authenticated';
		this.access = null;
		this.setState('anonymous');
		if (wasAuthenticated) this.config.onSessionLost?.();
	}

	// ------------------------------------------------------------ đăng nhập

	async login(username: string, password: string): Promise<LoginOutcome> {
		const res = await send<LoginResponse>(this.config.http, 'POST', LOGIN, { body: { username, password } });
		if ((res.status === 'MFA_REQUIRED' || res.status === 'MFA_ENROLLMENT_REQUIRED') && res.challengeId) {
			return {
				kind: 'mfa',
				purpose: res.status === 'MFA_REQUIRED' ? 'verify' : 'enroll',
				challengeId: res.challengeId,
				expiresInSeconds: res.challengeExpiresIn ?? 0
			};
		}
		this.acceptLogin(res);
		return { kind: 'authenticated' };
	}

	/** Bước MFA: mã 6 số hoặc một mã khôi phục (đúng một trong hai). */
	async verifyMfa(challengeId: string, proof: { code: string } | { recoveryCode: string }): Promise<void> {
		this.acceptLogin(await send<LoginResponse>(this.config.http, 'POST', MFA_VERIFY, { body: { challengeId, ...proof } }));
	}

	/** Bị bắt buộc bật MFA: lấy secret và otpauth URI để vẽ QR. */
	beginEnrollment(challengeId: string): Promise<EnrollmentResponse> {
		return send<EnrollmentResponse>(this.config.http, 'POST', MFA_ENROLL, { body: { challengeId } });
	}

	/** Xác nhận mã đầu tiên: vào hệ thống. Trả mã khôi phục (chỉ có một lần). */
	async confirmEnrollment(challengeId: string, code: string): Promise<string[]> {
		const res = await send<EnrolledLoginResponse>(this.config.http, 'POST', MFA_ENROLL_CONFIRM, {
			body: { challengeId, code }
		});
		this.acceptLogin(res.login);
		return res.recoveryCodes;
	}

	private acceptLogin(res: LoginResponse): void {
		if (!res.accessToken || res.expiresIn == null) throw ApiError.network(); // phản hồi không đúng hợp đồng
		this.setAccess(res.accessToken, res.expiresIn);
	}

	/** Đăng xuất: xóa token ở máy kể cả khi gọi máy chủ lỗi (server idempotent). */
	async logout(): Promise<void> {
		try {
			await send<void>(this.config.http, 'POST', LOGOUT, {});
		} catch {
			// vẫn đăng xuất ở máy
		} finally {
			this.access = null;
			this.setState('anonymous');
		}
	}

	/**
	 * Khôi phục phiên lúc mở app bằng cookie refresh. Không có phiên (401) thì sang `anonymous`.
	 * Lỗi mạng hoặc 5xx: giữ `unknown` và ném lỗi để giao diện cho thử lại, không coi là đăng xuất.
	 */
	async restore(): Promise<void> {
		try {
			await this.refreshOnce();
		} catch (e) {
			if (e instanceof ApiError && e.kind === 'sessionExpired') return; // đã sang anonymous
			throw e;
		}
	}

	// ----------------------------------------------------------- gọi API

	/** Gọi API cần đăng nhập. Tự làm mới trước (token sắp hết hạn) hoặc sau (gặp 401) đúng một lần. */
	async api<T>(method: string, path: string, options: Omit<SendOptions, 'token'> = {}): Promise<T> {
		if (this.access && this.access.expiresAt - this.now() < (this.config.refreshSkewMs ?? 30_000)) {
			await this.refreshOnce();
		}
		const used = this.access?.token;
		try {
			return await send<T>(this.config.http, method, path, { ...options, token: used });
		} catch (e) {
			if (!(e instanceof ApiError) || e.status !== 401 || !this.access) throw e;
			// Token đã đổi trong lúc chờ (một lời gọi khác vừa làm mới): chỉ cần gửi lại, không làm mới nữa.
			if (this.access.token === used) await this.refreshOnce();
			return await send<T>(this.config.http, method, path, { ...options, token: this.access?.token });
		}
	}

	/**
	 * Làm mới token. Refresh token chỉ dùng một lần và dùng lại bị coi là lộ (thu hồi cả phiên), nên:
	 * trong một app mọi người chờ chung một lời gọi (single-flight); giữa các tab dùng khóa liên tab.
	 */
	private refreshOnce(): Promise<void> {
		this.inflight ??= (this.config.lock ?? defaultLock)(() => this.doRefresh()).finally(() => {
			this.inflight = null;
		});
		return this.inflight;
	}

	private async doRefresh(): Promise<void> {
		try {
			const tokens = await send<TokenResponse>(this.config.http, 'POST', REFRESH, {});
			this.setAccess(tokens.accessToken, tokens.expiresIn);
		} catch (e) {
			if (e instanceof ApiError && e.kind === 'api' && e.status === 401) {
				this.loseSession();
				throw ApiError.sessionExpired();
			}
			throw e; // mạng, 5xx: giữ nguyên phiên
		}
	}
}
