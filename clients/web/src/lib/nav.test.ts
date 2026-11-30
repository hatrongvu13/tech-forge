import { describe, expect, it } from 'vitest';
import { safeNext } from './nav';

describe('safeNext (chống open redirect)', () => {
	it('giữ đường dẫn nội bộ', () => {
		expect(safeNext('/orders/123')).toBe('/orders/123');
		expect(safeNext('/orders?x=1')).toBe('/orders?x=1');
	});

	it('bỏ mọi thứ có thể dẫn ra ngoài hoặc vòng lặp', () => {
		for (const bad of ['//evil.com', 'https://evil.com', '/\\evil.com', 'javascript:alert(1)', '', null, '/login', '/login?next=/']) {
			expect(safeNext(bad)).toBe('/');
		}
	});
});
