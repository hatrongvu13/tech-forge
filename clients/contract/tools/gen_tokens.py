#!/usr/bin/env python3
"""Sinh mã giao diện từ clients/contract/design-tokens.json. Chỉ dùng thư viện chuẩn.

    python3 clients/contract/tools/gen_tokens.py web      # -> clients/web/src/lib/styles/tokens.css

Đích Android (Kotlin) sẽ thêm ở mốc U2.
"""
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
TOKENS = ROOT / "clients/contract/design-tokens.json"


def kebab(name):
    out = ""
    for ch in name:
        out += ("-" + ch.lower()) if ch.isupper() else ch
    return out


def web(tokens):
    def colors(mode):
        return "".join(f"    --color-{kebab(k)}: {v};\n" for k, v in tokens["color"][mode].items())

    lines = ["/* File sinh tự động từ clients/contract/design-tokens.json. KHÔNG sửa tay. */\n"]
    lines.append(":root {\n    color-scheme: light dark;\n")
    lines.append(colors("light"))
    for k, v in tokens["space"].items():
        lines.append(f"    --space-{k}: {v / 16:g}rem;\n")
    for k, v in tokens["radius"].items():
        lines.append(f"    --radius-{k}: {v}px;\n")
    for k, v in tokens["fontSize"].items():
        lines.append(f"    --font-size-{k}: {v / 16:g}rem;\n")
    lines.append(f"    --touch-target: {tokens['touchTarget']}px;\n}}\n\n")
    lines.append("@media (prefers-color-scheme: dark) {\n    :root {\n")
    lines.append("".join("    " + line + "\n" for line in colors("dark").splitlines()))
    lines.append("    }\n}\n")
    out = ROOT / "clients/web/src/lib/styles/tokens.css"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text("".join(lines), encoding="utf-8")
    print(f"đã ghi {out.relative_to(ROOT)}")


def main():
    if len(sys.argv) != 2 or sys.argv[1] not in ("web",):
        sys.exit("dùng: gen_tokens.py web")
    tokens = json.loads(TOKENS.read_text(encoding="utf-8"))
    web(tokens)


if __name__ == "__main__":
    main()
