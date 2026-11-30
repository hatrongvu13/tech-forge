import { describe, expect, it } from 'vitest';
import { can, covers } from './permissions';

describe('permissions (cùng quy tắc với PermissionCodes của server)', () => {
	it('khớp chính xác, hoặc bao trùm bằng * và miền:*', () => {
		expect(covers('order:read', 'order:read')).toBe(true);
		expect(covers('*', 'order:read')).toBe(true);
		expect(covers('order:*', 'order:create')).toBe(true);
	});

	it('không bao trùm sang miền khác hay hành động khác', () => {
		expect(covers('order:read', 'order:create')).toBe(false);
		expect(covers('order:*', 'orders:read')).toBe(false);
		expect(covers('user:*', 'order:read')).toBe(false);
	});

	it('can: một trong các quyền đã cấp đủ là được; rỗng thì không', () => {
		expect(can(['user:read', 'order:*'], 'order:create')).toBe(true);
		expect(can([], 'order:read')).toBe(false);
	});
});
