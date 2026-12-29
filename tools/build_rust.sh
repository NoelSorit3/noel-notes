#!/bin/sh
# Compila libnoel_core.so para arm64-v8a, armeabi-v7a e x86_64 sem NDK clang:
# rust-lld (host) + bibliotecas stub do sysroot do NDK r27c.
set -eu
export PATH=/root/.cargo/bin:$PATH
cd /work/noel-notes/rust

NDK=/opt/android/ndk-r27c/toolchains/llvm/prebuilt/linux-x86_64
RLD=/root/.rustup/toolchains/stable-aarch64-unknown-linux-musl/lib/rustlib/aarch64-unknown-linux-musl/bin/rust-lld
OUT=/work/noel-notes/android/libs
mkdir -p "$OUT/arm64-v8a" "$OUT/armeabi-v7a" "$OUT/x86_64"

build() {
  triple=$1; abi=$2; libdir=$3; unwind=$4; pagesize=$5
  var=$(printf '%s' "$triple" | tr 'a-z-' 'A-Z_')
  eval "export CARGO_TARGET_${var}_LINKER=\"$RLD\""
  flags="-C linker-flavor=ld.lld -L native=$NDK/sysroot/usr/lib/$libdir/26 -L native=$NDK/lib/clang/18/lib/linux/$unwind -C link-arg=-z -C link-arg=max-page-size=$pagesize"
  eval "export CARGO_TARGET_${var}_RUSTFLAGS=\"$flags\""
  echo "== build $triple"
  cargo build --release --target "$triple" --lib 2>&1 | tail -3
  cp "target/$triple/release/libnoel_core.so" "$OUT/$abi/libnoel_core.so"
  ls -la "$OUT/$abi/libnoel_core.so"
}

build aarch64-linux-android arm64-v8a aarch64-linux-android aarch64 16384
build armv7-linux-androideabi armeabi-v7a arm-linux-androideabi arm 4096
build x86_64-linux-android x86_64 x86_64-linux-android x86_64 4096

echo "OK"
