package app.ninerocli

object MiniJson {

    fun parse(text: String): Any? {
        val parser = Parser(text)
        val value = parser.parseValue()
        parser.skipWhitespace()
        if (!parser.atEnd()) throw IllegalArgumentException("JSON berlebih di posisi ${parser.position}")
        return value
    }

    fun stringify(value: Any?): String {
        val builder = StringBuilder()
        writeValue(builder, value)
        return builder.toString()
    }

    private fun writeValue(builder: StringBuilder, value: Any?) {
        when (value) {
            null -> builder.append("null")
            is String -> writeString(builder, value)
            is Boolean -> builder.append(value.toString())
            is Number -> {
                val number = value.toDouble()
                if (number == number.toLong().toDouble() && number.isFinite()) {
                    builder.append(number.toLong().toString())
                } else {
                    builder.append(number.toString())
                }
            }
            is Map<*, *> -> {
                builder.append('{')
                var first = true
                for ((key, item) in value) {
                    if (!first) builder.append(',')
                    first = false
                    writeString(builder, key.toString())
                    builder.append(':')
                    writeValue(builder, item)
                }
                builder.append('}')
            }
            is List<*> -> {
                builder.append('[')
                value.forEachIndexed { index, item ->
                    if (index > 0) builder.append(',')
                    writeValue(builder, item)
                }
                builder.append(']')
            }
            else -> writeString(builder, value.toString())
        }
    }

    private fun writeString(builder: StringBuilder, value: String) {
        builder.append('"')
        for (char in value) {
            when (char) {
                '"' -> builder.append("\\\"")
                '\\' -> builder.append("\\\\")
                '\n' -> builder.append("\\n")
                '\r' -> builder.append("\\r")
                '\t' -> builder.append("\\t")
                '\b' -> builder.append("\\b")
                '\u000C' -> builder.append("\\f")
                else -> {
                    if (char < ' ') {
                        builder.append("\\u%04x".format(char.code))
                    } else {
                        builder.append(char)
                    }
                }
            }
        }
        builder.append('"')
    }

    fun parseObject(text: String): Map<String, Any?>? {
        return try {
            @Suppress("UNCHECKED_CAST")
            parse(text) as? Map<String, Any?>
        } catch (_: Exception) {
            null
        }
    }

    private class Parser(private val text: String) {
        var position = 0
            private set

        fun atEnd(): Boolean = position >= text.length

        fun skipWhitespace() {
            while (position < text.length && text[position] in " \t\n\r") position++
        }

        fun parseValue(): Any? {
            skipWhitespace()
            if (atEnd()) throw IllegalArgumentException("JSON kosong")
            return when (text[position]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                else -> parseNumber()
            }
        }

        private fun parseObject(): Map<String, Any?> {
            val result = linkedMapOf<String, Any?>()
            position++
            skipWhitespace()
            if (!atEnd() && text[position] == '}') {
                position++
                return result
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                result[key] = parseValue()
                skipWhitespace()
                if (atEnd()) throw IllegalArgumentException("Objek JSON tidak tertutup")
                when (text[position]) {
                    ',' -> position++
                    '}' -> {
                        position++
                        return result
                    }
                    else -> throw IllegalArgumentException("Karakter tak terduga di posisi $position")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            val result = mutableListOf<Any?>()
            position++
            skipWhitespace()
            if (!atEnd() && text[position] == ']') {
                position++
                return result
            }
            while (true) {
                result.add(parseValue())
                skipWhitespace()
                if (atEnd()) throw IllegalArgumentException("Array JSON tidak tertutup")
                when (text[position]) {
                    ',' -> position++
                    ']' -> {
                        position++
                        return result
                    }
                    else -> throw IllegalArgumentException("Karakter tak terduga di posisi $position")
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val builder = StringBuilder()
            while (true) {
                if (atEnd()) throw IllegalArgumentException("String JSON tidak tertutup")
                val char = text[position++]
                when (char) {
                    '"' -> return builder.toString()
                    '\\' -> {
                        if (atEnd()) throw IllegalArgumentException("Escape JSON tidak lengkap")
                        when (val escaped = text[position++]) {
                            '"' -> builder.append('"')
                            '\\' -> builder.append('\\')
                            '/' -> builder.append('/')
                            'b' -> builder.append('\b')
                            'f' -> builder.append('\u000C')
                            'n' -> builder.append('\n')
                            'r' -> builder.append('\r')
                            't' -> builder.append('\t')
                            'u' -> {
                                if (position + 4 > text.length) {
                                    throw IllegalArgumentException("Escape unicode tidak lengkap")
                                }
                                val hex = text.substring(position, position + 4)
                                position += 4
                                builder.append(hex.toInt(16).toChar())
                            }
                            else -> throw IllegalArgumentException("Escape JSON tidak dikenal: $escaped")
                        }
                    }
                    else -> builder.append(char)
                }
            }
        }

        private fun parseLiteral(word: String, value: Any?): Any? {
            if (!text.startsWith(word, position)) {
                throw IllegalArgumentException("Literal JSON tidak valid di posisi $position")
            }
            position += word.length
            return value
        }

        private fun parseNumber(): Double {
            val start = position
            while (position < text.length && text[position] in "-+0123456789.eE") position++
            if (start == position) throw IllegalArgumentException("Nilai JSON tidak valid di posisi $position")
            return text.substring(start, position).toDouble()
        }

        private fun expect(char: Char) {
            if (atEnd() || text[position] != char) {
                throw IllegalArgumentException("Mengharapkan '$char' di posisi $position")
            }
            position++
        }
    }
}
