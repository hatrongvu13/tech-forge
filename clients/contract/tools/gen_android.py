#!/usr/bin/env python3
"""Sinh mã Kotlin cho Android từ hợp đồng chung. Chỉ dùng thư viện chuẩn.

    python3 clients/contract/tools/gen_android.py

Ra ba file trong clients/android/app/src/main/java/com/htv/techforge/ (đều commit):
    api/Models.kt       kiểu dữ liệu từ openapi.json
    ui/theme/Tokens.kt  màu, khoảng cách, cỡ chữ từ design-tokens.json
    i18n/Strings.kt     chuỗi tiếng Việt từ strings.json

Kiểu enum được thêm giá trị UNKNOWN làm mặc định để app cũ không hỏng khi máy chủ thêm giá trị mới
(Json bật coerceInputValues).
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
CONTRACT = ROOT / "clients/contract"
OUT = ROOT / "clients/android/app/src/main/java/com/htv/techforge"
HEADER = "// File sinh tự động bởi clients/contract/tools/gen_android.py. KHÔNG sửa tay.\n"

# Phong bì và lỗi chung được viết tay (api/Envelope.kt, ApiError.kt), không sinh.
SKIP = re.compile(r"^(BaseResponse.*|ErrorResponse)$")


def fail(message):
    sys.exit("gen_android: " + message)


def pascal(text):
    return "".join(part[:1].upper() + part[1:] for part in re.split(r"[^A-Za-z0-9]", text) if part)


def types_of(schema):
    t = schema.get("type")
    return t if isinstance(t, list) else ([t] if t else [])


def kotlin_type(schema, owner, prop, enums):
    """Trả về kiểu Kotlin (không kèm '?'). Enum nhiều giá trị thành enum class riêng."""
    if "$ref" in schema:
        return schema["$ref"].rsplit("/", 1)[1]
    kinds = [t for t in types_of(schema) if t != "null"]
    kind = kinds[0] if kinds else None
    if kind == "string":
        values = schema.get("enum")
        if values and len(values) > 1:
            name = owner + pascal(prop)
            enums[name] = values
            return name
        return "String"  # uuid, date-time giữ nguyên chuỗi; định dạng ở tầng giao diện
    if kind == "integer":
        return "Long"
    if kind == "number":
        return "Double"
    if kind == "boolean":
        return "Boolean"
    if kind == "array":
        return "List<%s>" % kotlin_type(schema["items"], owner, prop, enums)
    fail(f"không hiểu kiểu của {owner}.{prop}: {schema}")


def models(spec):
    schemas = spec["components"]["schemas"]
    enums = {}
    classes = []
    for name in sorted(schemas):
        if SKIP.match(name):
            continue
        schema = schemas[name]
        required = set(schema.get("required", []))
        fields = []
        for prop, sub in schema.get("properties", {}).items():
            ktype = kotlin_type(sub, name, prop, enums)
            nullable = "null" in types_of(sub) or prop not in required
            if nullable:
                fields.append(f"    val {prop}: {ktype}? = null")
            elif ktype in enums:
                fields.append(f"    val {prop}: {ktype} = {ktype}.UNKNOWN")
            else:
                fields.append(f"    val {prop}: {ktype}")
        # tham số bắt buộc phải đứng trước tham số có giá trị mặc định cho dễ gọi
        fields.sort(key=lambda f: ("= " in f))
        body = ",\n".join(fields)
        classes.append(f"@Serializable\ndata class {name}(\n{body}\n)\n")

    lines = [HEADER, "package com.htv.techforge.api\n\n",
             "import kotlinx.serialization.SerialName\nimport kotlinx.serialization.Serializable\n\n"]
    for name in sorted(enums):
        lines.append("@Serializable\nenum class %s {\n" % name)
        for value in enums[name]:
            lines.append(f'    @SerialName("{value}") {value},\n')
        lines.append("    UNKNOWN\n}\n\n")
    lines.append("\n".join(classes))
    return "".join(lines)


def tokens(data):
    def argb(hex_color):
        return "0xFF" + hex_color.lstrip("#").upper()

    out = [HEADER, "package com.htv.techforge.ui.theme\n\n", "import androidx.compose.ui.graphics.Color\n",
           "import androidx.compose.ui.unit.dp\nimport androidx.compose.ui.unit.sp\n\n"]
    for mode in ("light", "dark"):
        out.append(f"object {mode.capitalize()}Colors {{\n")
        for key, value in data["color"][mode].items():
            out.append(f"    val {key} = Color({argb(value)})\n")
        out.append("}\n\n")
    out.append("object Space {\n")
    for key, value in data["space"].items():
        out.append(f"    val s{key} = {value}.dp\n")
    out.append("}\n\nobject Radius {\n")
    for key, value in data["radius"].items():
        out.append(f"    val {key} = {value}.dp\n")
    out.append("}\n\nobject FontSize {\n")
    for key, value in data["fontSize"].items():
        out.append(f"    val {key} = {value}.sp\n")
    out.append(f"}}\n\nval TouchTarget = {data['touchTarget']}.dp\n")
    return "".join(out)


def kotlin_string(text):
    return json.dumps(text, ensure_ascii=False).replace("$", "\\$")


def strings(data):
    items = [(k, v) for k, v in data.items() if not k.startswith("$")]
    out = [HEADER, "package com.htv.techforge.i18n\n\n", "internal val StringTable: Map<String, String> = mapOf(\n"]
    out.append(",\n".join(f"    {kotlin_string(k)} to {kotlin_string(v)}" for k, v in items))
    out.append("\n)\n")
    return "".join(out)


def write(relative, text):
    path = OUT / relative
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")
    print("đã ghi", path.relative_to(ROOT))


def main():
    spec = json.loads((CONTRACT / "openapi.json").read_text(encoding="utf-8"))
    write("api/Models.kt", models(spec))
    write("ui/theme/Tokens.kt", tokens(json.loads((CONTRACT / "design-tokens.json").read_text(encoding="utf-8"))))
    write("i18n/Strings.kt", strings(json.loads((CONTRACT / "strings.json").read_text(encoding="utf-8"))))


if __name__ == "__main__":
    main()
