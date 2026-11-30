#!/usr/bin/env bash
# Builds and tests native/tubik-dsp on the host (ASan+UBSan parity tests + zero-alloc check)
# and cross-compiles for Android NDK arm64-v8a.
# Usage: ./tools/quality/kotlin-android/native-dsp-check.sh [--host-only]
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=lib.sh
source "${SCRIPT_DIR}/lib.sh"
REPO_ROOT="$(quality_repo_root)"
DSP_DIR="${REPO_ROOT}/native/tubik-dsp"

host_only=0
for arg in "$@"; do
	case "${arg}" in
		--host-only) host_only=1 ;;
		*) echo "usage: $0 [--host-only]" >&2; exit 2 ;;
	esac
done

sdk_dir="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "${sdk_dir}" && -f "${REPO_ROOT}/local.properties" ]]; then
	sdk_dir="$(sed -n 's/^sdk\.dir=//p' "${REPO_ROOT}/local.properties" | head -1)"
fi

cmake_ver="$(sed -n 's/^[[:space:]]*version = "\(.*\)"/\1/p' "${REPO_ROOT}/app/build.gradle.kts" | head -1)"
ndk_version="$(sed -n 's/^[[:space:]]*ndkVersion = "\(.*\)"/\1/p' "${REPO_ROOT}/app/build.gradle.kts" | head -1)"
ort_version="$(sed -n 's/^onnxruntime = "\(.*\)"/\1/p' "${REPO_ROOT}/gradle/libs.versions.toml" | head -1)"

cmake_bin="$(command -v cmake || true)"
ctest_bin="$(command -v ctest || true)"
ninja_bin="$(command -v ninja || true)"
if [[ -z "${cmake_bin}" && -n "${sdk_dir}" && -x "${sdk_dir}/cmake/${cmake_ver}/bin/cmake" ]]; then
	cmake_bin="${sdk_dir}/cmake/${cmake_ver}/bin/cmake"
	ctest_bin="${sdk_dir}/cmake/${cmake_ver}/bin/ctest"
	if [[ -x "${sdk_dir}/cmake/${cmake_ver}/bin/ninja" ]]; then
		ninja_bin="${sdk_dir}/cmake/${cmake_ver}/bin/ninja"
	fi
fi
if [[ -z "${cmake_bin}" || ! -x "${cmake_bin}" ]]; then
	echo "native-dsp: cmake not found on PATH or ${sdk_dir}/cmake/${cmake_ver}/bin" >&2
	exit 1
fi
if [[ -z "${ctest_bin}" || ! -x "${ctest_bin}" ]]; then
	ctest_bin="$(dirname "${cmake_bin}")/ctest"
fi

gen_args=()
if [[ -n "${ninja_bin}" && -x "${ninja_bin}" ]]; then
	gen_args=(-G Ninja "-DCMAKE_MAKE_PROGRAM=${ninja_bin}")
fi

gradle_home="${GRADLE_USER_HOME:-${HOME}/.gradle}"
find_ort_artifact() {
	local pattern="$1"
	find "${gradle_home}/caches/modules-2/files-2.1/com.microsoft.onnxruntime" \
		-name "${pattern}" 2>/dev/null | head -1
}

ort_aar="$(find_ort_artifact "onnxruntime-android-${ort_version}.aar")"
ort_jar="$(find_ort_artifact "onnxruntime-${ort_version}.jar")"
if [[ -z "${ort_aar}" || -z "${ort_jar}" ]]; then
	echo "native-dsp: resolving ONNX Runtime ${ort_version} artifacts via Gradle"
	quality_gradle -q :app:dependencies --configuration debugUnitTestRuntimeClasspath >/dev/null
	ort_aar="$(find_ort_artifact "onnxruntime-android-${ort_version}.aar")"
	ort_jar="$(find_ort_artifact "onnxruntime-${ort_version}.jar")"
fi
if [[ -z "${ort_aar}" || -z "${ort_jar}" ]]; then
	echo "native-dsp: missing onnxruntime ${ort_version} artifacts in ${gradle_home}" >&2
	exit 1
fi

# Locally the build trees persist so unchanged objects are reused; every test still runs. Any
# change to an input CMake does not track (this script, tools, artifacts, flags) gets a new tree.
# CI always builds from scratch.
if quality_is_ci; then
	work="$(mktemp -d)"
	trap 'rm -rf "${work}"' EXIT
else
	work_key="$(
		{
			cat "${BASH_SOURCE[0]}"
			echo "${ort_aar} ${ort_jar} ${cmake_bin} ${ninja_bin} ${ndk_version} ${ANDROID_NDK_HOME:-}"
			echo "${DSP_DIR} ${sdk_dir} ${CC:-} ${CXX:-} ${CFLAGS:-} ${CXXFLAGS:-} ${LDFLAGS:-}"
			"${cmake_bin}" --version
			"${CC:-cc}" --version 2>/dev/null || true
			"${CXX:-c++}" --version 2>/dev/null || true
		} | python3 -c 'import hashlib, sys; print(hashlib.sha256(sys.stdin.buffer.read()).hexdigest()[:16])'
	)"
	work_root="${REPO_ROOT}/build/native-dsp-check"
	work="${work_root}/${work_key}"
	mkdir -p "${work}"
	if command -v flock >/dev/null; then
		exec 9>"${work_root}/.lock"
		flock 9
	fi
	find "${work_root}" -mindepth 1 -maxdepth 1 -type d ! -name "${work_key}" -exec rm -rf {} +
	# Never run a binary this invocation did not link, e.g. one whose target was removed.
	for tree in "${work}"/build-*; do
		if [[ -d "${tree}" ]]; then
			find "${tree}" -maxdepth 1 -type f -perm -u+x -delete
		fi
	done
fi

ort_inc="${work}/ort/include"
ort_host_lib_dir="${work}/ort/host"
ort_arm64_lib_dir="${work}/ort/arm64-v8a"
mkdir -p "${ort_inc}" "${ort_host_lib_dir}" "${ort_arm64_lib_dir}"

python3 - "${ort_aar}" "${ort_jar}" "${ort_inc}" "${ort_host_lib_dir}" "${ort_arm64_lib_dir}" "$(uname -s)" "$(uname -m)" <<'PY'
import pathlib, sys, zipfile

aar_path, jar_path, inc_dir, host_dir, arm64_dir, sys_name, arch = sys.argv[1:]

def write_if_changed(path, data):
    # Keeps the timestamp of identical files so persistent build trees stay up to date.
    if not path.exists() or path.read_bytes() != data:
        path.write_bytes(data)


with zipfile.ZipFile(aar_path) as zf:
    for name in zf.namelist():
        if name.startswith("headers/") and not name.endswith("/"):
            out = pathlib.Path(inc_dir) / pathlib.Path(name).name
            write_if_changed(out, zf.read(name))
        elif name == "jni/arm64-v8a/libonnxruntime.so":
            write_if_changed(pathlib.Path(arm64_dir) / "libonnxruntime.so", zf.read(name))

if sys_name == "Linux":
    plat = "linux-aarch64" if arch in ("aarch64", "arm64") else "linux-x64"
    lib_name = "libonnxruntime.so"
elif sys_name == "Darwin":
    plat = "osx-aarch64" if arch in ("arm64", "aarch64") else "osx-x86_64"
    lib_name = "libonnxruntime.dylib"
else:
    raise SystemExit(f"Unsupported host OS: {sys_name}")

target = f"ai/onnxruntime/native/{plat}/{lib_name}"
with zipfile.ZipFile(jar_path) as zf:
    if target not in zf.namelist():
        raise SystemExit(f"Missing {target} in {jar_path}")
    write_if_changed(pathlib.Path(host_dir) / lib_name, zf.read(target))
PY

host_lib="$(find "${ort_host_lib_dir}" -maxdepth 1 -type f | head -1)"
if [[ "$(uname -s)" == "Linux" ]]; then
	ln -sf "$(basename "${host_lib}")" "${ort_host_lib_dir}/libonnxruntime.so.1"
	export LD_LIBRARY_PATH="${ort_host_lib_dir}${LD_LIBRARY_PATH:+:${LD_LIBRARY_PATH}}"
elif [[ "$(uname -s)" == "Darwin" ]]; then
	export DYLD_LIBRARY_PATH="${ort_host_lib_dir}${DYLD_LIBRARY_PATH:+:${DYLD_LIBRARY_PATH}}"
fi

echo "native-dsp: [1/3] host ASan + UBSan build & parity tests"
"${cmake_bin}" -S "${DSP_DIR}" -B "${work}/build-asan" "${gen_args[@]}" \
	-DCMAKE_BUILD_TYPE=RelWithDebInfo \
	-DTUBIK_DSP_ENABLE_SANITIZERS=ON \
	-DTUBIK_DSP_BUILD_TESTS=ON \
	"-DTUBIK_DSP_ORT_INCLUDE_DIR=${ort_inc}" \
	"-DTUBIK_DSP_ORT_LIBRARY=${host_lib}"
"${cmake_bin}" --build "${work}/build-asan" --parallel
"${ctest_bin}" --test-dir "${work}/build-asan" --output-on-failure

echo "native-dsp: [2/3] host zero-alloc build & verification"
"${cmake_bin}" -S "${DSP_DIR}" -B "${work}/build-zero" "${gen_args[@]}" \
	-DCMAKE_BUILD_TYPE=Release \
	-DTUBIK_DSP_ENABLE_SANITIZERS=OFF \
	-DTUBIK_DSP_BUILD_ZERO_ALLOC_TEST=ON \
	"-DTUBIK_DSP_ORT_INCLUDE_DIR=${ort_inc}" \
	"-DTUBIK_DSP_ORT_LIBRARY=${host_lib}"
"${cmake_bin}" --build "${work}/build-zero" --parallel
"${work}/build-zero/tubik_dsp_zero_alloc_test" "${REPO_ROOT}/app/src/main/assets"

if ((host_only)); then
	echo "native-dsp: ok (host-only)"
	exit 0
fi

ndk="${ANDROID_NDK_HOME:-${sdk_dir}/ndk/${ndk_version}}"
if [[ ! -d "${ndk}" ]] && quality_is_ci; then
	sdkmanager="$(command -v sdkmanager || true)"
	if [[ -n "${sdkmanager}" ]]; then
		echo "native-dsp: installing NDK ${ndk_version}"
		"${sdkmanager}" --install "ndk;${ndk_version}" >/dev/null
	fi
fi
toolchain="${ndk}/build/cmake/android.toolchain.cmake"
if [[ ! -f "${toolchain}" ]]; then
	echo "native-dsp: NDK ${ndk_version} toolchain not found at ${toolchain}" >&2
	exit 1
fi

echo "native-dsp: [3/3] Android NDK arm64-v8a cross-compile"
"${cmake_bin}" -S "${DSP_DIR}" -B "${work}/build-arm64" "${gen_args[@]}" \
	"-DCMAKE_TOOLCHAIN_FILE=${toolchain}" \
	-DANDROID_ABI=arm64-v8a \
	-DANDROID_PLATFORM=android-26 \
	-DCMAKE_BUILD_TYPE=Release \
	-DTUBIK_DSP_BUILD_TESTS=OFF \
	"-DTUBIK_DSP_ORT_INCLUDE_DIR=${ort_inc}" \
	"-DTUBIK_DSP_ORT_LIBRARY=${ort_arm64_lib_dir}/libonnxruntime.so"
"${cmake_bin}" --build "${work}/build-arm64" --parallel

echo "native-dsp: ok"
