import { ApiError } from '$lib/api/errors';
import type { CursorPageOrderView, OrderView } from '$lib/api/types';

type Api = <T>(method: string, path: string, options?: { query?: Record<string, string | number | undefined> }) => Promise<T>;

export type ListStatus = 'idle' | 'loading' | 'loadingMore' | 'ready' | 'error';

/**
 * Danh sách đơn phân trang theo con trỏ. Mỗi lần `load()` bắt đầu một "thế hệ" mới: kết quả của lần gọi cũ
 * về muộn bị bỏ, nên không ghi đè dữ liệu mới. Gộp theo `id` để dòng trùng không hiện hai lần.
 */
export class OrderList {
	items = $state<OrderView[]>([]);
	nextCursor = $state<string | null>(null);
	status = $state<ListStatus>('idle');
	error = $state<ApiError | null>(null);

	private generation = 0;

	constructor(
		private readonly api: Api,
		private readonly pageSize = 20
	) {}

	get hasMore(): boolean {
		return this.nextCursor !== null;
	}

	async load(): Promise<void> {
		const generation = ++this.generation;
		this.status = 'loading';
		this.error = null;
		try {
			const page = await this.api<CursorPageOrderView>('GET', '/api/v1/orders', { query: { limit: this.pageSize } });
			if (generation !== this.generation) return;
			this.items = page.items;
			this.nextCursor = page.nextCursor ?? null;
			this.status = 'ready';
		} catch (e) {
			if (generation !== this.generation) return;
			this.error = e instanceof ApiError ? e : ApiError.network();
			this.status = 'error';
		}
	}

	async loadMore(): Promise<void> {
		if (this.nextCursor === null || this.status !== 'ready') return;
		const generation = this.generation;
		this.status = 'loadingMore';
		try {
			const page = await this.api<CursorPageOrderView>('GET', '/api/v1/orders', {
				query: { limit: this.pageSize, cursor: this.nextCursor }
			});
			if (generation !== this.generation) return;
			const known = new Set(this.items.map((o) => o.id));
			this.items = [...this.items, ...page.items.filter((o) => !known.has(o.id))];
			this.nextCursor = page.nextCursor ?? null;
			this.status = 'ready';
		} catch (e) {
			if (generation !== this.generation) return;
			this.error = e instanceof ApiError ? e : ApiError.network();
			this.status = 'ready'; // giữ dữ liệu đã có; lỗi hiện kèm nút thử lại
		}
	}

	/** Đưa đơn vừa tạo lên đầu danh sách. */
	prepend(order: OrderView): void {
		this.items = [order, ...this.items.filter((o) => o.id !== order.id)];
	}
}
