<script lang="ts">
	import { page } from '$app/state';
	import { ApiError } from '$lib/api/errors';
	import type { MfaStatusResponse, UserDetailResponse, UserResponse } from '$lib/api/types';
	import { auth } from '$lib/auth/store.svelte';
	import ErrorNotice from '$lib/components/ErrorNotice.svelte';
	import { formatDateTime } from '$lib/format';
	import { t } from '$lib/i18n';

	/**
	 * Một người dùng: khóa/mở, bắt buộc MFA, khôi phục MFA. Nút chỉ hiện khi có quyền; server vẫn kiểm quyền và luật
	 * cấp dưới (IDENTITY-4032) ở mỗi lời gọi.
	 */
	const id = $derived(page.params.id ?? '');

	let detail = $state<UserDetailResponse | null>(null);
	let mfa = $state<MfaStatusResponse | null>(null);
	let mfaError = $state<ApiError | null>(null);
	let error = $state<ApiError | null>(null);
	let notice = $state('');
	let busy = $state(false);

	async function load() {
		error = null;
		try {
			detail = await auth.api<UserDetailResponse>('GET', `/api/v1/users/${encodeURIComponent(id)}`);
		} catch (e) {
			error = e instanceof ApiError ? e : ApiError.network();
			return;
		}
		mfa = null;
		mfaError = null;
		if (auth.can('mfa:read')) {
			try {
				mfa = await auth.api<MfaStatusResponse>('GET', `/api/v1/users/${encodeURIComponent(id)}/mfa`);
			} catch (e) {
				mfaError = e instanceof ApiError ? e : ApiError.network(); // ví dụ MFA tắt, hay người kia không phải cấp dưới
			}
		}
	}

	$effect(() => {
		if (id) void load();
	});

	async function act(task: () => Promise<unknown>, done = '') {
		if (busy) return;
		busy = true;
		error = null;
		notice = '';
		try {
			await task();
			notice = done;
			await load();
		} catch (e) {
			error = e instanceof ApiError ? e : ApiError.network();
		} finally {
			busy = false;
		}
	}

	const path = (suffix: string) => `/api/v1/users/${encodeURIComponent(id)}${suffix}`;

	function setStatus(user: UserResponse, status: 'ACTIVE' | 'LOCKED') {
		void act(() => auth.api('PUT', path('/status'), { body: { status, version: user.version } }));
	}

	function setRequired(user: UserResponse, required: boolean) {
		void act(() => auth.api('PUT', path('/mfa/requirement'), { body: { required, version: user.version } }));
	}

	function resetMfa() {
		if (!confirm(t('admin.user.mfa.resetConfirm'))) return;
		void act(() => auth.api('POST', path('/mfa/reset')), t('admin.user.mfa.resetDone'));
	}
</script>

<svelte:head><title>{t('admin.users.title')} · {t('app.name')}</title></svelte:head>

<p><a href="/admin/users">{t('common.back')}</a></p>
{#if error}
	<ErrorNotice {error} onretry={load} />
{/if}
{#if notice}
	<p role="status">{notice}</p>
{/if}
{#if detail}
	{@const user = detail.user}
	<div class="card stack">
		<h1>{user.username}</h1>
		<dl class="detail">
			<dt>{t('admin.user.status')}</dt>
			<dd>{t(`userStatus.${user.status}`)}</dd>
			<dt>{t('admin.user.roles')}</dt>
			<dd>{detail.roles.filter((r) => r.active).map((r) => r.roleCode ?? r.roleId).join(', ') || '—'}</dd>
			<dt>{t('orders.createdAt')}</dt>
			<dd>{formatDateTime(user.createdAt)}</dd>
		</dl>

		{#if auth.can('user:change-status') && user.status !== 'DELETED'}
			<div class="row">
				{#if user.status === 'LOCKED'}
					<button type="button" disabled={busy} onclick={() => setStatus(user, 'ACTIVE')}>{t('admin.user.unlock')}</button>
				{:else}
					<button type="button" class="secondary" disabled={busy} onclick={() => setStatus(user, 'LOCKED')}>
						{t('admin.user.lock')}
					</button>
				{/if}
			</div>
		{/if}

		<h2>{t('admin.user.mfa')}</h2>
		{#if mfaError}
			<ErrorNotice error={mfaError} />
		{:else if mfa}
			<p>{t(`mfaState.${mfa.state}`)}{mfa.required ? ` · ${t('account.mfa.requiredNote')}` : ''}</p>
			<div class="row">
				{#if auth.can('mfa:require')}
					<button type="button" class="secondary" disabled={busy} onclick={() => setRequired(user, !mfa!.requiredByUser)}>
						{mfa.requiredByUser ? t('admin.user.mfa.unrequire') : t('admin.user.mfa.require')}
					</button>
				{/if}
				{#if auth.can('mfa:reset') && mfa.state !== 'NONE'}
					<button type="button" disabled={busy} onclick={resetMfa}>{t('admin.user.mfa.reset')}</button>
				{/if}
			</div>
		{/if}
	</div>
{/if}
