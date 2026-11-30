<script lang="ts">
	import { page } from '$app/state';
	import { ApiError } from '$lib/api/errors';
	import type { OrderView } from '$lib/api/types';
	import { auth } from '$lib/auth/store.svelte';
	import ErrorNotice from '$lib/components/ErrorNotice.svelte';
	import OrderStatusBadge from '$lib/components/OrderStatusBadge.svelte';
	import { formatDateTime, formatMoney } from '$lib/format';
	import { t } from '$lib/i18n';

	let order = $state<OrderView | null>(null);
	let error = $state<ApiError | null>(null);
	let loading = $state(true);

	async function load(id: string) {
		loading = true;
		error = null;
		try {
			const loaded = await auth.api<OrderView>('GET', `/api/v1/orders/${encodeURIComponent(id)}`);
			if (id === page.params.id) order = loaded; // bỏ kết quả của đơn đã rời đi
		} catch (e) {
			if (id === page.params.id) error = e instanceof ApiError ? e : ApiError.network();
		} finally {
			if (id === page.params.id) loading = false;
		}
	}

	$effect(() => {
		const id = page.params.id;
		if (id) void load(id);
	});
</script>

<svelte:head><title>{t('orders.detail.title')} · {t('app.name')}</title></svelte:head>

<div class="stack">
	<p><a href="/">← {t('common.back')}</a></p>
	<h1>{t('orders.detail.title')}</h1>

	{#if loading}
		<p class="muted center" role="status">{t('common.loading')}</p>
	{:else if error}
		<ErrorNotice {error} onretry={() => page.params.id && load(page.params.id)} />
	{:else if order}
		<section class="card">
			<dl class="detail">
				<dt>{t('orders.code')}</dt>
				<dd>{order.code}</dd>
				<dt>{t('orders.status')}</dt>
				<dd><OrderStatusBadge status={order.status} /></dd>
				<dt>{t('orders.total')}</dt>
				<dd>{formatMoney(order.totalAmount, order.currency)}</dd>
				<dt>{t('orders.createdAt')}</dt>
				<dd>{formatDateTime(order.createdAt)}</dd>
			</dl>
		</section>
	{/if}
</div>
