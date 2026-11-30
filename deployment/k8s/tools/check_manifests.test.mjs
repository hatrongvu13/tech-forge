// Kiểm chính công cụ kiểm: manifest thật phải qua, mỗi lần cố ý làm hỏng một chỗ thì phải bị bắt đúng lỗi đó.
//   cd deployment/k8s/tools && npm test
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { check, loadDocs } from './check_manifests.mjs';

const fresh = () => structuredClone(loadDocs());
const deployment = (docs, name) => docs.find((d) => d.doc.kind === 'Deployment' && d.doc.metadata.name === name).doc;
const container = (docs, name = 'gateway') => deployment(docs, name).spec.template.spec.containers[0];

/** Làm hỏng manifest bằng `mutate`, rồi mong công cụ báo lỗi khớp `expected`. */
function rejects(label, mutate, expected) {
	test(`bắt lỗi: ${label}`, () => {
		const docs = fresh();
		const result = mutate(docs);
		const out = Array.isArray(result) ? result : docs;
		const errors = check(out);
		assert.ok(errors.some((e) => expected.test(e)), `không thấy lỗi ${expected}; thực tế:\n${errors.join('\n')}`);
	});
}

test('manifest thật không có lỗi', () => {
	assert.deepEqual(check(fresh()), []);
});

rejects('thiếu readinessProbe', (d) => delete container(d).readinessProbe, /thiếu readinessProbe/);
rejects('probe sai đường dẫn', (d) => (container(d).livenessProbe.httpGet.path = '/health'), /livenessProbe phải gọi/);
rejects('replicas 1', (d) => (deployment(d, 'identity-service').spec.replicas = 1), /replicas phải từ 2/);
rejects('maxUnavailable khác 0', (d) => (deployment(d, 'order-service').spec.strategy.rollingUpdate.maxUnavailable = 1), /maxUnavailable 0/);
rejects('image tag latest', (d) => (container(d).image = 'ghcr.io/x/gateway:latest'), /không dùng latest/);
rejects('image không có tag', (d) => (container(d).image = 'ghcr.io/x/gateway'), /image phải có tag/);
rejects('mật khẩu viết thẳng', (d) => container(d).env.push({ name: 'REDIS_PASSWORD', value: 'abc' }), /secretKeyRef/);
rejects('thiếu resources', (d) => delete container(d).resources.limits.memory, /thiếu resources.limits.memory/);
rejects('chạy root', (d) => (deployment(d, 'gateway').spec.template.spec.securityContext.runAsNonRoot = false), /runAsNonRoot/);
rejects('thiếu preStop', (d) => delete container(d).lifecycle, /thiếu preStop/);
rejects('Secret tham chiếu không có mẫu', (d) => container(d).env.push({ name: 'X_PASSWORD', valueFrom: { secretKeyRef: { name: 'khong-co', key: 'k' } } }), /không có trong mẫu/);
rejects('biến môi trường gõ sai tên', (d) => container(d).env.push({ name: 'IDENTITY_JWKS_URL_TYPO', value: 'x' }), /gõ sai tên/);
rejects('Service trỏ sai nhãn', (d) => (d.find((x) => x.doc.kind === 'Service' && x.doc.metadata.name === 'gateway').doc.spec.selector = { 'app.kubernetes.io/name': 'nope' }), /selector không khớp/);
rejects('Service lộ cổng quản trị', (d) => d.find((x) => x.doc.kind === 'Service' && x.doc.metadata.name === 'gateway').doc.spec.ports.push({ name: 'm', port: 8081, targetPort: 'management' }), /cổng quản trị/);
rejects('Ingress công khai service khác', (d) => (d.find((x) => x.doc.kind === 'Ingress').doc.spec.rules[0].http.paths[0].backend.service.name = 'identity-service'), /chỉ Gateway/);
rejects('thiếu NetworkPolicy riêng', (d) => d.filter((x) => !(x.doc.kind === 'NetworkPolicy' && x.doc.spec.podSelector.matchLabels?.['app.kubernetes.io/name'] === 'order-service')), /không có NetworkPolicy riêng/);
rejects('thiếu chặn mặc định', (d) => d.filter((x) => !(x.doc.kind === 'NetworkPolicy' && Object.keys(x.doc.spec.podSelector).length === 0 && !x.doc.spec.ingress && !x.doc.spec.egress && x.doc.spec.policyTypes?.length === 2)), /chặn hết/);
rejects('HPA trỏ Deployment không tồn tại', (d) => (d.find((x) => x.doc.kind === 'HorizontalPodAutoscaler').doc.spec.scaleTargetRef.name = 'ma'), /không tồn tại/);
