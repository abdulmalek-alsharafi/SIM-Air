#!/usr/bin/env bash
set -euo pipefail

PROJ="$(cd "$(dirname "$0")" && pwd)"
export LANG=C.UTF-8
export LC_ALL=C.UTF-8
export PATH="/root/android-sdk:/usr/local/bin:$PATH"
AAPT2="${AAPT2:-$( [ -x /root/android-sdk/aapt2 ] && echo /root/android-sdk/aapt2 || command -v aapt2 )}"
ANDROID_JAR="${ANDROID_JAR:-/root/android-sdk/platforms/android-35/android.jar}"
if [ ! -f "$ANDROID_JAR" ]; then
  ANDROID_JAR="$(find /root /opt /usr -name 'android.jar' 2>/dev/null | head -n 1 || true)"
fi
if [ ! -f "$ANDROID_JAR" ]; then
  echo "ERROR: android.jar not found" >&2
  exit 1
fi

WORK="/tmp/simair-build"
KEYSTORE="$PROJ/scripts/simair.jks"
VER_NAME="$(python3 -c "import re, pathlib; s=pathlib.Path('$PROJ/AndroidManifest.xml').read_text(); print(re.search(r'versionName=\"([^\"]+)\"', s).group(1))")"
OUT_APK="$PROJ/dist/SIM-Air-${VER_NAME}.apk"

rm -rf "$WORK"
mkdir -p "$WORK/res_clean" "$WORK/compiled_res" "$WORK/gen" "$WORK/src_work" "$WORK/stubs_work" "$WORK/stub_classes" "$WORK/classes" "$WORK/dex" "$PROJ/dist" "$PROJ/scripts"

# Copy sources & stubs to pure-ASCII /tmp build dir (FUSE-safe & locale-safe)
cp -r "$PROJ/src/"* "$WORK/src_work/"
cp -r "$PROJ/stubs/"* "$WORK/stubs_work/"

# 1. Clean resources in /tmp (restore .nomedia image suffixes only inside temporary build workspace)
cp -r "$PROJ/res/"* "$WORK/res_clean/"
rm -f "$WORK/res_clean/values/public.xml"
find "$WORK/res_clean" -type f -name '*.nomedia' | while IFS= read -r f; do
  base="$(basename "$f")"
  if [ "$base" = ".nomedia" ]; then
    rm -f "$f"
  else
    mv "$f" "${f%.nomedia}"
  fi
done

# 2. Compile & link resources via aapt2
"$AAPT2" compile --dir "$WORK/res_clean" -o "$WORK/compiled_res/res.zip"
"$AAPT2" link \
  -I "$ANDROID_JAR" \
  --manifest "$PROJ/AndroidManifest.xml" \
  --java "$WORK/gen" \
  --min-sdk-version 26 \
  --target-sdk-version 35 \
  --auto-add-overlay \
  -o "$WORK/unsigned.apk" \
  "$WORK/compiled_res/res.zip"

# 3. Compile hidden-API compile-time stubs ONLY (excluded from DEX)
find "$WORK/stubs_work" -name "*.java" > "$WORK/stubs.list"
javac -source 11 -target 11 -encoding UTF-8 \
  -cp "$ANDROID_JAR" \
  -d "$WORK/stub_classes" \
  @"$WORK/stubs.list"

# 4. Compile app + Shizuku + HiddenApiBypass Java sources
find "$WORK/src_work" -name "*.java" ! -name "R.java" > "$WORK/sources.list"
find "$WORK/gen" -name "*.java" >> "$WORK/sources.list"

javac -source 11 -target 11 -encoding UTF-8 \
  -cp "$ANDROID_JAR:$WORK/stub_classes" \
  -d "$WORK/classes" \
  @"$WORK/sources.list"

# 5. Dex with d8 (only app classes, NEVER stub_classes)
find "$WORK/classes" -name "*.class" > "$WORK/classes.list"
d8 --min-api 26 --lib "$ANDROID_JAR" --output "$WORK/dex" @"$WORK/classes.list"

# 6. Repackage with classes.dex and 4-byte alignment for stored entries (Android 11+ required)
python3 - "$WORK/unsigned.apk" "$WORK/dex/classes.dex" "$WORK/aligned.apk" <<'PY'
import sys, zipfile

in_apk, dex_path, out_apk = sys.argv[1], sys.argv[2], sys.argv[3]

def write_aligned(zout, filename, data, compress_type):
    zi = zipfile.ZipInfo(filename)
    zi.compress_type = compress_type
    if compress_type == zipfile.ZIP_STORED:
        pos = zout.fp.tell()
        data_offset = pos + 30 + len(filename.encode('utf-8'))
        pad = (4 - (data_offset % 4)) % 4
        if pad:
            zi.extra = b'\x00' * pad
    zout.writestr(zi, data)

with zipfile.ZipFile(in_apk, 'r') as zin, zipfile.ZipFile(out_apk, 'w') as zout:
    for item in zin.infolist():
        data = zin.read(item.filename)
        ctype = zipfile.ZIP_STORED if item.filename == 'resources.arsc' else item.compress_type
        write_aligned(zout, item.filename, data, ctype)
    with open(dex_path, 'rb') as f:
        dex_bytes = f.read()
    write_aligned(zout, 'classes.dex', dex_bytes, zipfile.ZIP_DEFLATED)

with zipfile.ZipFile(out_apk, 'r') as zchk:
    info = zchk.getinfo('resources.arsc')
    with open(out_apk, 'rb') as f:
        f.seek(info.header_offset)
        hdr = f.read(30)
        fname_len = int.from_bytes(hdr[26:28], 'little')
        extra_len = int.from_bytes(hdr[28:30], 'little')
        off = info.header_offset + 30 + fname_len + extra_len
        assert info.compress_type == zipfile.ZIP_STORED, "resources.arsc not STORED"
        assert off % 4 == 0, f"resources.arsc not 4-byte aligned: offset={off}"
        print(f"Verified resources.arsc: STORED, 4-byte aligned (offset={off})")
PY

# 7. Keep signing credentials out of source control and process arguments.
if [ -z "${SIMAIR_STORE_PASS:-}" ]; then
  read -r -s -p "Local signing password (at least 6 characters): " SIMAIR_STORE_PASS
  printf '\n'
fi
export SIMAIR_STORE_PASS

if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -v \
    -keystore "$KEYSTORE" \
    -storepass:env SIMAIR_STORE_PASS \
    -keypass:env SIMAIR_STORE_PASS \
    -alias simair \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=SIM Air, OU=Dev, O=abdulmalek-alsharafi, L=Local, S=Local, C=XX"
fi

# 8. Sign APK (v1 + v2 + v3)
apksigner sign \
  --ks "$KEYSTORE" \
  --ks-pass env:SIMAIR_STORE_PASS \
  --key-pass env:SIMAIR_STORE_PASS \
  --ks-key-alias simair \
  --out "$WORK/signed.apk" \
  "$WORK/aligned.apk"

apksigner verify --verbose "$WORK/signed.apk"
cp "$WORK/signed.apk" "$OUT_APK"
ls -lh "$OUT_APK"
sha256sum "$OUT_APK"
md5sum "$OUT_APK"
