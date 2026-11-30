<script lang="ts">
	import { qrPath } from '$lib/mfa/qr';

	/** Vẽ chuỗi (otpauth://...) thành mã QR dạng SVG. Thư viện QR chỉ tải khi trang cần (không vào gói chính). */
	let { value, label }: { value: string; label: string } = $props();

	let drawing = $state<{ size: number; path: string } | null>(null);

	$effect(() => {
		let cancelled = false;
		void qrPath(value).then((d) => {
			if (!cancelled) drawing = d;
		});
		return () => {
			cancelled = true;
		};
	});
</script>

{#if drawing}
	<svg
		role="img"
		aria-label={label}
		viewBox="0 0 {drawing.size} {drawing.size}"
		width="200"
		height="200"
		shape-rendering="crispEdges"
		style="background: #fff; padding: 8px; border-radius: var(--radius-md, 8px)"
	>
		<path d={drawing.path} fill="#000" />
	</svg>
{:else}
	<div style="width: 216px; height: 216px" aria-busy="true"></div>
{/if}
