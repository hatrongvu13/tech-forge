<script lang="ts">
	import { ApiError } from '$lib/api/errors';
	import type { CreateOrderRequest, OrderView } from '$lib/api/types';
	import { auth } from '$lib/auth/store.svelte';
	import ErrorNotice from '$lib/components/ErrorNotice.svelte';
	import OrderStatusBadge from '$lib/components/OrderStatusBadge.svelte';
	import { formatDateTime, formatMoney } from '$lib/format';
	import { t } from '$lib/i18n';
	import { OrderList } from '$lib/orders/list.svelte';

	const list = new OrderList((...args) => auth.api(...args));

	$effect(() => {
		void list.load();
	});

	// Tự tải thêm khi cuộn tới cuối; nút "Tải thêm" vẫn có để bàn phím và trình đọc màn hình dùng.
	let sentinel = $state<HTMLElement>();
	$effect(() => {
		if (!sentinel) return;
		const observer = new IntersectionObserver((entries) => {
			if (entries.some((e) => e.isIntersecting)) void list.loadMore();
		}, { rootMargin: '200px' });
		observer.observe(sentinel);
		return () => observer.disconnect();
	});

	// ---- tạo đơn (chỉ hiện khi có quyền; server vẫn kiểm quyền thật) ----
	let amount = $state('');
	let currency = $state<CreateOrderRequest['currency']>('VND');
	let creating = $state(false);
	let createError = $state<ApiError | null>(null);

	async function create(event: SubmitEvent) {
		event.preventDefault();
		if (creating) return;
		creating = true;
		createError = null;
		try {
			const created = await auth.api<OrderView>('POST', '/api/v1/orders', {
				body: { totalAmount: Number(amount), currency } satisfies CreateOrderRequest
			});
			list.prepend(created);
			amount = '';
		} catch (e) {
			createError = e instanceof ApiError ? e : ApiError.network();
		} finally {
			creating = false;
		}
	}
</script>

<svelte:head><title>{t('orders.title')} · {t('app.name')}</title></svelte:head>

<div class="stack">
	<h1>{t('orders.title')}</h1>

	{#if auth.can('order:create')}
		<section class="card" aria-labelledby="create-title">
			<h2 id="create-title">{t('orders.create.title')}</h2>
			<form onsubmit={create}>
				{#if createError}
					<ErrorNotice error={createError} />
				{/if}
				<div class="row" style="align-items: end; justify-content: flex-start">
					<div class="field" style="margin: 0; flex: 1 1 10rem">
						<label for="amount">{t('orders.create.amount')}</label>
						<input id="amount" type="number" inputmode="decimal" min="0.01" step="0.01" required bind:value={amount} />
					</div>
					<div class="field" style="margin: 0; flex: 0 0 7rem">
						<label for="currency">{t('orders.create.currency')}</label>
						<select id="currency" bind:value={currency}>
							<option value="VND">VND</option>
							<option value="USD">USD</option>
						</select>
					</div>
					<button type="submit" disabled={creating || !amount}>
						{creating ? t('orders.create.submitting') : t('orders.create.submit')}
					</button>
				</div>
			</form>
		</section>
	{/if}

	{#if list.status === 'loading' || list.status === 'idle'}
		<p class="muted center" role="status">{t('common.loading')}</p>
	{:else if list.status === 'error' && list.error}
		<ErrorNotice error={list.error} onretry={() => list.load()} />
	{:else}
		{#if list.items.length === 0}
			<p class="muted center">{t('orders.empty')}</p>
		{:else}
			<ul class="order-list">
				{#each list.items as order (order.id)}
					<li>
						<a class="card order-item" href="/orders/{order.id}">
							<span class="order-code">{order.code}</span>
							<span class="order-total">{formatMoney(order.totalAmount, order.currency)}</span>
							<span class="muted">{formatDateTime(order.createdAt)}</span>
							<span><OrderStatusBadge status={order.status} /></span>
						</a>
					</li>
				{/each}
			</ul>
		{/if}

		{#if list.error}
			<ErrorNotice error={list.error} onretry={() => list.loadMore()} />
		{/if}

		<div bind:this={sentinel} class="center" style="padding: var(--space-3)">
			{#if list.status === 'loadingMore'}
				<p class="muted" role="status">{t('orders.loadingMore')}</p>
			{:else if list.hasMore}
				<button type="button" class="secondary" onclick={() => list.loadMore()}>{t('orders.loadMore')}</button>
			{:else if list.items.length > 0}
				<p class="muted">{t('orders.end')}</p>
			{/if}
		</div>
	{/if}
</div>
