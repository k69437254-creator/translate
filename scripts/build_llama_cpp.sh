#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="$ROOT/.runtime/llama.cpp"
PREFIX="${HOME}/.local/bin"
MODE="${1:---auto}"

if ! command -v git >/dev/null 2>&1 || ! command -v cmake >/dev/null 2>&1; then
  echo "Install git, cmake and a C/C++ build toolchain first." >&2
  exit 1
fi

CUDA_ARGS=()
if [[ "$MODE" == "--cuda" ]]; then
  CUDA_ARGS+=("-DGGML_CUDA=ON")
elif [[ "$MODE" == "--cpu" ]]; then
  CUDA_ARGS+=("-DGGML_CUDA=OFF")
elif command -v nvcc >/dev/null 2>&1; then
  CUDA_ARGS+=("-DGGML_CUDA=ON")
else
  CUDA_ARGS+=("-DGGML_CUDA=OFF")
  echo "CUDA compiler (nvcc) was not found; building CPU-only runtime." >&2
fi

mkdir -p "$(dirname "$SRC")" "$PREFIX"
if [[ ! -d "$SRC/.git" ]]; then
  git clone --depth 1 https://github.com/ggml-org/llama.cpp.git "$SRC"
else
  git -C "$SRC" pull --ff-only
fi

cmake -S "$SRC" -B "$SRC/build" \
  -DCMAKE_BUILD_TYPE=Release \
  -DGGML_NATIVE=OFF \
  -DLLAMA_CURL=OFF \
  "${CUDA_ARGS[@]}"
cmake --build "$SRC/build" --config Release -j "$(nproc)" --target llama-server
install -m 0755 "$SRC/build/bin/llama-server" "$PREFIX/llama-server"
echo "Installed: $PREFIX/llama-server"
echo "Verify: $PREFIX/llama-server --version"
