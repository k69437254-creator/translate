#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

usage() {
  echo "Usage: bash extract_install_apk.sh <GitHub-artifact.zip> [--open]"
  echo "Extracts the matching ABI APK from the GitHub Actions artifact ZIP."
}

[[ $# -ge 1 ]] || { usage; exit 2; }
archive="$1"
mode="${2:---open}"
[[ -f "$archive" ]] || { echo "ERROR: artifact archive not found: $archive" >&2; exit 1; }
[[ "$mode" == "--open" ]] || { echo "ERROR: supported option is --open" >&2; exit 2; }
command -v unzip >/dev/null || { echo "ERROR: install unzip in Termux first: pkg install unzip" >&2; exit 1; }
command -v python3 >/dev/null || { echo "ERROR: install Python in Termux first: pkg install python" >&2; exit 1; }
command -v sha256sum >/dev/null || { echo "ERROR: sha256sum is required" >&2; exit 1; }

unzip -tq "$archive"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
unzip -oq "$archive" -d "$tmp"

if [[ ! -f "$tmp/SHA256SUMS" ]]; then
  echo "ERROR: SHA256SUMS is missing. This is not the expected lumen-lingua-installers artifact." >&2
  echo "Do not rename the GitHub artifact ZIP to .apk; it contains the APK files." >&2
  exit 1
fi
(
  cd "$tmp"
  sha256sum -c SHA256SUMS
)

abis="$(getprop ro.product.cpu.abilist 2>/dev/null || true)"
if [[ "$abis" == *arm64-v8a* ]]; then
  wanted="arm64-v8a"
elif [[ "$abis" == *armeabi-v7a* ]]; then
  wanted="armeabi-v7a"
else
  echo "ERROR: unsupported or unrecognized device ABI: ${abis:-unknown}" >&2
  echo "Expected arm64-v8a or armeabi-v7a. No APK was installed." >&2
  exit 1
fi

apk="$tmp/Lumen-Lingua-${wanted}.apk"
[[ -s "$apk" ]] || { echo "ERROR: matching APK is missing: $wanted" >&2; exit 1; }
unzip -tq "$apk"
python3 - "$apk" "$wanted" <<'PY'
import struct, sys, zipfile
path, expected = sys.argv[1:]
with zipfile.ZipFile(path) as z:
    abis = sorted({n.split('/')[1] for n in z.namelist()
                   if n.startswith('lib/') and n.endswith('.so') and len(n.split('/')) > 2})
    if abis != [expected]:
        raise SystemExit(f"APK ABI mismatch: expected {[expected]}, found {abis}")
    if z.testzip():
        raise SystemExit("APK contains a CRC-corrupt ZIP entry")
with open(path, 'rb') as f:
    f.seek(0, 2)
    size = f.tell()
    f.seek(max(0, size - 65557))
    tail = f.read()
    eocd = tail.rfind(b'PK\x05\x06')
    if eocd < 0:
        raise SystemExit("APK ZIP end-of-central-directory record is missing")
    record = tail[eocd:eocd+22]
    if len(record) < 22:
        raise SystemExit("APK ZIP footer is truncated")
    central_offset = struct.unpack_from('<I', record, 16)[0]
    if central_offset < 24:
        raise SystemExit("APK signing footer offset is invalid")
    f.seek(central_offset - 24)
    footer = f.read(24)
    if len(footer) != 24 or footer[8:] != b'APK Sig Block 42':
        raise SystemExit("APK signing block marker is missing; reject this file")
print(f"APK structure, signature-block marker and ABI passed: {expected}")
PY

outdir="$HOME/storage/downloads"
if [[ ! -d "$outdir" ]]; then
  mkdir -p "$outdir"
fi
destination="$outdir/Lumen-Lingua-${wanted}.apk"
cp "$apk" "$destination"
sha256sum "$destination"
echo
echo "Ready for installation: $destination"
echo "The artifact ZIP was extracted; the selected APK itself passed ZIP and checksum checks."
echo "Open Android's package installer now."
if command -v termux-open >/dev/null; then
  termux-open "$destination" || echo "Open the APK manually from your Downloads folder."
else
  echo "Install/open manually from Android Downloads: Lumen-Lingua-${wanted}.apk"
fi
