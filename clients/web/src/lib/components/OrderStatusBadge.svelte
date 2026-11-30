<script lang="ts">
	import type { OrderStatus } from '$lib/api/types';
	import { t } from '$lib/i18n';

	let { status }: { status: OrderStatus } = $props();
</script>

<span class="badge {status}">{t(`status.${status}`)}</span>
