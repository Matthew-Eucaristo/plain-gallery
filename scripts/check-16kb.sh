#!/usr/bin/env bash
# Fails unless every native library supports 16 KB memory pages (required by Google Play for Android 15+ devices).
# Usage: check-16kb.sh <apk|aab>...
#  - every lib/**/*.so: each ELF LOAD segment aligned to at least 16 KB
#  - APKs also: uncompressed .so files 16 KB aligned inside the zip (zipalign -c -P 16)
set -euo pipefail
[ $# -gt 0 ] || { echo "Usage: $0 <apk|aab>..." >&2; exit 2; }

python3 - "$@" <<'EOF'
import struct, sys, zipfile

PAGE = 16 * 1024
failed = False
for archive in sys.argv[1:]:
    with zipfile.ZipFile(archive) as z:
        libs = [n for n in z.namelist() if n.endswith(".so") and "lib/" in n]
        if not libs:
            print(f"{archive}: no native libraries")
        for name in sorted(libs):
            data = z.read(name)
            if data[:4] != b"\x7fELF":
                print(f"FAIL {name}: not an ELF file"); failed = True; continue
            is64, little = data[4] == 2, data[5] == 1
            e = "<" if little else ">"
            if is64:
                phoff, = struct.unpack_from(e + "Q", data, 0x20)
                phentsize, phnum = struct.unpack_from(e + "HH", data, 0x36)
            else:
                phoff, = struct.unpack_from(e + "I", data, 0x1C)
                phentsize, phnum = struct.unpack_from(e + "HH", data, 0x2A)
            aligns = []
            for i in range(phnum):
                off = phoff + i * phentsize
                p_type, = struct.unpack_from(e + "I", data, off)
                if p_type != 1:  # PT_LOAD
                    continue
                align, = struct.unpack_from(e + "Q", data, off + 0x30) if is64 else struct.unpack_from(e + "I", data, off + 0x1C)
                aligns.append(align)
            ok = bool(aligns) and min(aligns) >= PAGE
            failed |= not ok
            print(f"{'ok  ' if ok else 'FAIL'} {name}: LOAD align {min(aligns) if aligns else 'none'}")
sys.exit(1 if failed else 0)
EOF

for archive in "$@"; do
  case "$archive" in
    *.apk)
      zipalign="$(ls -d "${ANDROID_HOME:-$HOME/Library/Android/sdk}"/build-tools/*/zipalign | sort -V | tail -1)"
      status=0
      out="$("$zipalign" -c -P 16 -v 4 "$archive")" || status=$?
      echo "$out" | grep '\.so' || true
      [ "$status" -eq 0 ] || { echo "FAIL $archive: not 16 KB aligned in the zip (zipalign -c -P 16)" >&2; exit 1; }
      echo "ok   $archive: zip alignment (zipalign -c -P 16)"
      ;;
  esac
done
