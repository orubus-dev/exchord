#!/usr/bin/env python3
# language: python3 — extract one release's changelog section for the GitHub Release body
# target: .github/workflows/release.yml — usage: extract-changelog.py v0.3.0
# engine: stdlib only; emits codename to GITHUB_OUTPUT, body to .release-body.md
import os
import re
import sys

def main() -> int:
    if len(sys.argv) < 2:
        print("::error::usage: extract-changelog.py <tag>", file=sys.stderr)
        return 1
    tag = sys.argv[1]
    text = open("CHANGELOG.md", encoding="utf-8").read()

    m = re.search(r"^##\s+" + re.escape(tag) + r"\s+(.*)$", text, re.M)
    if not m:
        print(f"::error::no changelog section for {tag} in CHANGELOG.md", file=sys.stderr)
        return 1
    heading = m.group(1).strip()

    rest = text[m.end():]
    nxt = re.search(r"^##\s+", rest, re.M)
    body = (rest[:nxt.start()] if nxt else rest).strip()

    cn = re.search(r'["\u201c]([^"\u201d]+)["\u201d]', heading)
    codename = cn.group(1) if cn else ""

    install = (
        f"**Install:** download `exchord-{tag.lstrip('v')}.apk` below, open it, allow the install. "
        "Signed by the exchord release key (v1+v2). If Play Protect grumbles about unknown "
        "developers, that is normal for self-published apps — Install anyway.\n"
    )
    with open(".release-body.md", "w", encoding="utf-8") as f:
        f.write(install + f"\n## {tag} {heading}\n\n{body}\n")

    out = os.environ.get("GITHUB_OUTPUT")
    if out:
        with open(out, "a", encoding="utf-8") as f:
            f.write(f"codename={codename}\n")
    print(f"extracted {tag} · {codename} — {len(body)} chars of changelog")
    return 0

if __name__ == "__main__":
    sys.exit(main())
