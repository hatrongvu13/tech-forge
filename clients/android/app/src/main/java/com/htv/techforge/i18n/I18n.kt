package com.htv.techforge.i18n

/** Tra chuỗi theo khóa; thiếu khóa thì trả chính khóa (dễ thấy khi quên khai báo). Tham số dạng {tên}. */
fun t(key: String, params: Map<String, Any> = emptyMap()): String {
    val text = StringTable[key] ?: return key
    if (params.isEmpty()) return text
    return Regex("\\{(\\w+)\\}").replace(text) { match -> params[match.groupValues[1]]?.toString() ?: match.value }
}

fun hasString(key: String): Boolean = key in StringTable
