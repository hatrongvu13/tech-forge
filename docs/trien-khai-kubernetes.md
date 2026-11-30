# Triển khai lên Kubernetes (Phase 6)

Trạng thái: manifest đã qua kubeconform và công cụ kiểm riêng. **Chưa chạy trên cụm thật** (không có kubectl, cụm hay Docker daemon khi viết).

## Quyết định

| Việc | Chọn | Lý do |
|---|---|---|
| Dựng image | Jib (đã cấu hình ở `platform/parent/pom.xml`), không viết Dockerfile | Không cần Docker daemon; một đường dựng duy nhất |
| Manifest | YAML thường, namespace `tech-forge` | Đủ cho 3 service; Helm/Kustomize chưa cần |
| Công khai ra ngoài | Chỉ Gateway qua Ingress | Identity đi qua route của Gateway |
| Cổng mỗi pod | 8080 API, 8081 quản trị (probe), 9090 gRPC | Cổng quản trị không đưa ra Service |
| gRPC tới identity | Service headless `identity-service-grpc`, `dns:///...:9090` | Cân bằng round_robin giữa các pod |
| Redis, Postgres | Dịch vụ ngoài/được quản lý; bản thử ở `k8s/dev/` | `kubectl apply -f deployment/k8s/` không đệ quy nên không tự áp dụng `dev/` |

## Thứ tự triển khai

```bash
# 1. Dựng và đẩy image (CI), hoặc ra tệp tar để thử cục bộ
deployment/docker/build-images.sh push
deployment/docker/build-images.sh tar arm64        # ra deployment/docker/out/*.tar
#    docker load -i deployment/docker/out/gateway.tar     (hoặc: kind load image-archive ...)

# 2. Namespace
kubectl apply -f deployment/k8s/00-namespace.yaml

# 3. Khóa ký JWT (khóa riêng không in ra màn hình, tệp mode 600)
node deployment/k8s/tools/gen_jwks.mjs /đường/dẫn/an/toàn/jwks.json
kubectl -n tech-forge create secret generic identity-jwt-keys --from-file=jwks.json=/đường/dẫn/an/toàn/jwks.json

# 4. Các Secret mật khẩu: xem deployment/k8s/examples/secrets.example.yaml (redis, identity-db, order-db, identity-bootstrap)

# 5. (Chỉ để thử) Redis/Postgres trong cụm
kubectl -n tech-forge create configmap postgres-init --from-file=10-init.sh=deployment/docker/postgres-init.sh
kubectl apply -f deployment/k8s/dev/

# 6. Ứng dụng
kubectl apply -f deployment/k8s/
kubectl -n tech-forge rollout status deploy/identity-service deploy/order-service deploy/gateway
```

Trước khi áp dụng, sửa trong `10-config.yaml` (`REDIS_HOST`, `GATEWAY_CORS_ORIGINS`, ...) và `30-ingress.yaml` (host `api.tech-forge.example`, Secret TLS `tech-forge-tls`). Tag image đang là `0.0.1-SNAPSHOT`: ở môi trường thật phải dùng tag không đổi (phiên bản hoặc mã commit).

Sau lần đăng nhập admin đầu tiên, xóa Secret `identity-bootstrap`.

### Bật MFA (mặc định tắt)

```bash
node deployment/k8s/tools/gen_mfa_keys.mjs /đường/dẫn/an/toàn/mfa-keys.json
kubectl -n tech-forge create secret generic identity-mfa-keys --from-file=mfa-keys.json=/đường/dẫn/an/toàn/mfa-keys.json
# rồi đổi IDENTITY_MFA_ENABLED: "true" trong 10-config.yaml
kubectl apply -f deployment/k8s/10-config.yaml && kubectl -n tech-forge rollout restart deploy/identity-service
```

Bật mà thiếu Secret thì identity không khởi động (rollout dừng, bản cũ vẫn chạy). Mất Secret này thì mọi người mất
MFA: sao lưu nó. Cập nhật web và Android trước khi bật (bản cũ không hiểu bước nhập mã).

## Hành vi khi chạy

- Mỗi service 2 bản sao, RollingUpdate `maxSurge 1`, `maxUnavailable 0`; PodDisruptionBudget `minAvailable 1`; HPA 2 đến 6 bản sao ở 70% CPU.
- Probe startup/liveness/readiness gọi `/actuator/health/{liveness,readiness}` ở cổng 8081. Gateway cho phép cổng này không cần JWT (sửa ở `GatewaySecurityConfig`, có test).
- Tắt êm: `preStop` chờ 10 giây để Service gỡ pod, Spring tắt êm tối đa 30 giây, `terminationGracePeriodSeconds` 60.
- Bảo mật pod: PSS `restricted`, chạy user 10001, root filesystem chỉ đọc (ghi tạm vào `/tmp` emptyDir), bỏ mọi capability, không gắn token ServiceAccount.
- NetworkPolicy: chặn hết mặc định, mở DNS, mở đúng từng cặp (ingress-nginx → gateway → identity/order/redis, order → identity qua gRPC, service → Postgres/Redis), Prometheus ở namespace `monitoring` được scrape cổng 8081.

## Rủi ro đã biết

| Rủi ro | Hiện trạng | Việc tiếp theo |
|---|---|---|
| gRPC giữa service chưa mã hóa/xác thực | `IDENTITY_CATALOG_TRUST_REQUEST_BODY=true`; chỉ NetworkPolicy chặn pod lạ | mTLS cho gRPC rồi tắt cờ này |
| NetworkPolicy cần CNI hỗ trợ (Calico, Cilium...) | Cụm không hỗ trợ thì chính sách bị bỏ qua lặng lẽ | Kiểm CNI trước khi tin vào chính sách |
| Egress ra DB/Redis được quản lý | Chính sách hiện chỉ cho tới pod `redis`/`postgres` trong cụm | Thêm rule `ipBlock` hoặc FQDN theo nhà cung cấp |
| Tag `SNAPSHOT` | Chạy được nhưng không truy vết được | Dùng tag phiên bản ở CI |
| notification-service | Chưa có manifest | Làm khi service có logic |

Egress ra DB ngoài (ví dụ, sửa CIDR):

```yaml
egress:
  - to: [{ipBlock: {cidr: 10.20.0.0/16}}]
    ports: [{protocol: TCP, port: 5432}]
```

## Quay lui

```bash
kubectl -n tech-forge rollout undo deploy/gateway          # về bản trước
kubectl -n tech-forge rollout history deploy/gateway
```

Xoay khóa JWT: `gen_jwks.mjs <tệp> --rotate`, cập nhật Secret, `rollout restart deploy/identity-service`; giữ khóa cũ ít nhất 5 phút (tuổi thọ access token).

## Đã kiểm

| Kiểm | Kết quả |
|---|---|
| kubeconform v0.8.0 `-strict`, K8s 1.33 | 22 tài nguyên hợp lệ (+11 ở examples/dev) |
| `node deployment/k8s/tools/check_manifests.mjs` | Qua: probe, nhãn/selector, cổng, Secret, tên biến so với `application.yml`, NetworkPolicy, Ingress chỉ Gateway |
| `npm test` ở `deployment/k8s/tools` | 19 test: manifest thật qua, 18 lỗi cố ý đều bị bắt |
| Jib dựng tar (gateway, arm64) | Thành công; user 10001, cổng 8080/8081/9090 |
| Test gateway | Xanh, gồm test probe cổng quản trị |

## Chưa kiểm được

Rolling update thật, NetworkPolicy có hiệu lực thật, thời gian khởi động và dung lượng tài nguyên (`requests/limits` là ước lượng), Ingress nginx với HTTP/2, kết nối Postgres thật của admin API.
