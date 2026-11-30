<script lang="ts">
	import '$lib/styles/tokens.css';
	import '$lib/styles/base.css';
	import favicon from '$lib/assets/favicon.svg';
	import { goto } from '$app/navigation';
	import { page } from '$app/state';
	import { auth } from '$lib/auth/store.svelte';
	import ErrorNotice from '$lib/components/ErrorNotice.svelte';
	import RecoveryCodes from '$lib/components/RecoveryCodes.svelte';
	import { t } from '$lib/i18n';
	import { safeNext } from '$lib/nav';
	import type { LayoutProps } from './$types';

	let { children }: LayoutProps = $props();

	const onLoginPage = $derived(page.url.pathname === '/login');

	// Mở app: thử khôi phục phiên bằng cookie refresh.
	$effect(() => {
		void auth.start();
	});

	// Chặn trang cần đăng nhập, và đưa người đã đăng nhập khỏi trang đăng nhập.
	$effect(() => {
		if (auth.state === 'anonymous' && !onLoginPage) {
			const here = page.url.pathname + page.url.search;
			void goto(here === '/' ? '/login' : `/login?next=${encodeURIComponent(here)}`, { replaceState: true });
		} else if (auth.state === 'authenticated' && onLoginPage) {
			void goto(safeNext(page.url.searchParams.get('next')), { replaceState: true });
		}
	});

	async function logout() {
		await auth.logout();
	}
</script>

<svelte:head>
	<link rel="icon" href={favicon} />
	<title>{t('app.name')}</title>
</svelte:head>

{#if auth.state === 'unknown'}
	<main class="container center" aria-busy={!auth.startError}>
		{#if auth.startError}
			<ErrorNotice error={auth.startError} onretry={() => auth.start()} />
		{:else}
			<p class="muted" role="status">{t('common.loading')}</p>
		{/if}
	</main>
{:else if auth.state === 'authenticated' || onLoginPage}
	{#if auth.state === 'authenticated'}
		<header class="container row" style="padding-bottom: 0">
			<strong>{t('app.name')}</strong>
			<span class="row">
				{#if auth.can('user:read')}
					<a href="/admin/users">{t('admin.users.open')}</a>
				{/if}
				<a href="/account" class="muted">{auth.user?.fullName ?? auth.user?.username}</a>
				<button type="button" class="secondary" onclick={logout}>{t('common.logout')}</button>
			</span>
		</header>
	{/if}
	<main class="container">
		{#if auth.recoveryCodes.length > 0}
			<!-- Mã khôi phục chỉ có một lần: che mọi trang cho tới khi người dùng xác nhận đã cất. -->
			<RecoveryCodes codes={auth.recoveryCodes} ondone={() => auth.dismissRecoveryCodes()} />
		{:else}
			{@render children()}
		{/if}
	</main>
{/if}
