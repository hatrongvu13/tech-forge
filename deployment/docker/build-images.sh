#!/usr/bin/env bash
# Dựng image bằng Jib (không cần Docker daemon để dựng).
#
#   deployment/docker/build-images.sh tar  [arch]   # ghi image ra tệp .tar trong deployment/docker/out/ (mặc định: arm64)
#   deployment/docker/build-images.sh push          # đẩy lên registry (amd64 + arm64), cần đăng nhập registry trước
#
# Nạp tệp tar vào máy chạy thử (chạy tay):
#   docker load -i deployment/docker/out/gateway.tar
#   kind load image-archive deployment/docker/out/gateway.tar
#
# Biến: MVN (mặc định "mvn"), SERVICES (mặc định "gateway identity-service order-service"), DRY_RUN=1 chỉ in lệnh.
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
out="$root/deployment/docker/out"
mvn_bin="${MVN:-mvn}"
services="${SERVICES:-gateway identity-service order-service}"
mode="${1:-}"
arch="${2:-arm64}"

case "$mode" in
	tar) goal=buildTar ;;
	push) goal=build ;;
	*) sed -n '2,11p' "$0" | sed 's/^# \{0,1\}//'; exit 2 ;;
esac
case "$arch" in amd64 | arm64) ;; *) echo "arch phải là amd64 hoặc arm64" >&2; exit 2 ;; esac

run() {
	if [ "${DRY_RUN:-0}" = 1 ]; then printf '%q ' "$@"; printf '\n'; else "$@"; fi
}

module_of() { if [ "$1" = gateway ]; then echo apps/gateway; else echo "services/$1"; fi; }
jib="com.google.cloud.tools:jib-maven-plugin:$(sed -n 's|.*<jib.version>\(.*\)</jib.version>.*|\1|p' "$root/platform/parent/pom.xml" | head -1)"

[ "$mode" = tar ] && mkdir -p "$out"
cd "$root"
for svc in $services; do
	# Jib trong reactor cần -Djib.containerize=:<artifactId>, nếu không nó dựng mọi module có plugin.
	args=($mvn_bin -B -pl "$(module_of "$svc")" -am -DskipTests "-Djib.containerize=:$svc" package "$jib:$goal")
	if [ "$mode" = tar ]; then
		# Tar chỉ chứa được một kiến trúc.
		args+=("-Djib.from.platforms=linux/$arch" "-Djib.outputPaths.tar=$out/$svc.tar")
	fi
	echo "==> $svc ($mode)"
	run "${args[@]}"
done
