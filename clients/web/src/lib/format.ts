const dateTime = new Intl.DateTimeFormat('vi-VN', { dateStyle: 'short', timeStyle: 'short' });

/** Tiền theo định dạng Việt Nam. Tiền tệ lạ thì in "số mã" thay vì lỗi. */
export function formatMoney(amount: number, currency: string): string {
	try {
		return new Intl.NumberFormat('vi-VN', { style: 'currency', currency }).format(amount);
	} catch {
		return `${amount} ${currency}`;
	}
}

export function formatDateTime(iso: string): string {
	const date = new Date(iso);
	return Number.isNaN(date.getTime()) ? iso : dateTime.format(date);
}
