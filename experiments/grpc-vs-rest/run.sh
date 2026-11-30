#!/bin/sh
# Chạy thí nghiệm U4 (REST so với gRPC). Từ thư mục gốc repo:  sh experiments/grpc-vs-rest/run.sh [--quick] [--orders N]
# Cần Maven (mvn trong PATH) và JDK 17+. Không cần Docker hay backend.
set -eu
cd "$(dirname "$0")/../.."
mvn -o -q -Pperf -pl experiments/grpc-vs-rest -am -DskipTests compile
CP_FILE="${KIROCREW_SCRATCH:-${TMPDIR:-/tmp}}/u4-classpath.txt"
mvn -o -q -Pperf -pl experiments/grpc-vs-rest dependency:build-classpath -Dmdep.outputFile="$CP_FILE"
exec java -cp "experiments/grpc-vs-rest/target/classes:$(cat "$CP_FILE")" com.htv.experiments.Main "$@"
