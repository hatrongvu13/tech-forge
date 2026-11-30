// Kiểm manifest Kubernetes ở mức "ý nghĩa", bổ sung cho kubeconform (kubeconform chỉ kiểm hình dạng theo schema).
//
//   cd deployment/k8s/tools && npm install && node check_manifests.mjs
//
// Bắt các lỗi mà schema bỏ qua: thiếu probe, Service trỏ sai nhãn hay sai tên cổng, mật khẩu viết thẳng vào manifest,
// pod chạy root, thiếu NetworkPolicy, Secret được tham chiếu mà không có mẫu, và biến môi trường gõ sai tên so với
// application.yml của service (gõ sai là service lặng lẽ dùng giá trị mặc định thay vì giá trị ta đặt).
import { readdirSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { parseAllDocuments } from 'yaml';

const here = dirname(fileURLToPath(import.meta.url));
export const k8sDir = join(here, '..');
const repoRoot = join(k8sDir, '..', '..');

/** Đọc mọi manifest ở thư mục (không đệ quy: `kubectl apply -f <thư mục>` cũng không đệ quy). */
export function loadDocs(dir = k8sDir, files = readdirSync(dir).filter((f) => f.endsWith('.yaml')).sort()) {
	return files.flatMap((file) =>
		parseAllDocuments(readFileSync(join(dir, file), 'utf-8'))
			.map((d) => d.toJS())
			.filter(Boolean)
			.map((doc) => ({ file, doc }))
	);
}

export function loadSecretNames() {
	const docs = loadDocs(join(k8sDir, 'examples'), ['secrets.example.yaml']);
	// identity-jwt-keys và identity-mfa-keys được tạo từ tệp bằng lệnh kubectl (ghi trong secrets.example.yaml).
	return new Set([...docs.filter((d) => d.doc.kind === 'Secret').map((d) => d.doc.metadata.name), 'identity-jwt-keys',
		'identity-mfa-keys']);
}

/** Tên biến ${NAME} trong application.yml: bắt buộc (không có mặc định) và tất cả. */
export function placeholders(service) {
	const text = readFileSync(join(repoRoot, service, 'src/main/resources/application.yml'), 'utf-8');
	const required = new Set();
	const all = new Set();
	for (const m of text.matchAll(/\$\{([A-Z0-9_]+)(:[^}]*)?\}/g)) {
		all.add(m[1]);
		if (m[2] === undefined) required.add(m[1]);
	}
	return { required, all };
}

const APPS = {
	gateway: 'apps/gateway',
	'identity-service': 'services/identity-service',
	'order-service': 'services/order-service'
};
const SPRING_STYLE = /^(SPRING_|SERVER_|HTV_|MANAGEMENT_)/; // thuộc tính Spring qua biến môi trường, không có ${...} trong yml
const SECRET_NAME = /(PASSWORD|SECRET|TOKEN|PRIVATE|CREDENTIAL)/;
const WORKLOADS_OUTSIDE_THIS_DIR = new Set(['redis', 'postgres']); // dev/*.yaml hoặc dịch vụ được quản lý

export function check(docs, secretNames = loadSecretNames(), apps = APPS, placeholdersOf = placeholders) {
	const errors = [];
	const fail = (where, message) => errors.push(`${where}: ${message}`);
	const of = (kind) => docs.filter((d) => d.doc.kind === kind);

	const workloads = of('Deployment');
	const byName = Object.fromEntries(workloads.map((d) => [d.doc.metadata.name, d.doc]));
	const configMaps = of('ConfigMap');
	const sharedKeys = new Set(configMaps.flatMap((c) => Object.keys(c.doc.data ?? {})));

	for (const { doc } of workloads) {
		const name = doc.metadata.name;
		const spec = doc.spec;
		const pod = spec.template.spec;
		const where = `Deployment/${name}`;
		const labels = spec.template.metadata?.labels ?? {};

		if ((spec.replicas ?? 1) < 2) fail(where, 'replicas phải từ 2 trở lên (chịu được mất một pod)');
		if (spec.strategy?.type !== 'RollingUpdate' || String(spec.strategy.rollingUpdate?.maxUnavailable) !== '0')
			fail(where, 'strategy phải là RollingUpdate với maxUnavailable 0');
		for (const [k, v] of Object.entries(spec.selector.matchLabels ?? {}))
			if (labels[k] !== v) fail(where, `selector ${k}=${v} không khớp nhãn của pod`);

		const hasPreStop = pod.containers.some((c) => c.lifecycle?.preStop);
		if ((pod.terminationGracePeriodSeconds ?? 30) < (hasPreStop ? 55 : 35))
			fail(where, 'terminationGracePeriodSeconds quá ngắn so với preStop (10 giây) + tắt êm của Spring (30 giây)');
		if (pod.automountServiceAccountToken !== false) fail(where, 'nên đặt automountServiceAccountToken: false (service không gọi API của Kubernetes)');
		if (pod.securityContext?.runAsNonRoot !== true) fail(where, 'pod phải chạy runAsNonRoot');
		if (pod.securityContext?.seccompProfile?.type !== 'RuntimeDefault') fail(where, 'thiếu seccompProfile RuntimeDefault');

		const volumeNames = new Set((pod.volumes ?? []).map((v) => v.name));
		for (const v of pod.volumes ?? [])
			if (v.secret && !secretNames.has(v.secret.secretName)) fail(where, `volume tham chiếu Secret "${v.secret.secretName}" không có trong mẫu`);

		const envNames = new Set();
		for (const c of pod.containers) {
			const cw = `${where}/${c.name}`;
			if (!c.image || !/:[^:@/]+$/.test(c.image) || c.image.endsWith(':latest')) fail(cw, `image phải có tag cụ thể, không dùng latest: ${c.image}`);
			for (const kind of ['requests', 'limits'])
				for (const r of ['cpu', 'memory']) if (!c.resources?.[kind]?.[r]) fail(cw, `thiếu resources.${kind}.${r}`);
			const sc = c.securityContext ?? {};
			if (sc.allowPrivilegeEscalation !== false) fail(cw, 'thiếu allowPrivilegeEscalation: false');
			if (sc.readOnlyRootFilesystem !== true) fail(cw, 'thiếu readOnlyRootFilesystem: true (ghi tạm vào emptyDir /tmp)');
			if (!(sc.capabilities?.drop ?? []).includes('ALL')) fail(cw, 'phải drop mọi capability');

			const ports = Object.fromEntries((c.ports ?? []).map((p) => [p.name, p.containerPort]));
			if (ports.management !== 8081) fail(cw, 'thiếu cổng "management" 8081 (probe và Prometheus)');
			for (const [probe, path] of [
				['startupProbe', '/actuator/health/liveness'],
				['livenessProbe', '/actuator/health/liveness'],
				['readinessProbe', '/actuator/health/readiness']
			]) {
				const get = c[probe]?.httpGet;
				if (!get) fail(cw, `thiếu ${probe}`);
				else if (get.port !== 'management' || get.path !== path) fail(cw, `${probe} phải gọi ${path} ở cổng "management"`);
			}
			if (!c.lifecycle?.preStop) fail(cw, 'thiếu preStop (chờ Service gỡ pod trước khi tắt)');
			for (const m of c.volumeMounts ?? []) if (!volumeNames.has(m.name)) fail(cw, `volumeMount "${m.name}" không có volume`);

			for (const e of c.env ?? []) {
				envNames.add(e.name);
				if (SECRET_NAME.test(e.name) && e.value !== undefined) fail(cw, `biến ${e.name} trông như bí mật nhưng viết thẳng giá trị; dùng secretKeyRef`);
				if (e.valueFrom?.secretKeyRef && !secretNames.has(e.valueFrom.secretKeyRef.name))
					fail(cw, `biến ${e.name} tham chiếu Secret "${e.valueFrom.secretKeyRef.name}" không có trong mẫu`);
			}
			for (const from of c.envFrom ?? [])
				if (from.configMapRef && !configMaps.some((m) => m.doc.metadata.name === from.configMapRef.name))
					fail(cw, `envFrom tham chiếu ConfigMap "${from.configMapRef.name}" không tồn tại`);

			// Biến môi trường phải khớp application.yml của service (gõ sai tên là bị bỏ qua lặng lẽ)
			const dir = apps[name];
			if (dir) {
				const { required, all } = placeholdersOf(dir);
				const provided = new Set([...envNames, ...sharedKeys]);
				for (const need of required) if (!provided.has(need)) fail(cw, `application.yml cần biến bắt buộc ${need} mà manifest không cung cấp`);
				const known = new Set([...all, ...Object.values(apps).flatMap((d) => [...placeholdersOf(d).all])]);
				for (const e of envNames)
					if (!known.has(e) && !SPRING_STYLE.test(e)) fail(cw, `biến ${e} không xuất hiện trong application.yml của service nào (gõ sai tên?)`);
			}
		}
	}
	for (const key of sharedKeys) {
		const known = new Set(Object.values(apps).flatMap((d) => [...placeholdersOf(d).all]));
		if (!known.has(key) && !SPRING_STYLE.test(key)) fail('ConfigMap', `khóa ${key} không xuất hiện trong application.yml của service nào (gõ sai tên?)`);
	}

	// ---- Service, PDB, HPA, Ingress phải trỏ đúng thứ có thật
	const podPortsOf = (selector) => {
		const match = workloads.find((w) => Object.entries(selector).every(([k, v]) => w.doc.spec.template.metadata?.labels?.[k] === v));
		return match ? Object.fromEntries(match.doc.spec.template.spec.containers.flatMap((c) => (c.ports ?? []).map((p) => [p.name, p.containerPort]))) : null;
	};
	for (const { doc } of of('Service')) {
		const where = `Service/${doc.metadata.name}`;
		const ports = podPortsOf(doc.spec.selector ?? {});
		if (!ports && !WORKLOADS_OUTSIDE_THIS_DIR.has(doc.spec.selector?.['app.kubernetes.io/name'])) fail(where, 'selector không khớp Deployment nào');
		for (const p of doc.spec.ports ?? [])
			if (ports && typeof p.targetPort === 'string' && !(p.targetPort in ports)) fail(where, `targetPort "${p.targetPort}" không có ở pod`);
		if (ports && ports.management !== undefined && (doc.spec.ports ?? []).some((p) => p.targetPort === 'management' || p.port === 8081))
			fail(where, 'không đưa cổng quản trị 8081 ra Service');
	}
	for (const { doc } of of('PodDisruptionBudget')) {
		if (!podPortsOf(doc.spec.selector.matchLabels)) fail(`PodDisruptionBudget/${doc.metadata.name}`, 'selector không khớp Deployment nào');
	}
	for (const { doc } of of('HorizontalPodAutoscaler')) {
		const t = doc.spec.scaleTargetRef;
		if (!byName[t.name]) fail(`HorizontalPodAutoscaler/${doc.metadata.name}`, `scaleTargetRef ${t.kind}/${t.name} không tồn tại`);
		else if ((byName[t.name].spec.replicas ?? 1) < doc.spec.minReplicas) fail(`HorizontalPodAutoscaler/${doc.metadata.name}`, 'minReplicas lớn hơn replicas của Deployment');
	}
	const services = Object.fromEntries(of('Service').map((s) => [s.doc.metadata.name, s.doc]));
	for (const { doc } of of('Ingress'))
		for (const rule of doc.spec.rules ?? [])
			for (const path of rule.http.paths) {
				const svc = services[path.backend.service.name];
				if (!svc) fail(`Ingress/${doc.metadata.name}`, `Service "${path.backend.service.name}" không tồn tại`);
				else if (!svc.spec.ports.some((p) => p.name === path.backend.service.port.name))
					fail(`Ingress/${doc.metadata.name}`, `Service "${svc.metadata.name}" không có cổng "${path.backend.service.port.name}"`);
			}
	const publicTargets = of('Ingress').flatMap((i) => i.doc.spec.rules.flatMap((r) => r.http.paths.map((p) => p.backend.service.name)));
	for (const t of publicTargets) if (t !== 'gateway') fail('Ingress', `chỉ Gateway được công khai, thấy: ${t}`);

	// ---- NetworkPolicy
	const policies = of('NetworkPolicy').map((p) => p.doc);
	const denyAll = policies.find((p) => Object.keys(p.spec.podSelector).length === 0 && !p.spec.ingress && !p.spec.egress
		&& p.spec.policyTypes?.includes('Ingress') && p.spec.policyTypes?.includes('Egress'));
	if (!denyAll) fail('NetworkPolicy', 'thiếu chính sách mặc định chặn hết (Ingress và Egress)');
	for (const name of Object.keys(byName)) {
		const own = policies.find((p) => p.spec.podSelector.matchLabels?.['app.kubernetes.io/name'] === name);
		if (!own) fail(`Deployment/${name}`, 'không có NetworkPolicy riêng');
	}
	const known = new Set([...Object.keys(byName), ...WORKLOADS_OUTSIDE_THIS_DIR]);
	for (const p of policies)
		for (const rule of [...(p.spec.ingress ?? []).flatMap((r) => r.from ?? []), ...(p.spec.egress ?? []).flatMap((r) => r.to ?? [])]) {
			const target = rule.podSelector?.matchLabels?.['app.kubernetes.io/name'];
			if (target && !known.has(target)) fail(`NetworkPolicy/${p.metadata.name}`, `trỏ tới "${target}" không tồn tại`);
		}
	return errors;
}

if (import.meta.url === `file://${process.argv[1]}`) {
	const docs = loadDocs();
	const errors = check(docs);
	const counts = docs.reduce((m, d) => ({ ...m, [d.doc.kind]: (m[d.doc.kind] ?? 0) + 1 }), {});
	console.log('Đã đọc:', Object.entries(counts).map(([k, n]) => `${n} ${k}`).join(', '));
	if (errors.length) {
		console.error(`\n${errors.length} lỗi:\n- ` + errors.join('\n- '));
		process.exit(1);
	}
	console.log('Manifest hợp lệ về ý nghĩa.');
}
