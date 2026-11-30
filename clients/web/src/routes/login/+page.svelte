<script lang="ts">
	import { ApiError } from '$lib/api/errors';
	import type { EnrollmentResponse } from '$lib/api/types';
	import { auth } from '$lib/auth/store.svelte';
	import ErrorNotice from '$lib/components/ErrorNotice.svelte';
	import MfaEnroll from '$lib/components/MfaEnroll.svelte';
	import { t } from '$lib/i18n';
	import { cleanCode } from '$lib/mfa/qr';

	/** password → (verify | enroll). Bước MFA hết hạn hay hỏng thì quay về password. */
	type Step =
		| { name: 'password' }
		| { name: 'verify'; challengeId: string }
		| { name: 'enroll'; challengeId: string; enrollment: EnrollmentResponse | null };

	let step = $state<Step>({ name: 'password' });
	let username = $state('');
	let password = $state('');
	let code = $state('');
	let recoveryCode = $state('');
	let useRecovery = $state(false);
	let busy = $state(false);
	let error = $state<ApiError | null>(null);

	/** Bước MFA không còn dùng được: đăng nhập lại từ đầu. */
	const CHALLENGE_GONE = new Set(['IDENTITY-4014', 'IDENTITY-4045']);

	async function run(task: () => Promise<void>) {
		if (busy) return;
		busy = true;
		error = null;
		try {
			await task();
		} catch (e) {
			error = e instanceof ApiError ? e : ApiError.network();
			if (error.code && CHALLENGE_GONE.has(error.code) && step.name !== 'password') step = { name: 'password' };
		} finally {
			busy = false;
		}
	}

	function submitPassword(event: SubmitEvent) {
		event.preventDefault();
		void run(async () => {
			const outcome = await auth.login(username.trim(), password);
			password = ''; // không giữ mật khẩu trong bộ nhớ lâu hơn cần thiết
			if (outcome.kind === 'mfa') {
				code = '';
				recoveryCode = '';
				useRecovery = false;
				step =
					outcome.purpose === 'verify'
						? { name: 'verify', challengeId: outcome.challengeId }
						: { name: 'enroll', challengeId: outcome.challengeId, enrollment: null };
				if (step.name === 'enroll') {
					const challengeId = step.challengeId;
					step = { name: 'enroll', challengeId, enrollment: await auth.beginEnrollment(challengeId) };
				}
			}
			// Đã vào: layout tự chuyển trang khi trạng thái thành authenticated.
		});
	}

	function submitCode(event: SubmitEvent) {
		event.preventDefault();
		if (step.name !== 'verify') return;
		const challengeId = step.challengeId;
		void run(async () => {
			try {
				await auth.verifyMfa(challengeId, useRecovery ? { recoveryCode: recoveryCode.trim() } : { code });
			} finally {
				code = '';
			}
		});
	}

	async function confirmEnrollment(value: string) {
		if (step.name !== 'enroll') return;
		await auth.confirmEnrollment(step.challengeId, value); // lỗi hiện ở MfaEnroll
	}

	function restart() {
		step = { name: 'password' };
		error = null;
	}
</script>

<svelte:head><title>{t('login.title')} · {t('app.name')}</title></svelte:head>

<div class="card" style="max-width: 24rem; margin: var(--space-6) auto 0">
	{#if step.name === 'password'}
		<h1>{t('login.title')}</h1>
		<form onsubmit={submitPassword}>
			{#if error}
				<ErrorNotice {error} />
			{/if}
			<div class="field">
				<label for="username">{t('login.username')}</label>
				<input id="username" name="username" autocomplete="username" required maxlength="100" bind:value={username} />
			</div>
			<div class="field">
				<label for="password">{t('login.password')}</label>
				<input
					id="password"
					name="password"
					type="password"
					autocomplete="current-password"
					required
					maxlength="128"
					bind:value={password}
				/>
			</div>
			<button type="submit" disabled={busy || !username.trim() || !password} style="width: 100%">
				{busy ? t('login.submitting') : t('login.submit')}
			</button>
		</form>
	{:else if step.name === 'verify'}
		<h1>{t('mfa.verify.title')}</h1>
		<form onsubmit={submitCode}>
			{#if error}
				<ErrorNotice {error} />
			{/if}
			{#if useRecovery}
				<div class="field">
					<label for="recovery">{t('mfa.recoveryCode')}</label>
					<input id="recovery" autocomplete="off" required maxlength="20" bind:value={recoveryCode} />
				</div>
			{:else}
				<p class="muted">{t('mfa.verify.hint')}</p>
				<div class="field">
					<label for="code">{t('mfa.code')}</label>
					<input
						id="code"
						inputmode="numeric"
						autocomplete="one-time-code"
						maxlength="7"
						required
						value={code}
						oninput={(e) => (code = cleanCode(e.currentTarget.value))}
					/>
				</div>
			{/if}
			<button
				type="submit"
				disabled={busy || (useRecovery ? !recoveryCode.trim() : code.length !== 6)}
				style="width: 100%"
			>
				{busy ? t('mfa.verify.submitting') : t('mfa.verify.submit')}
			</button>
			<p class="row" style="margin-top: var(--space-3)">
				<button type="button" class="secondary" onclick={() => (useRecovery = !useRecovery)}>
					{useRecovery ? t('mfa.useCode') : t('mfa.useRecovery')}
				</button>
				<button type="button" class="secondary" onclick={restart}>{t('common.back')}</button>
			</p>
		</form>
	{:else}
		<h1>{t('mfa.enroll.title')}</h1>
		<p>{t('mfa.enroll.required')}</p>
		{#if error}
			<ErrorNotice {error} />
		{/if}
		{#if step.enrollment}
			<MfaEnroll enrollment={step.enrollment} onconfirm={confirmEnrollment} />
		{:else}
			<p class="muted" role="status">{t('common.loading')}</p>
		{/if}
		<button type="button" class="secondary" style="margin-top: var(--space-3)" onclick={restart}>
			{t('common.back')}
		</button>
	{/if}
</div>
