import { describe, expect, it } from 'vitest';
import { ApiError } from '$lib/api/errors';
import type { OrderView } from '$lib/api/types';
import { OrderList } from './list.svelte';

const order = (id: string): OrderView => ({
	id,
	code: `ORD-${id}`,
	status: 'NEW',
	totalAmount: 1,
	currency: 'VND',
	createdAt: '2026-11-30T00:00:00Z'
});

function fakeApi(pages: { items: OrderView[]; nextCursor: string | null }[]) {
	const calls: Record<string, unknown>[] = [];
	let i = 0;
	const api = (async (_m: string, _p: string, options?: { query?: Record<string, unknown> }) => {
		calls.push(options?.query ?? {});
		const page = pages[Math.min(i++, pages.length - 1)];
		return page;
	}) as ConstructorParameters<typeof OrderList>[0];
	return { api, calls };
}

describe('OrderList', () => {
	it('tải trang đầu rồi trang kế bằng nextCursor', async () => {
		const { api, calls } = fakeApi([
			{ items: [order('3'), order('2')], nextCursor: 'c2' },
			{ items: [order('1')], nextCursor: null }
		]);
		const list = new OrderList(api, 2);

		await list.load();
		expect(list.status).toBe('ready');
		expect(list.hasMore).toBe(true);
		await list.loadMore();

		expect(list.items.map((o) => o.id)).toEqual(['3', '2', '1']);
		expect(list.hasMore).toBe(false);
		expect(calls).toEqual([{ limit: 2 }, { limit: 2, cursor: 'c2' }]);
	});

	it('không hiện trùng dòng khi trang sau lặp lại một đơn', async () => {
		const { api } = fakeApi([
			{ items: [order('2')], nextCursor: 'c' },
			{ items: [order('2'), order('1')], nextCursor: null }
		]);
		const list = new OrderList(api);
		await list.load();
		await list.loadMore();

		expect(list.items.map((o) => o.id)).toEqual(['2', '1']);
	});

	it('hết dữ liệu thì loadMore không gọi nữa', async () => {
		const { api, calls } = fakeApi([{ items: [order('1')], nextCursor: null }]);
		const list = new OrderList(api);
		await list.load();
		await list.loadMore();

		expect(calls).toHaveLength(1);
	});

	it('lỗi lần đầu thì status error, có thể tải lại', async () => {
		let fail = true;
		const api = (async () => {
			if (fail) throw ApiError.network();
			return { items: [order('1')], nextCursor: null };
		}) as ConstructorParameters<typeof OrderList>[0];
		const list = new OrderList(api);

		await list.load();
		expect(list.status).toBe('error');
		expect(list.error?.messageKey).toBe('errors.network');

		fail = false;
		await list.load();
		expect(list.status).toBe('ready');
		expect(list.error).toBeNull();
	});

	it('lỗi khi tải thêm thì giữ dữ liệu đã có và báo lỗi', async () => {
		let n = 0;
		const api = (async () => {
			if (n++ === 0) return { items: [order('1')], nextCursor: 'c' };
			throw ApiError.timeout();
		}) as ConstructorParameters<typeof OrderList>[0];
		const list = new OrderList(api);
		await list.load();
		await list.loadMore();

		expect(list.items).toHaveLength(1);
		expect(list.status).toBe('ready');
		expect(list.error?.kind).toBe('timeout');
		expect(list.hasMore).toBe(true);
	});

	it('kết quả của lần tải cũ về muộn không ghi đè lần tải mới', async () => {
		const resolvers: ((v: unknown) => void)[] = [];
		const api = (() => new Promise((resolve) => resolvers.push(resolve))) as unknown as ConstructorParameters<typeof OrderList>[0];
		const list = new OrderList(api);

		const first = list.load();
		const second = list.load();
		resolvers[1]({ items: [order('new')], nextCursor: null });
		await second;
		resolvers[0]({ items: [order('old')], nextCursor: null });
		await first;

		expect(list.items.map((o) => o.id)).toEqual(['new']);
	});

	it('prepend đưa đơn mới lên đầu và không nhân đôi', async () => {
		const { api } = fakeApi([{ items: [order('1')], nextCursor: null }]);
		const list = new OrderList(api);
		await list.load();
		list.prepend(order('2'));
		list.prepend(order('2'));

		expect(list.items.map((o) => o.id)).toEqual(['2', '1']);
	});
});
