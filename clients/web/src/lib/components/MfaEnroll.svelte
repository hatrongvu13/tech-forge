<script lang="ts">
	import { ApiError } from '$lib/api/errors';
	import type { EnrollmentResponse } from '$lib/api/types';
	import ErrorNotice from '$lib/components/ErrorNotice.svelte';
	import QrCode from '$lib/components/QrCode.svelte';
	import { t } from '$lib/i18n';
	import { cleanCode } from '$lib/mfa/qr';

	/** Bước đăng ký: quét QR (hoặc gõ khóa), nhập mã đầu tiên. `onconfirm` gửi mã lên máy chủ. */
	let { enrollment, onconfirm }: { enrollment: EnrollmentResponse; onconfirm: (code: string) => Promise<void> } =
		$props();

	let code = $state('');
	let busy = $state(false);
	let error = $state<ApiError | null>(null);
	let copied = $state(false);

	async function submit(event: SubmitEvent) {
		event.preventDefault();
		if (busy) return;
		busy = true;
		error = null;
		try {
			await onconfirm(code);
		} catch (e) {
			error = e instanceof ApiError ? e : ApiError.network();
			code = '';
		} finally {
			busy = false;
		}
	}

	async function copySecret() {
		try {
			await navigator.clipboard.writeText(enrollment.secret);
			copied = true;
		} catch {
			copied = false;
		}
	}
</script>

<div class="stack">
	<p>{t('mfa.enroll.scan')}</p>
	<div class="center"><QrCode value={enrollment.otpauthUri} label={t('mfa.enroll.title')} /></div>
	<p><a href={enrollment.otpauthUri}>{t('mfa.enroll.openApp')}</a></p>
	<p class="muted" style="margin-bottom: 0">{t('mfa.enroll.manual')}</p>
	<div class="row">
		<code style="word-break: break-all">{enrollment.secret}</code>
		<button type="button" class="secondary" onclick={copySecret}>
			{copied ? t('mfa.enroll.copied') : t('mfa.enroll.copy')}
		</button>
	</div>
	<form onsubmit={submit}>
		{#if error}
			<ErrorNotice {error} />
		{/if}
		<div class="field">
			<label for="mfa-code">{t('mfa.code')}</label>
			<input
				id="mfa-code"
				inputmode="numeric"
				autocomplete="one-time-code"
				maxlength="7"
				required
				value={code}
				oninput={(e) => (code = cleanCode(e.currentTarget.value))}
			/>
		</div>
		<button type="submit" disabled={busy || code.length !== 6} style="width: 100%">
			{busy ? t('mfa.verify.submitting') : t('mfa.enroll.submit')}
		</button>
	</form>
</div>
