#!/usr/bin/env bash
# Build 100% Native Android Universal Root APK for OnePPS (zero WebView, zero Gradle, zero AndroidX)
# Package: io.github.qimaoww.onepps
#
# Usage:
#   ./apk/build_apk.sh                      # Auto: release if signing config found, else debug
#   ./apk/build_apk.sh --build-type release # Strict release signing (env vars or apk/signing.properties)
#   ./apk/build_apk.sh --build-type debug   # Local/CI debug RSA-4096 v2+v3 signing
set -euo pipefail

BUILD_TYPE="${ONEPPS_BUILD_TYPE:-auto}"
while [ "$#" -gt 0 ]; do
  case "$1" in
    --build-type)
      BUILD_TYPE="${2:-}"
      shift 2
      ;;
    --build-type=*)
      BUILD_TYPE="${1#*=}"
      shift
      ;;
    -h|--help)
      sed -n '2,9p' "$0" | sed 's/^# \{0,1\}//'
      exit 0
      ;;
    *)
      echo "Unknown argument: $1" >&2
      exit 2
      ;;
  esac
done

case "$BUILD_TYPE" in
  auto|release|debug) ;;
  *) echo "Invalid --build-type: $BUILD_TYPE (expected auto|release|debug)" >&2; exit 2 ;;
esac

APK_DIR="$(cd "$(dirname "$0")" && pwd)"
REPO_DIR="$(cd "$APK_DIR/.." && pwd)"
PAYLOAD_SRC="$REPO_DIR/payload"
DIST_DIR="$REPO_DIR/dist"
MANIFEST_PATH="$APK_DIR/AndroidManifest.xml"
SIGNING_PROPS="$APK_DIR/signing.properties"

read_prop() {
  local file="$1" key="$2"
  [ -f "$file" ] || return 0
  awk -F= -v k="$key" '
    /^[[:space:]]*#/ || /^[[:space:]]*$/ { next }
    {
      gsub(/^[[:space:]]+|[[:space:]]+$/, "", $1)
      if ($1 == k) {
        val = substr($0, index($0, "=") + 1)
        gsub(/^[[:space:]]+|[[:space:]]+$|\r$/, "", val)
        print val
        exit
      }
    }
  ' "$file"
}

sha256_file() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$1" | awk '{print tolower($1)}'
  else
    shasum -a 256 "$1" | awk '{print tolower($1)}'
  fi
}

PKG_NAME="$(sed -n 's/.*package="\([^"]*\)".*/\1/p' "$MANIFEST_PATH" | head -n 1)"
VER_NAME="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' "$MANIFEST_PATH" | head -n 1)"
VER_CODE="$(sed -n 's/.*android:versionCode="\([^"]*\)".*/\1/p' "$MANIFEST_PATH" | head -n 1)"
: "${VER_NAME:=1.0.0}"
echo "Package: $PKG_NAME  Version: $VER_NAME ($VER_CODE)"

# Resolve signing config (Env Vars > apk/signing.properties > Debug fallback)
REL_KEYSTORE="${ONEPPS_KEYSTORE:-$(read_prop "$SIGNING_PROPS" keystore)}"
REL_ALIAS="${ONEPPS_KEY_ALIAS:-$(read_prop "$SIGNING_PROPS" keyAlias)}"
REL_STORE_PASS="${ONEPPS_STORE_PASS:-$(read_prop "$SIGNING_PROPS" storePass)}"
REL_KEY_PASS="${ONEPPS_KEY_PASS:-$(read_prop "$SIGNING_PROPS" keyPass)}"
[ -n "$REL_KEY_PASS" ] || REL_KEY_PASS="$REL_STORE_PASS"

HAS_RELEASE=0
if [ -n "$REL_KEYSTORE" ] && [ -n "$REL_ALIAS" ] && [ -n "$REL_STORE_PASS" ] && [ -f "$REL_KEYSTORE" ]; then
  HAS_RELEASE=1
fi

if [ "$BUILD_TYPE" = "auto" ]; then
  if [ "$HAS_RELEASE" = "1" ]; then
    EFFECTIVE_TYPE="release"
  else
    EFFECTIVE_TYPE="debug"
  fi
else
  EFFECTIVE_TYPE="$BUILD_TYPE"
fi

STAGE="$(mktemp -d "${TMPDIR:-/tmp}/onepps_apk_build.XXXXXX")"
trap 'rm -rf "$STAGE"' EXIT

if [ "$EFFECTIVE_TYPE" = "release" ]; then
  if [ "$HAS_RELEASE" != "1" ]; then
    echo "Release signing config missing! Provide ONEPPS_KEYSTORE / ONEPPS_KEY_ALIAS / ONEPPS_STORE_PASS (or apk/signing.properties)." >&2
    exit 1
  fi
  KEYSTORE="$REL_KEYSTORE"
  KEY_ALIAS="$REL_ALIAS"
  STORE_PASS="$REL_STORE_PASS"
  KEY_PASS="$REL_KEY_PASS"
  echo "Signing mode: RELEASE ($KEYSTORE, alias=$KEY_ALIAS)"
else
  KEYSTORE_DIR="${XDG_CACHE_HOME:-$HOME/.cache}/OnePPS"
  mkdir -p "$KEYSTORE_DIR"
  KEYSTORE="$KEYSTORE_DIR/onepps-debug.jks"
  KEY_ALIAS="onepps-debug"
  STORE_PASS="androiddebug"
  KEY_PASS="androiddebug"
  echo "Signing mode: DEBUG ($KEYSTORE)"
fi

# Resolve Android SDK tools
SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
BUILD_TOOLS=""
if [ -d "$SDK_DIR/build-tools/34.0.0" ]; then
  BUILD_TOOLS="$SDK_DIR/build-tools/34.0.0"
elif [ -d "$SDK_DIR/build-tools" ]; then
  BUILD_TOOLS="$(find "$SDK_DIR/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
fi

ANDROID_JAR=""
if [ -f "$SDK_DIR/platforms/android-34/android.jar" ]; then
  ANDROID_JAR="$SDK_DIR/platforms/android-34/android.jar"
elif [ -d "$SDK_DIR/platforms" ]; then
  ANDROID_JAR="$(find "$SDK_DIR/platforms" -mindepth 2 -maxdepth 2 -name android.jar | sort -V | tail -n 1)"
fi

AAPT2="$BUILD_TOOLS/aapt2"
D8="$BUILD_TOOLS/d8"
ZIPALIGN="$BUILD_TOOLS/zipalign"
APKSIGNER="$BUILD_TOOLS/apksigner"

for tool in "$AAPT2" "$D8" "$ZIPALIGN" "$APKSIGNER" "$ANDROID_JAR"; do
  if [ ! -e "$tool" ]; then
    echo "Missing Android SDK tool: $tool (SDK_DIR=$SDK_DIR)" >&2
    exit 1
  fi
done
for cmd in javac jar keytool; do
  if ! command -v "$cmd" >/dev/null 2>&1; then
    echo "Missing JDK tool in PATH: $cmd" >&2
    exit 1
  fi
done
echo "Using SDK: $SDK_DIR (build-tools: $(basename "$BUILD_TOOLS"), platform: $(basename "$(dirname "$ANDROID_JAR")"))"

mkdir -p "$STAGE/assets/payload" "$STAGE/res" "$STAGE/src" "$STAGE/gen" "$STAGE/classes" "$STAGE/dex" "$DIST_DIR"

# Stage manifest, res, and java sources
cp "$MANIFEST_PATH" "$STAGE/AndroidManifest.xml"
cp -R "$APK_DIR/res/." "$STAGE/res/"
cp -R "$APK_DIR/src/." "$STAGE/src/"

# Stage universal payload (strict LF enforcement on text scripts/tables; binary .ko copied verbatim)
while IFS= read -r -d '' pf; do
  rel="${pf#"$PAYLOAD_SRC/"}"
  dst="$STAGE/assets/payload/$rel"
  mkdir -p "$(dirname "$dst")"
  case "$pf" in
    *.sh|*.tsv|*.sha256)
      sed 's/\r$//' "$pf" > "$dst"
      if LC_ALL=C grep -q $'\r' "$dst"; then
        echo "Unexpected CR character in $pf" >&2
        exit 1
      fi
      ;;
    *)
      cp "$pf" "$dst"
      ;;
  esac
done < <(find "$PAYLOAD_SRC" -type f -print0)

# Syntax-check all staged shell scripts
while IFS= read -r -d '' shf; do
  sh -n "$shf"
done < <(find "$STAGE/assets/payload" -type f -name '*.sh' -print0)
echo "Verified shell syntax for all bundled payload scripts."

# Strict SHA-256 verification of all bundled device kernel payloads
PJX_CTL="$STAGE/assets/payload/devices/pjx110/pjx110_ctl.sh"
PJX_KO="$STAGE/assets/payload/devices/pjx110/pjx110_pps_runtime.ko"
PJX_PROF="$STAGE/assets/payload/devices/pjx110/zeroflash_profiles.tsv"

EXP_PJX_KO="$(sed -n 's/^ZF_EXPECTED_KO_SHA="\([0-9a-f]\{64\}\)"$/\1/p' "$PJX_CTL" | head -n 1)"
EXP_PJX_PROF="$(sed -n 's/^ZF_EXPECTED_PROFILES_SHA="\([0-9a-f]\{64\}\)"$/\1/p' "$PJX_CTL" | head -n 1)"
ACT_PJX_KO="$(sha256_file "$PJX_KO")"
ACT_PJX_PROF="$(sha256_file "$PJX_PROF")"

if [ -z "$EXP_PJX_KO" ] || [ "$ACT_PJX_KO" != "$EXP_PJX_KO" ]; then
  echo "PJX110 pjx110_pps_runtime.ko SHA-256 mismatch: actual=$ACT_PJX_KO expected=$EXP_PJX_KO" >&2
  exit 1
fi
if [ -z "$EXP_PJX_PROF" ] || [ "$ACT_PJX_PROF" != "$EXP_PJX_PROF" ]; then
  echo "PJX110 zeroflash_profiles.tsv SHA-256 mismatch: actual=$ACT_PJX_PROF expected=$EXP_PJX_PROF" >&2
  exit 1
fi
if ! grep -Fq "$ACT_PJX_KO" "$APK_DIR/build_apk.ps1" || ! grep -Fq "$ACT_PJX_PROF" "$APK_DIR/build_apk.ps1"; then
  echo "apk/build_apk.ps1 PJX110 SHA-256 constants are out of sync with payload!" >&2
  exit 1
fi

OPD_SHA_FILE="$STAGE/assets/payload/devices/opd2407/ko.sha256"
OPD_COUNT=0
while read -r exp_sha kver _rest || [ -n "${exp_sha:-}" ]; do
  [ -n "${exp_sha:-}" ] || continue
  ko_file="$STAGE/assets/payload/devices/opd2407/ko/$kver/opd2407_pps_cpa.ko"
  if [ ! -f "$ko_file" ]; then
    echo "Missing OPD2407 KO for $kver: $ko_file" >&2
    exit 1
  fi
  act_sha="$(sha256_file "$ko_file")"
  exp_low="$(printf '%s' "$exp_sha" | tr '[:upper:]' '[:lower:]')"
  if [ "$act_sha" != "$exp_low" ]; then
    echo "OPD2407 KO SHA-256 mismatch for $kver: actual=$act_sha expected=$exp_low" >&2
    exit 1
  fi
  OPD_COUNT=$((OPD_COUNT + 1))
done < "$OPD_SHA_FILE"
if [ "$OPD_COUNT" -lt 1 ]; then
  echo "No OPD2407 kernel modules verified!" >&2
  exit 1
fi

BU_LIB="$STAGE/assets/payload/lib/batt_unlock.sh"
BU_KO="$STAGE/assets/payload/common/oplus_batt_unlock.ko"
EXP_BU_KO="$(sed -n 's/^BU_EXPECTED_KO_SHA="\([0-9a-f]\{64\}\)"$/\1/p' "$BU_LIB" | head -n 1)"
ACT_BU_KO="$(sha256_file "$BU_KO")"
if [ -z "$EXP_BU_KO" ] || [ "$ACT_BU_KO" != "$EXP_BU_KO" ]; then
  echo "Common oplus_batt_unlock.ko SHA-256 mismatch: actual=$ACT_BU_KO expected=$EXP_BU_KO" >&2
  exit 1
fi
if ! grep -Fq "$ACT_BU_KO" "$APK_DIR/build_apk.ps1"; then
  echo "apk/build_apk.ps1 oplus_batt_unlock.ko SHA-256 constant is out of sync with payload!" >&2
  exit 1
fi
echo "Verified universal payloads: PJX110 (1 GKI6.1 KO / 21 firmwares) + OPD2407 ($OPD_COUNT KOs) + BattUnlock (1 zero-offset GKI6.1 KO)"

# 1. Compile resources
echo "[1/6] aapt2 compile..."
"$AAPT2" compile --dir "$STAGE/res" -o "$STAGE/res.zip"

# 2. Link resources + manifest + assets
echo "[2/6] aapt2 link..."
"$AAPT2" link \
  -I "$ANDROID_JAR" \
  --manifest "$STAGE/AndroidManifest.xml" \
  -A "$STAGE/assets" \
  --java "$STAGE/gen" \
  -o "$STAGE/unsigned.apk" \
  "$STAGE/res.zip"

# 3. Compile Java sources
echo "[3/6] javac..."
JAVA_FILES=()
while IFS= read -r -d '' jf; do
  JAVA_FILES+=("$jf")
done < <(find "$STAGE/src" "$STAGE/gen" -type f -name '*.java' -print0)
javac --release 8 -encoding UTF-8 -cp "$ANDROID_JAR" -d "$STAGE/classes" "${JAVA_FILES[@]}"

# 4. Dex classes
echo "[4/6] d8..."
jar cf "$STAGE/classes.jar" -C "$STAGE/classes" .
"$D8" --release --min-api 29 --lib "$ANDROID_JAR" --output "$STAGE/dex" "$STAGE/classes.jar"

# 5. Pack classes.dex & zipalign
echo "[5/6] pack classes.dex & zipalign..."
(cd "$STAGE/dex" && jar uf "$STAGE/unsigned.apk" classes.dex)
"$ZIPALIGN" -f -p 4 "$STAGE/unsigned.apk" "$STAGE/aligned.apk"

# 6. Sign APK (v2 + v3 for minSdk 29+; no v1 Janus surface)
echo "[6/6] apksigner ($EFFECTIVE_TYPE)..."
if [ "$EFFECTIVE_TYPE" = "debug" ] && [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -v \
    -storetype PKCS12 \
    -keystore "$KEYSTORE" \
    -storepass "$STORE_PASS" \
    -keypass "$KEY_PASS" \
    -alias "$KEY_ALIAS" \
    -keyalg RSA -keysize 4096 -sigalg SHA256withRSA -validity 3650 \
    -dname "CN=OnePPS Debug, OU=Android, O=qimaoww, C=CN"
fi

"$APKSIGNER" sign \
  --ks "$KEYSTORE" \
  --ks-key-alias "$KEY_ALIAS" \
  --ks-pass "pass:$STORE_PASS" \
  --key-pass "pass:$KEY_PASS" \
  --min-sdk-version 29 \
  --v1-signing-enabled false \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --out "$STAGE/signed.apk" \
  "$STAGE/aligned.apk"

echo ""
"$APKSIGNER" verify --verbose --print-certs "$STAGE/signed.apk"

OUT_NAME="OnePPS-v${VER_NAME}-${EFFECTIVE_TYPE}.apk"
OUT_APK="$DIST_DIR/$OUT_NAME"
cp -f "$STAGE/signed.apk" "$OUT_APK"

APK_SHA="$(sha256_file "$OUT_APK")"
APK_BYTES="$(wc -c < "$OUT_APK" | tr -d ' ')"
printf '%s  %s\n' "$APK_SHA" "$OUT_NAME" > "$DIST_DIR/SHA256SUMS.txt"

echo ""
echo "Built Native Universal APK: $OUT_APK ($APK_BYTES bytes)"
echo "Package:                    $PKG_NAME"
echo "BuildType:                  $EFFECTIVE_TYPE (APK Sig v2 + v3, RSA-4096)"
echo "APK SHA-256:                $APK_SHA"

if [ -n "${GITHUB_OUTPUT:-}" ]; then
  {
    echo "apk_path=$OUT_APK"
    echo "apk_name=$OUT_NAME"
    echo "apk_sha256=$APK_SHA"
    echo "apk_bytes=$APK_BYTES"
    echo "build_type=$EFFECTIVE_TYPE"
    echo "version_name=$VER_NAME"
    echo "version_code=$VER_CODE"
    echo "package_name=$PKG_NAME"
  } >> "$GITHUB_OUTPUT"
fi
