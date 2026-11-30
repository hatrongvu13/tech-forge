<script lang="ts">
	import { ApiError } from '$lib/api/errors';
	import type { CursorPageUserResponse, UserResponse } from '$lib/api/types';
	import { auth } from '$lib/auth/store.svelte';
	import ErrorNotice from '$lib/components/ErrorNotice.svelte';
	import { t } from '$lib/i18n';

	/** Danh sách người dùng (cần user:read). Tìm theo tiền tố tên, email; tải thêm theo con trỏ. */
	let q = $state('');
	let items = $state<UserResponse[]>([]);
	let next = $state<string | null>(null);
	let busy = $state(false);
	let error = $state<ApiError | null>(null);

	async function load(reset: boolean) {
		if (busy) return;
		busy = true;
		error = null;
		try {
			const page = await auth.api<CursorPageUserResponse>('GET', '/api/v1/users', {
				query: { q: q.trim() || undefined, cursor: reset ? undefined : (next ?? undefined), limit: 50 }
			});
			items = reset ? page.items : [...items, ...page.items];
			next = page.nextCursor ?? null;
		} catch (e) {
			error = e instanceof ApiError ? e : ApiError.network();
		} finally {
			busy = false;
		}
	}

	$effect(() => {
		void load(true);
	});

	function search(event: SubmitEvent) {
		event.preventDefault();
		void load(true);
	}
</script>

<svelte:head><title>{t('admin.users.title')} · {t('app.name')}</title></svelte:head>

<p><a href="/">{t('common.back')}</a></p>
<div class="stack">
	<h1>{t('admin.users.title')}</h1>
	<form class="row" onsubmit={search}>
		<input aria-label={t('admin.users.search')} placeholder={t('admin.users.search')} maxlength="100" bind:value={q} />
		<button type="submit" disabled={busy}>{t('admin.users.search')}</button>
	</form>
	{#if error}
		<ErrorNotice {error} onretry={() => load(items.length === 0)} />
	{/if}
	{#if items.length === 0 && !busy && !error}
		<p class="muted">{t('admin.users.empty')}</p>
	{/if}
	<ul class="order-list">
		{#each items as user (user.id)}
			<li>
				<a class="order-item" href="/admin/users/{user.id}">
					<span>
						<strong>{user.username}</strong>
						<span class="muted">{user.fullName ?? ''} {user.email ?? ''}</span>
					</span>
					<span class="badge">{t(`userStatus.${user.status}`)}</span>
				</a>
			</li>
		{/each}
	</ul>
	{#if next}
		<button type="button" class="secondary" disabled={busy} onclick={() => load(false)}>
			{busy ? t('orders.loadingMore') : t('orders.loadMore')}
		</button>
	{/if}
</div>
