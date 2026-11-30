// Sinh mã từ hợp đồng chung clients/contract. Chạy: npm run gen
// Kết quả được commit, nên build thường không cần Python hay mạng.
import { execFileSync } from 'node:child_process';
import { copyFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const web = fileURLToPath(new URL('..', import.meta.url));
const contract = fileURLToPath(new URL('../../contract/', import.meta.url));
const run = (cmd, args) => execFileSync(cmd, args, { cwd: web, stdio: 'inherit' });

// 1. Kiểu dữ liệu từ OpenAPI. Ghim phiên bản; không cài vào dự án vì nó đòi TypeScript 5 còn Kit 3 đòi TypeScript 6.
run('npx', ['--yes', 'openapi-typescript@7.13.0', `${contract}openapi.json`, '-o', 'src/lib/api/schema.d.ts']);

// 2. Chuỗi tiếng Việt dùng chung.
copyFileSync(`${contract}strings.json`, `${web}src/lib/i18n/strings.json`);
console.log('đã chép strings.json');

// 3. Design tokens -> CSS.
run('python3', [`${contract}tools/gen_tokens.py`, 'web']);
