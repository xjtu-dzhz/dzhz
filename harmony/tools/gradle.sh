#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
args=(
    -Dorg.gradle.internal.http.connectionTimeout=120000
    -Dorg.gradle.internal.http.socketTimeout=120000
)
if [[ -n ${CPF_KOTLIN_NATIVE_HOME:-} ]]; then
    args+=("-Pkotlin.native.home=$CPF_KOTLIN_NATIVE_HOME")
fi
exec ./gradlew -p harmony "${args[@]}" "$@"
