#!/usr/bin/env bash
set -euo pipefail

# OpenAI Secure MCP Tunnel runtime pinned to the upstream v0.0.22 source commit.
readonly TUNNEL_CLIENT_VERSION="v0.0.22"
readonly TUNNEL_CLIENT_COMMIT="a6b1820911559da47f763c0b5e3651eb63702288"
readonly REQUIRED_GO_VERSION="go1.27.5"
readonly REQUIRED_NDK_VERSION="30.0.16248370"

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUTPUT_DIR="${1:-${ROOT_DIR}/app/src/main/jniLibs}"
WORK_DIR="$(mktemp -d "${TMPDIR:-/tmp}/openai-tunnel-client-android.XXXXXX")"
trap 'rm -rf "${WORK_DIR}"' EXIT

if ! command -v go >/dev/null 2>&1; then
    echo "Go ${REQUIRED_GO_VERSION} is required to build OpenAI tunnel-client." >&2
    exit 1
fi

actual_go_version="$(go env GOVERSION)"
if [[ "${actual_go_version}" != "${REQUIRED_GO_VERSION}" ]]; then
    echo "Expected ${REQUIRED_GO_VERSION}, found ${actual_go_version}." >&2
    exit 1
fi

ndk_home="${ANDROID_NDK_HOME:-}"
if [[ -z "${ndk_home}" && -n "${ANDROID_HOME:-}" ]]; then
    ndk_home="${ANDROID_HOME}/ndk/${REQUIRED_NDK_VERSION}"
fi
if [[ -z "${ndk_home}" || ! -d "${ndk_home}" ]]; then
    echo "Set ANDROID_NDK_HOME to Android NDK ${REQUIRED_NDK_VERSION}." >&2
    exit 1
fi

ndk_bin="${ndk_home}/toolchains/llvm/prebuilt/linux-x86_64/bin"
arm64_clang="${ndk_bin}/aarch64-linux-android33-clang"
x86_64_clang="${ndk_bin}/x86_64-linux-android33-clang"
for compiler in "${arm64_clang}" "${x86_64_clang}"; do
    if [[ ! -x "${compiler}" ]]; then
        echo "Android NDK compiler not found: ${compiler}" >&2
        exit 1
    fi
done

source_archive="${WORK_DIR}/tunnel-client.tar.gz"
source_dir="${WORK_DIR}/source"
mkdir -p "${source_dir}"
curl --fail --location --silent --show-error \
    "https://codeload.github.com/openai/tunnel-client/tar.gz/${TUNNEL_CLIENT_COMMIT}" \
    --output "${source_archive}"
tar -xzf "${source_archive}" --strip-components=1 -C "${source_dir}"

mkdir -p "${OUTPUT_DIR}/arm64-v8a" "${OUTPUT_DIR}/x86_64"

(
    cd "${source_dir}"
    # Android has no /etc/resolv.conf. A CGO-disabled Go build can try [::1]:53
    # instead of using Android's system resolver. Use the NDK on both ABIs.
    GOOS=android GOARCH=arm64 CGO_ENABLED=1 CC="${arm64_clang}" go build -trimpath -buildvcs=false -ldflags="-s -w" -o "${OUTPUT_DIR}/arm64-v8a/libtunnel_client.so" ./cmd/client
    GOOS=android GOARCH=amd64 CGO_ENABLED=1 CC="${x86_64_clang}" go build -trimpath -buildvcs=false -ldflags="-s -w" -o "${OUTPUT_DIR}/x86_64/libtunnel_client.so" ./cmd/client
)

for binary in \
    "${OUTPUT_DIR}/arm64-v8a/libtunnel_client.so" \
    "${OUTPUT_DIR}/x86_64/libtunnel_client.so"; do
    chmod 0755 "${binary}"
    file "${binary}"
    readelf -h "${binary}"
    build_info="$(go version -m "${binary}")"
    printf '%s\n' "${build_info}"
    if ! grep -q 'CGO_ENABLED=1' <<<"${build_info}"; then
        echo "Android tunnel-client must be built with CGO_ENABLED=1: ${binary}" >&2
        exit 1
    fi
done

echo "Built OpenAI tunnel-client ${TUNNEL_CLIENT_VERSION} (${TUNNEL_CLIENT_COMMIT}) for Android arm64 and x86_64."
