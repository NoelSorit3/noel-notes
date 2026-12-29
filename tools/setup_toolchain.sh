#!/bin/sh
# Setup do toolchain dentro do Alpine chroot (host aarch64-musl).
# Roda uma vez; idempotente.
set -u
mkdir -p /opt/android /root/dl /work/noel-notes/tools/logs
LOG=/work/noel-notes/tools/logs/setup.log
: > "$LOG"
say() { echo "[$(date +%H:%M:%S)] $*" | tee -a "$LOG"; }

# DNS (o chroot nasce sem resolv.conf)
printf 'nameserver 8.8.8.8\nnameserver 1.1.1.1\n' > /etc/resolv.conf

# --- Rust ---
if [ ! -x /root/.cargo/bin/rustc ]; then
  say "baixando rustup-init"
  wget -q -T 60 -O /root/dl/rustup-init https://static.rust-lang.org/rustup/dist/aarch64-unknown-linux-musl/rustup-init || { say "FALHA rustup-init download"; exit 1; }
  chmod +x /root/dl/rustup-init
  say "instalando rustup"
  /root/dl/rustup-init -y --profile minimal --default-toolchain stable --no-modify-path >> "$LOG" 2>&1 || { say "FALHA rustup-init"; exit 1; }
fi
export PATH=/root/.cargo/bin:$PATH
say "rustc: $(rustc --version 2>&1)"
for t in aarch64-linux-android armv7-linux-androideabi x86_64-linux-android; do
  if ! rustup target list --installed | grep -qx "$t"; then
    say "adicionando target $t"
    rustup target add "$t" >> "$LOG" 2>&1 || { say "FALHA target $t"; exit 1; }
  fi
done
say "targets: $(rustup target list --installed | tr '\n' ' ')"

# --- Android platform jar ---
if [ ! -f /opt/android/platforms/android-35/android.jar ]; then
  say "baixando platform-35"
  wget -q -T 120 -O /root/dl/platform-35.zip https://dl.google.com/android/repository/platform-35_r02.zip || { say "FALHA platform download"; exit 1; }
  mkdir -p /opt/android/platforms
  unzip -q -o /root/dl/platform-35.zip -d /opt/android/platforms || { say "FALHA platform unzip"; exit 1; }
  say "platform: $(ls /opt/android/platforms) jar=$(ls -la /opt/android/platforms/android-35/android.jar 2>&1)"
fi

# --- NDK ---
if [ ! -d /opt/android/ndk-r27c ]; then
  say "baixando NDK r27c (~630MB)"
  wget -q -T 600 -O /root/dl/ndk.zip https://dl.google.com/android/repository/android-ndk-r27c-linux.zip || { say "FALHA ndk download"; exit 1; }
  say "extraindo NDK"
  unzip -q -o /root/dl/ndk.zip -d /opt/android || { say "FALHA ndk unzip"; exit 1; }
  mv /opt/android/android-ndk-r27c /opt/android/ndk-r27c || exit 1
  rm -f /root/dl/ndk.zip /root/dl/platform-35.zip /root/dl/rustup-init
fi
say "NDK clang: $(/opt/android/ndk-r27c/toolchains/llvm/prebuilt/linux-x86_64/bin/clang --version 2>&1 | head -1)"
say "SETUP OK"
