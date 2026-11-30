import { ApiError } from '$lib/api/errors';
import type { MeResponse } from '$lib/api/types';
import { can } from './permissions';
import type { EnrollmentResponse } from '$lib/api/types';
import { Session, type AuthState, type LoginOutcome } from './session';

/**
 * Trạng thái đăng nhập cho giao diện (Svelte). Logic thật nằm ở {@link Session}; lớp này chỉ phản chiếu
 * trạng thái vào `$state` và giữ thông tin người dùng.
 */
class AuthStore {
	state = $state<AuthState>('unknown');
	user = $state<MeResponse | null>(null);
	/** Lỗi khi khôi phục phiên lúc mở app (mạng, 5xx). Có lỗi thì cho người dùng bấm thử lại. */
	startError = $state<ApiError | null>(null);
	/**
	 * Mã khôi phục vừa tạo, chờ người dùng xác nhận đã cất. Có giá trị thì layout che mọi trang bằng danh sách mã:
	 * mã chỉ có một lần, không được để chuyển trang làm mất.
	 */
	recoveryCodes = $state<string[]>([]);

	private readonly core = new Session({
		http: { baseUrl: '', fetch: (...args) => fetch(...args), timeoutMs: 15_000, clientType: 'web' },
		onStateChange: (state) => (this.state = state),
		onSessionLost: () => (this.user = null)
	});
	private starting: Promise<void> | null = null;

	get permissions(): readonly string[] {
		return this.user?.permissions ?? [];
	}

	can(permission: string): boolean {
		return can(this.permissions, permission);
	}

	/** Khôi phục phiên lúc mở app. Gọi nhiều lần cũng chỉ chạy một lần, trừ khi lần trước lỗi. */
	start(): Promise<void> {
		this.starting ??= this.doStart().finally(() => {
			if (this.state === 'unknown') this.starting = null; // lỗi: cho phép thử lại
		});
		return this.starting;
	}

	private async doStart(): Promise<void> {
		this.startError = null;
		try {
			await this.core.restore();
			if (this.core.state === 'authenticated') await this.loadMe();
		} catch (e) {
			this.startError = e instanceof ApiError ? e : ApiError.network();
		}
	}

	/** Còn bước MFA thì trả về để trang đăng nhập hiện bước tiếp theo; chưa đăng nhập cho tới khi xong. */
	async login(username: string, password: string): Promise<LoginOutcome> {
		const outcome = await this.core.login(username, password);
		if (outcome.kind === 'authenticated') await this.afterLogin();
		return outcome;
	}

	async verifyMfa(challengeId: string, proof: { code: string } | { recoveryCode: string }): Promise<void> {
		await this.core.verifyMfa(challengeId, proof);
		await this.afterLogin();
	}

	beginEnrollment(challengeId: string): Promise<EnrollmentResponse> {
		return this.core.beginEnrollment(challengeId);
	}

	async confirmEnrollment(challengeId: string, code: string): Promise<void> {
		const codes = await this.core.confirmEnrollment(challengeId, code);
		this.recoveryCodes = codes; // trước khi đổi trang: layout hiện mã ngay
		await this.afterLogin();
	}

	showRecoveryCodes(codes: string[]): void {
		this.recoveryCodes = codes;
	}

	dismissRecoveryCodes(): void {
		this.recoveryCodes = [];
	}

	private async afterLogin(): Promise<void> {
		try {
			await this.loadMe();
		} catch (e) {
			await this.core.logout(); // đăng nhập được nhưng không đọc được hồ sơ: không để nửa chừng
			this.recoveryCodes = [];
			throw e;
		}
	}

	async logout(): Promise<void> {
		await this.core.logout();
		this.user = null;
		this.recoveryCodes = [];
	}

	private async loadMe(): Promise<void> {
		this.user = await this.core.api<MeResponse>('GET', '/api/v1/me');
	}

	/** Gọi API cần đăng nhập (tự làm mới token khi cần). */
	api<T>(...args: Parameters<Session['api']>): Promise<T> {
		return this.core.api<T>(...args);
	}
}

export const auth = new AuthStore();
