import { fileURLToPath } from 'node:url';
import { defineConfig } from 'vitest/config';
import adapter from '@sveltejs/adapter-static';
import { sveltekit } from '@sveltejs/kit/vite';

export default defineConfig({
	// $lib: Kit 3 không còn tự cung cấp bí danh này. Khai báo ở đây và ở tsconfig.json (paths).
	resolve: { alias: { $lib: fileURLToPath(new URL('./src/lib', import.meta.url)) } },
	plugins: [
		sveltekit({
			compilerOptions: {
				// Force runes mode for the project, except for libraries. Can be removed in svelte 6.
				runes: ({ filename }) =>
					filename.split(/[/\\]/).includes('node_modules') ? undefined : true
			},

						// SPA: không dựng sẵn trang, mọi đường dẫn rơi về index.html (đăng nhập quyết định ở trình duyệt).
			adapter: adapter({ fallback: 'index.html' })
		})
	],
	server: {
		// Dev: gọi cùng origin, Vite chuyển tiếp sang Gateway. Không cần CORS, cookie đăng nhập là cookie cùng origin.
		proxy: {
			'/api': 'http://localhost:8000',
			'/.well-known': 'http://localhost:8000'
		}
	},
	test: {
		expect: { requireAssertions: true },
		projects: [
			{
				extends: './vite.config.ts',
				test: {
					name: 'server',
					environment: 'node',
					include: ['src/**/*.{test,spec}.{js,ts}'],
					exclude: ['src/**/*.svelte.{test,spec}.{js,ts}']
				}
			}
		]
	}
});
