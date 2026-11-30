<script lang="ts">
	import { ApiError } from '$lib/api/errors';
	import type { EnrollmentResponse, MfaStatusResponse, RecoveryCodesResponse } from '$lib/api/types';
	import { auth } from '$lib/auth/store.svelte';
	import ErrorNotice from '$lib/components/ErrorNotice.svelte';
	import MfaEnroll from '$lib/components/MfaEnroll.svelte';
	import { t } from '$lib/i18n';
	import { cleanCode } from '$lib/mfa/qr';

	/** Bảo mật tài khoản: bật, tắt xác thực hai lớp, tạo lại mã khôi phục. */
	let status = $state<MfaStatusResponse | null>(null);
	let unavailable = $state(false);
	let loadError = $state<ApiError | null>(null);
	let error = $state<ApiError | null>(null);
	let busy = $state(false);

	let mode = $state<'idle' | 'enable-password' | 'enable-scan' | 'disable' | 'regenerate'>('idle');
	let password = $state('');
	let code = $state('');
	let enrollment = $state<EnrollmentResponse | null>(null);

	async function load() {
		loadError = null;
		try {
			status = await auth.api<MfaStatusResponse>('GET', '/api/v1/me/mfa');
		} catch (e) {
			const err = e instanceof ApiError ? e : ApiError.network();
			if (err.code === 'IDENTITY-4046') unavailable = true;
			else loadError = err;
		}
	}

	$effect(() => {
		void load();
	});

	function reset(next: typeof mode = 'idle') {
		mode = next;
		password = '';
		code = '';
		error = null;
		if (next === 'idle') enrollment = null;
	}

	async function run(task: () => Promise<void>) {
		if (busy) return;
		busy = true;
		error = null;
		try {
			await task();
		} catch (e) {
			error = e instanceof ApiError ? e : ApiError.network();
			code = '';
		} finally {
			busy = false;
		}
	}

	function begin(event: SubmitEvent) {
		event.preventDefault();
		void run(async () => {
			enrollment = await auth.api<EnrollmentResponse>('POST', '/api/v1/me/mfa/totp', { body: { password } });
			password = '';
			mode = 'enable-scan';
		});
	}

	async function confirm(value: string) {
		const res = await auth.api<RecoveryCodesResponse>('POST', '/api/v1/me/mfa/totp/confirm', { body: { code: value } });
		reset();
		auth.showRecoveryCodes(res.codes);
		await load();
	}

	function regenerate(event: SubmitEvent) {
		event.preventDefault();
		void run(async () => {
			const res = await auth.api<RecoveryCodesResponse>('POST', '/api/v1/me/mfa/recovery-codes', { body: { code } });
			reset();
			auth.showRecoveryCodes(res.codes);
			await load();
		});
	}

	function disable(event: SubmitEvent) {
		event.preventDefault();
		void run(async () => {
			await auth.api<void>('POST', '/api/v1/me/mfa/disable', { body: { password, code } });
			reset();
			await load();
		});
	}
</script>

<svelte:head><title>{t('account.title')} · {t('app.name')}</title></svelte:head>

<p><a href="/">{t('common.back')}</a></p>
<div class="card stack" style="max-width: 28rem">
	<h1>{t('account.title')}</h1>
	{#if unavailable}
		<p class="muted">{t('account.mfa.unavailable')}</p>
	{:else if loadError}
		<ErrorNotice error={loadError} onretry={load} />
	{:else if !status}
		<p class="muted" role="status">{t('common.loading')}</p>
	{:else}
		<p>{status.state === 'ACTIVE' ? t('account.mfa.on') : t('account.mfa.off')}</p>
		{#if status.required}
			<p class="muted">{t('account.mfa.requiredNote')}</p>
		{/if}
		{#if status.state === 'ACTIVE'}
			<p class="muted">{t('mfa.recovery.left', { count: status.recoveryCodesLeft })}</p>
		{/if}

		{#if error}
			<ErrorNotice {error} />
		{/if}

		{#if mode === 'idle'}
			<div class="row">
				{#if status.state !== 'ACTIVE'}
					<button type="button" onclick={() => reset('enable-password')}>{t('account.mfa.enable')}</button>
				{:else}
					<button type="button" class="secondary" onclick={() => reset('regenerate')}>
						{t('mfa.recovery.regenerate')}
					</button>
					{#if !status.required}
						<button type="button" class="secondary" onclick={() => reset('disable')}>{t('account.mfa.disable')}</button>
					{/if}
				{/if}
			</div>
		{:else if mode === 'enable-password'}
			<form onsubmit={begin}>
				<div class="field">
					<label for="pw">{t('account.password')}</label>
					<input id="pw" type="password" autocomplete="current-password" required maxlength="128" bind:value={password} />
				</div>
				<div class="row">
					<button type="submit" disabled={busy || !password}>{t('account.mfa.enable')}</button>
					<button type="button" class="secondary" onclick={() => reset()}>{t('common.back')}</button>
				</div>
			</form>
		{:else if mode === 'enable-scan' && enrollment}
			<MfaEnroll {enrollment} onconfirm={confirm} />
			<button type="button" class="secondary" onclick={() => reset()}>{t('common.back')}</button>
		{:else}
			<form onsubmit={mode === 'disable' ? disable : regenerate}>
				{#if mode === 'disable'}
					<div class="field">
						<label for="pw2">{t('account.password')}</label>
						<input id="pw2" type="password" autocomplete="current-password" required maxlength="128" bind:value={password} />
					</div>
				{/if}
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
				<div class="row">
					<button type="submit" disabled={busy || code.length !== 6 || (mode === 'disable' && !password)}>
						{mode === 'disable' ? t('account.mfa.disable') : t('mfa.recovery.regenerate')}
					</button>
					<button type="button" class="secondary" onclick={() => reset()}>{t('common.back')}</button>
				</div>
			</form>
		{/if}
	{/if}
</div>
