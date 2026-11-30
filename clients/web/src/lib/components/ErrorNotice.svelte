<script lang="ts">
	import type { ApiError } from '$lib/api/errors';
	import { t } from '$lib/i18n';

	let { error, onretry }: { error: ApiError; onretry?: () => void } = $props();
	// 403: thử lại không giúp được gì (thiếu quyền), nên không hiện nút.
</script>

<div class="notice-error" role="alert">
	<p style="margin: 0">{t(error.messageKey)}</p>
	{#if error.traceId}
		<p class="muted" style="margin: var(--space-1) 0 0">Mã tham chiếu: {error.traceId}</p>
	{/if}
	{#if onretry && error.status !== 403}
		<button type="button" class="secondary" style="margin-top: var(--space-3)" onclick={onretry}>
			{t('common.retry')}
		</button>
	{/if}
</div>
