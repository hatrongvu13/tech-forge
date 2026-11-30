<script lang="ts">
	import { t } from '$lib/i18n';

	/** Danh sách mã khôi phục, chỉ hiện một lần. Người dùng phải bấm xác nhận đã cất mới đi tiếp. */
	let { codes, ondone }: { codes: string[]; ondone: () => void } = $props();

	let copied = $state(false);

	async function copy() {
		try {
			await navigator.clipboard.writeText(codes.join('\n'));
			copied = true;
		} catch {
			copied = false; // trình duyệt không cho: người dùng vẫn chép tay được
		}
	}
</script>

<div class="card stack" style="max-width: 28rem; margin: var(--space-6) auto 0">
	<h1>{t('mfa.recovery.title')}</h1>
	<p>{t('mfa.recovery.hint')}</p>
	<ol style="font-family: ui-monospace, monospace; columns: 2; margin: 0">
		{#each codes as code (code)}
			<li>{code}</li>
		{/each}
	</ol>
	<div class="row">
		<button type="button" class="secondary" onclick={copy}>
			{copied ? t('mfa.enroll.copied') : t('mfa.enroll.copy')}
		</button>
		<button type="button" onclick={ondone}>{t('mfa.recovery.done')}</button>
	</div>
</div>
