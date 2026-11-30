# Web (SvelteKit, chế độ SPA)

Đăng nhập và danh sách đơn hàng. Mã nguồn riêng cho web; chỉ dùng chung **hợp đồng** với Android qua `../contract`.

## Chạy

```bash
npm install
npm run dev        # http://localhost:5173, /api chuyển tiếp sang Gateway http://localhost:8000
npm test           # 29 test: kịch bản đăng nhập dùng chung, ánh xạ lỗi, danh sách phân trang
npm run check      # kiểm kiểu (svelte-check)
npm run build      # ra thư mục build/ (tĩnh, fallback index.html)
```

Cần Gateway (8000), identity (8080) và order (8081) đang chạy. Tạo quản trị đầu tiên bằng biến
`IDENTITY_BOOTSTRAP_ADMIN_PASSWORD` của identity, rồi đăng nhập `admin`.

## Sinh lại từ hợp đồng

Sau khi `clients/contract` đổi (OpenAPI, strings, design tokens):

```bash
npm run gen        # schema.d.ts, strings.json, tokens.css (cần Python 3 và mạng cho openapi-typescript)
```

Kết quả sinh ra được commit, nên build thường không cần các công cụ trên.

## Cấu trúc

| Thư mục | Việc |
|---|---|
| `src/lib/api` | `send` (một lời gọi HTTP, timeout, mã truy vết), `ApiError`, kiểu từ OpenAPI |
| `src/lib/auth/session.ts` | Phiên: access token trong RAM, làm mới single-flight + khóa liên tab. Thuần TypeScript |
| `src/lib/auth/store.svelte.ts` | Phản chiếu phiên vào `$state` cho giao diện |
| `src/lib/orders/list.svelte.ts` | Danh sách theo con trỏ, bỏ kết quả cũ về muộn |
| `src/routes` | `/login`, `/` (danh sách + tạo đơn), `/orders/[id]` |

Quy tắc đăng nhập: `../contract/auth-flow.md`. Refresh token là cookie `HttpOnly` mà JavaScript không đọc được.

## Lưu ý

- `$lib` được khai báo ở `vite.config.ts` và `tsconfig.json` (Kit 3 không còn tự cung cấp).
- `openapi-typescript` đòi TypeScript 5, Kit 3 đòi TypeScript 6, nên nó chạy qua `npx` với phiên bản ghim, không cài vào dự án.
- Cookie refresh có `Secure`. Chrome và Firefox chấp nhận trên `http://localhost`; Safari thì không.
