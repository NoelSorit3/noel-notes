#!/system/bin/sh
# Build completo do Noel Notes: aapt2 -> javac -> d8 -> zip -> zipalign -> apksigner.
# Roda no host Android (shell comum); usa o toolbox e o android.jar do rootfs Alpine.
set -eu

HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/.." && pwd)
TB=${TB:-/data/user/0/ai.opencode.standalone.shared.v200b3/no_backup/toolbox/2289cd5553ba0c6f}
ROOTFS=${ROOTFS:-$(cd "$TB/.." && pwd)/alpine-3.22}
AJ=${ANDROID_JAR:-$ROOTFS/opt/android/platforms/android-35/android.jar}
BIN=$TB/bin
SRC=$ROOT/android
BUILD=$ROOT/build
LOG=$ROOT/tools/logs
DIST=$ROOT/dist
KSDIR=$ROOT/keystore
KS=$KSDIR/noel-notes.jks
KSALIAS=noelnotes
KSPASS_FILE=$KSDIR/keystore.pass

[ -f "$AJ" ] || { echo "android.jar não encontrado: $AJ" >&2; exit 2; }

step() { printf '\n==> %s\n' "$*"; }
fail() { echo "FALHOU: $*" >&2; exit 1; }

mkdir -p "$LOG" "$DIST"
rm -rf "$BUILD"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$BUILD/apk" "$BUILD/logs"

step "1/8 aapt2 compile"
"$BIN/aapt2" compile --dir "$SRC/res" -o "$BUILD/res.zip" > "$BUILD/logs/aapt2_compile.log" 2>&1 \
  || { cat "$BUILD/logs/aapt2_compile.log"; fail "aapt2 compile"; }

step "2/8 aapt2 link"
"$BIN/aapt2" link -I "$AJ" --manifest "$SRC/AndroidManifest.xml" \
  --java "$BUILD/gen" -o "$BUILD/base.apk" \
  --min-sdk-version 26 --target-sdk-version 35 \
  --version-code 7 --version-name 1.3.1 \
  --auto-add-overlay "$BUILD/res.zip" > "$BUILD/logs/aapt2_link.log" 2>&1 \
  || { cat "$BUILD/logs/aapt2_link.log"; fail "aapt2 link"; }

step "3/8 javac"
find "$SRC/java" "$BUILD/gen" -name '*.java' > "$BUILD/sources.txt"
"$BIN/javac" -encoding UTF-8 -source 8 -target 8 -bootclasspath "$AJ" -Xlint:-options \
  -d "$BUILD/classes" @"$BUILD/sources.txt" > "$BUILD/logs/javac.log" 2>&1 \
  || { cat "$BUILD/logs/javac.log"; fail "javac"; }
grep -c '' "$BUILD/logs/javac.log" >/dev/null 2>&1 && cat "$BUILD/logs/javac.log" || true

step "4/8 d8"
find "$BUILD/classes" -name '*.class' > "$BUILD/classes.txt"
"$BIN/d8" --min-api 26 --lib "$AJ" --output "$BUILD/dex" @"$BUILD/classes.txt" \
  > "$BUILD/logs/d8.log" 2>&1 || { cat "$BUILD/logs/d8.log"; fail "d8"; }
[ -f "$BUILD/dex/classes.dex" ] || fail "classes.dex não gerado"

step "5/8 montar APK base"
cp "$BUILD/base.apk" "$BUILD/unaligned.apk"
(cd "$BUILD/dex" && "$BIN/zip" -q -X "$BUILD/unaligned.apk" classes.dex) || fail "zip classes.dex"
mkdir -p "$BUILD/apk/lib"
cp -R "$SRC/libs/." "$BUILD/apk/lib/"
(cd "$BUILD/apk" && "$BIN/zip" -q -X -0 -r "$BUILD/unaligned.apk" lib) || fail "zip libs"

step "6/8 chave de assinatura"
mkdir -p "$KSDIR"
if [ ! -f "$KS" ]; then
  KS_PASS="noel-$(od -An -N10 -tx1 /dev/urandom | tr -d ' \n')"
  printf '%s' "$KS_PASS" > "$KSPASS_FILE"
  chmod 600 "$KSPASS_FILE"
  "$BIN/keytool" -genkeypair -keystore "$KS" -storetype PKCS12 \
    -storepass "$KS_PASS" -keypass "$KS_PASS" -alias "$KSALIAS" \
    -keyalg RSA -keysize 3072 -validity 10000 \
    -dname "CN=Noel Notes, OU=Noel, O=Noel, L=, ST=, C=BR" \
    > "$BUILD/logs/keytool.log" 2>&1 || { cat "$BUILD/logs/keytool.log"; fail "keytool"; }
  echo "keystore nova criada em $KS"
fi
KS_PASS=$(cat "$KSPASS_FILE")

step "7/8 zipalign (-P 16)"
"$BIN/zipalign" -f -P 16 -v 4 "$BUILD/unaligned.apk" "$BUILD/aligned.apk" > "$BUILD/logs/zipalign.log" 2>&1 \
  || { cat "$BUILD/logs/zipalign.log"; fail "zipalign"; }

step "8/8 apksigner"
"$BIN/apksigner" sign --ks "$KS" --ks-key-alias "$KSALIAS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --min-sdk-version 26 \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled false \
  --out "$DIST/NoelNotes.apk" "$BUILD/aligned.apk" > "$BUILD/logs/apksigner.log" 2>&1 \
  || { cat "$BUILD/logs/apksigner.log"; fail "apksigner sign"; }

step "verificação"
"$BIN/apksigner" verify --verbose --print-certs "$DIST/NoelNotes.apk" > "$LOG/apksigner_verify.log" 2>&1 \
  || { cat "$LOG/apksigner_verify.log"; fail "apksigner verify"; }
"$BIN/aapt2" dump badging "$DIST/NoelNotes.apk" > "$LOG/badging.txt" 2>&1 || fail "aapt2 dump badging"
"$BIN/zipalign" -c -P 16 4 "$DIST/NoelNotes.apk" > "$LOG/zipalign_check.log" 2>&1 \
  || { cat "$LOG/zipalign_check.log"; fail "zipalign check"; }

cp "$BUILD/logs/javac.log" "$LOG/javac.log"
ls -l "$DIST/NoelNotes.apk"
echo "OK: $DIST/NoelNotes.apk"
