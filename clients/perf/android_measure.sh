#!/bin/sh
# Đo khởi động nguội và độ giật khi cuộn danh sách của app Android trên máy ảo hoặc máy thật qua adb.
#
#   ./gradlew :app:installRelease   (hoặc installDebug; bản debug chậm hơn bản release, hãy đo bản release)
#   sh clients/perf/android_measure.sh [số lần đo khởi động, mặc định 10]
#
# Cần: một thiết bị adb đang kết nối, đã đăng nhập sẵn trong app (để màn danh sách có dữ liệu để cuộn),
# Gateway và các service đang chạy.
#
# CHƯA CHẠY trên thiết bị thật (máy này không có máy ảo): các lệnh adb dưới đây dùng đúng cú pháp công bố của
# Android, nhưng định dạng đầu ra có thể khác giữa các phiên bản. Nếu số liệu trống, xem lại phần grep.
#
# Ngân sách (docs/thiet-ke-giao-dien.md mục 6): khởi động nguội dưới 1000 ms; cuộn không rớt khung (60 khung/giây).
set -eu

ADB="${ADB:-$HOME/sdk/platform-tools/adb}"
PKG="com.htv.techforge"
RUNS="${1:-10}"

"$ADB" get-state >/dev/null 2>&1 || { echo "Không có thiết bị adb. Chạy: $ADB devices"; exit 2; }

echo "== Khởi động nguội ($RUNS lần) =="
TIMES=""
i=1
while [ "$i" -le "$RUNS" ]; do
  "$ADB" shell am force-stop "$PKG"
  sleep 2
  # TotalTime: từ lúc bắt đầu tới khi activity vẽ xong khung đầu tiên (mili giây)
  T=$("$ADB" shell am start -W -n "$PKG/.MainActivity" | tr -d '\r' | awk -F': ' '/TotalTime/ {print $2}')
  echo "  lần $i: ${T:-?} ms"
  TIMES="$TIMES ${T:-}"
  i=$((i + 1))
done
echo "$TIMES" | tr ' ' '\n' | grep -E '^[0-9]+$' | sort -n | awk '
  { v[NR] = $1 }
  END {
    if (NR == 0) { print "  không đọc được số liệu"; exit 1 }
    p50 = v[int((NR + 1) / 2)]; p95 = v[int(NR * 0.95 + 0.999)]
    printf "  p50 = %d ms, p95 = %d ms, lớn nhất = %d ms (n=%d)\n", p50, p95, v[NR], NR
    exit (p95 > 1000)
  }' && START_OK=1 || START_OK=0

echo "== Độ giật khi cuộn =="
"$ADB" shell am start -n "$PKG/.MainActivity" >/dev/null
sleep 3
"$ADB" shell dumpsys gfxinfo "$PKG" reset >/dev/null
SIZE=$("$ADB" shell wm size | tr -d '\r' | awk -F'[ x]+' '/Physical size/ {print $3, $4}')
W=${SIZE% *}; H=${SIZE#* }
X=$((W / 2)); Y1=$((H * 3 / 4)); Y2=$((H / 4))
n=1
while [ "$n" -le 20 ]; do
  "$ADB" shell input swipe "$X" "$Y1" "$X" "$Y2" 250
  "$ADB" shell input swipe "$X" "$Y2" "$X" "$Y1" 250
  n=$((n + 1))
done
"$ADB" shell dumpsys gfxinfo "$PKG" | tr -d '\r' | grep -E "Total frames rendered|Janky frames|50th percentile|90th percentile|95th percentile|99th percentile"

echo
[ "$START_OK" = 1 ] && echo "Khởi động: trong ngân sách" || echo "Khởi động: VƯỢT NGÂN SÁCH (p95 > 1000 ms)"
echo "Độ giật: so 'Janky frames' và '95th percentile' (16 ms = 60 khung/giây) với ngân sách ở trên."
