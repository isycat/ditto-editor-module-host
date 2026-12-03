package toolkit.text

/**
 * A language's plural rule as gettext writes it in a catalog's header, `nplurals=3; plural=(n%10==1 && n%100!=11 ? 0 :
 * n%10>=2 && n%10<=4 && (n%100<10 || n%100>=20) ? 1 : 2);`: how many forms each text has ([count]), and which one a
 * number takes ([of]). The expression is C's: n, whole numbers, ! * / % + - < <= > >= == != && || ?: and brackets.
 * No dependencies, so the build's text check reads catalogs with this same file.
 */
class PluralForms private constructor(val count: Int, private val rule: Node, val header: String) {
    /** The form [n] takes, 0 to [count] - 1. */
    fun of(n: Long): Int = rule.value(n).toInt().coerceIn(0, count - 1)

    override fun toString() = header

    companion object {
        /** English's, and the rule of a catalog that names none: one, and every other number. */
        val ENGLISH: PluralForms = parse("nplurals=2; plural=(n != 1);")

        /** The rule [header] (a catalog's `Plural-Forms` value) writes. Throws [IllegalArgumentException] where it is not one. */
        fun parse(header: String): PluralForms {
            val parts = header.split(';').map { it.trim() }.filter { it.isNotEmpty() }
            val count = parts.firstOrNull { it.startsWith("nplurals") }?.substringAfter('=')?.trim()?.toIntOrNull()
            val plural = parts.firstOrNull { it.startsWith("plural") }?.substringAfter('=')?.trim()
            require(count != null && count in 1..6 && plural != null) { "not a plural rule: \"$header\"" }
            return PluralForms(count, Parser(plural).whole(), header.trim())
        }
    }

    private sealed interface Node {
        fun value(n: Long): Long
    }

    private object N : Node {
        override fun value(n: Long) = n
    }

    private class Constant(val number: Long) : Node {
        override fun value(n: Long) = number
    }

    private class Not(val of: Node) : Node {
        override fun value(n: Long) = if (of.value(n) == 0L) 1L else 0L
    }

    private class Binary(val operator: String, val left: Node, val right: Node) : Node {
        override fun value(n: Long): Long {
            val a = left.value(n)
            return when (operator) {
                "||" -> if (a != 0L || right.value(n) != 0L) 1 else 0
                "&&" -> if (a != 0L && right.value(n) != 0L) 1 else 0
                else -> {
                    val b = right.value(n)
                    when (operator) {
                        "==" -> if (a == b) 1 else 0
                        "!=" -> if (a != b) 1 else 0
                        "<" -> if (a < b) 1 else 0
                        "<=" -> if (a <= b) 1 else 0
                        ">" -> if (a > b) 1 else 0
                        ">=" -> if (a >= b) 1 else 0
                        "+" -> a + b
                        "-" -> a - b
                        "*" -> a * b
                        "/" -> if (b == 0L) 0 else a / b
                        "%" -> if (b == 0L) 0 else a % b
                        else -> error(operator)
                    }
                }
            }
        }
    }

    private class Choice(val test: Node, val yes: Node, val no: Node) : Node {
        override fun value(n: Long) = if (test.value(n) != 0L) yes.value(n) else no.value(n)
    }

    /** C's precedence, lowest first: ?:, ||, &&, == !=, < <= > >=, + -, * / %, then ! and brackets. */
    private class Parser(val text: String) {
        var at = 0

        fun whole(): Node {
            val node = choice()
            space()
            require(at == text.length) { "not a plural rule: \"$text\" (at ${at + 1})" }
            return node
        }

        fun choice(): Node {
            val test = binary(0)
            if (!take("?")) return test
            val yes = choice()
            require(take(":")) { "not a plural rule: \"$text\" (no : at ${at + 1})" }
            return Choice(test, yes, choice())
        }

        fun binary(level: Int): Node {
            if (level == LEVELS.size) return unary()
            var left = binary(level + 1)
            while (true) {
                val operator = LEVELS[level].firstOrNull(::peek) ?: return left
                at += operator.length
                left = Binary(operator, left, binary(level + 1))
            }
        }

        fun unary(): Node {
            space()
            if (take("!")) return Not(unary())
            if (take("(")) {
                val inside = choice()
                require(take(")")) { "not a plural rule: \"$text\" (no ) at ${at + 1})" }
                return inside
            }
            space()
            if (at < text.length && text[at] == 'n') {
                at++
                return N
            }
            val start = at
            while (at < text.length && text[at].isDigit()) at++
            require(at > start) { "not a plural rule: \"$text\" (at ${at + 1})" }
            return Constant(text.substring(start, at).toLong())
        }

        fun space() {
            while (at < text.length && text[at].isWhitespace()) at++
        }

        fun peek(token: String): Boolean {
            space()
            return text.startsWith(token, at)
        }

        fun take(token: String): Boolean = peek(token).also { if (it) at += token.length }

        companion object {
            // Longer operators first where one starts another (<= before <).
            val LEVELS = listOf(listOf("||"), listOf("&&"), listOf("==", "!="), listOf("<=", ">=", "<", ">"), listOf("+", "-"), listOf("*", "/", "%"))
        }
    }
}
