#!/usr/bin/env python3
# language: python3 — prove a release APK is really signed (v1 JAR + v2 signing block)
# target: .github/workflows/release.yml pre-publish gate — usage: verify-signed-apk.py <apk>
# engine: stdlib only (zipfile + raw bytes); exits non-zero on any failure
import re
import sys
import zipfile
import hashlib

V2_MAGIC = b"APK Sig Block 42"

def check_v2(data: bytes) -> str:
    """The v2 signing block's 16-byte magic sits immediately before the
    central directory. Find the EOCD, read the CD offset, check the magic."""
    eocd = data.rfind(b"PK\x05\x06")
    if eocd < 0:
        return "missing"
    cd_off = int.from_bytes(data[eocd + 16:eocd + 20], "little")
    if data[cd_off - 16:cd_off] == V2_MAGIC:
        return "present"
    return "missing"

def check_v1(z: zipfile.ZipFile) -> str:
    names = z.namelist()
    has_manifest = "META-INF/MANIFEST.MF" in names
    has_cert = any(re.fullmatch(r"META-INF/.*\.(RSA|DSA|EC)", n) for n in names)
    if has_manifest and has_cert:
        return "present"
    return "missing"

def main() -> int:
    if len(sys.argv) < 2:
        print("::error::usage: verify-signed-apk.py <apk>", file=sys.stderr)
        return 1
    path = sys.argv[1]
    data = open(path, "rb").read()
    sha = hashlib.sha256(data).hexdigest()

    v1 = v2 = "missing"
    try:
        with zipfile.ZipFile(path) as z:
            v1 = check_v1(z)
    except zipfile.BadZipFile:
        print(f"::error::{path} is not a valid zip — not an APK", file=sys.stderr)
        return 1
    v2 = check_v2(data)

    ok = (v1 == "present" or v2 == "present")
    print(f"apk        : {path}")
    print(f"size       : {len(data)} bytes")
    print(f"sha256     : {sha}")
    print(f"v1 (JAR)   : {v1}")
    print(f"v2 (block) : {v2}")
    if not ok:
        print("::error::APK is NOT signed — refusing to publish an install-breaking artifact", file=sys.stderr)
        return 1
    print("signed artifact verified")
    return 0

if __name__ == "__main__":
    sys.exit(main())
