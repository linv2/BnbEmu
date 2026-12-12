package bnbemu.gm

/**
 * GM 控制台用的极简 JSON：只支持扁平对象解析（字符串/数字/布尔/null）与
 * Map/List/标量序列化。借鉴 wxmxdh/PopTag GmJson 的接口形态，本项目自写实现，
 * 避免为 GM 引入新依赖（服务端已有 kotlinx-serialization，但 GM 响应是动态 Map）。
 */
object GmJson {

    fun parseObject(text: String): Map<String, Any?> {
        val s = text.trim()
        if (s.isEmpty()) return emptyMap()
        val p = Parser(s)
        val v = p.value()
        p.ws()
        require(p.atEnd()) { "JSON 尾部有多余内容" }
        @Suppress("UNCHECKED_CAST")
        return (v as? Map<String, Any?>) ?: throw IllegalArgumentException("请求体必须是 JSON 对象")
    }

    fun stringify(v: Any?): String = buildString { write(v) }

    private fun StringBuilder.write(v: Any?) {
        when (v) {
            null -> append("null")
            is String -> writeString(v)
            is Boolean, is Number -> append(v.toString())
            is Map<*, *> -> {
                append('{')
                var first = true
                for ((k, value) in v) {
                    if (!first) append(',')
                    first = false
                    writeString(k.toString())
                    append(':')
                    write(value)
                }
                append('}')
            }
            is Iterable<*> -> {
                append('[')
                var first = true
                for (e in v) {
                    if (!first) append(',')
                    first = false
                    write(e)
                }
                append(']')
            }
            else -> writeString(v.toString())
        }
    }

    private fun StringBuilder.writeString(s: String) {
        append('"')
        for (c in s) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
            }
        }
        append('"')
    }

    fun str(body: Map<String, Any?>, key: String, def: String = ""): String =
        (body[key] as? String) ?: body[key]?.toString() ?: def

    fun intVal(body: Map<String, Any?>, key: String, def: Int = 0): Int = when (val v = body[key]) {
        is Number -> v.toInt()
        is String -> v.trim().toIntOrNull() ?: def
        else -> def
    }

    fun boolVal(body: Map<String, Any?>, key: String, def: Boolean = false): Boolean = when (val v = body[key]) {
        is Boolean -> v
        is String -> v.equals("true", ignoreCase = true)
        else -> def
    }

    private class Parser(private val s: String) {
        private var i = 0
        fun atEnd() = i >= s.length
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }

        fun value(): Any? {
            ws()
            require(i < s.length) { "JSON 意外结束" }
            return when (s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> string()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                else -> number()
            }
        }

        private fun expect(lit: String) {
            require(s.startsWith(lit, i)) { "JSON 字面量错误 @$i" }
            i += lit.length
        }

        private fun obj(): Map<String, Any?> {
            i++ // {
            val out = LinkedHashMap<String, Any?>()
            ws()
            if (i < s.length && s[i] == '}') { i++; return out }
            while (true) {
                ws()
                val k = string()
                ws()
                require(i < s.length && s[i] == ':') { "JSON 对象缺冒号 @$i" }
                i++
                out[k] = value()
                ws()
                require(i < s.length) { "JSON 对象未闭合" }
                when (s[i]) {
                    ',' -> i++
                    '}' -> { i++; return out }
                    else -> throw IllegalArgumentException("JSON 对象分隔符错误 @$i")
                }
            }
        }

        private fun arr(): List<Any?> {
            i++ // [
            val out = mutableListOf<Any?>()
            ws()
            if (i < s.length && s[i] == ']') { i++; return out }
            while (true) {
                out += value()
                ws()
                require(i < s.length) { "JSON 数组未闭合" }
                when (s[i]) {
                    ',' -> i++
                    ']' -> { i++; return out }
                    else -> throw IllegalArgumentException("JSON 数组分隔符错误 @$i")
                }
            }
        }

        private fun string(): String {
            require(i < s.length && s[i] == '"') { "JSON 字符串起始错误 @$i" }
            i++
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(i < s.length) { "JSON 转义未闭合" }
                        when (val e = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                require(i + 4 <= s.length) { "JSON \\u 转义不完整" }
                                sb.append(s.substring(i, i + 4).toInt(16).toChar())
                                i += 4
                            }
                            else -> throw IllegalArgumentException("JSON 未知转义 \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("JSON 字符串未闭合")
        }

        private fun number(): Number {
            val start = i
            if (i < s.length && s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            val raw = s.substring(start, i)
            return raw.toLongOrNull() ?: raw.toDoubleOrNull()
                ?: throw IllegalArgumentException("JSON 数字错误: $raw")
        }
    }
}
