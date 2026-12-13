package com.example.compiler

import kotlin.math.*

// --- Python Lexer & Parser ---

enum class PyTokenType {
    NUMBER, STRING, FSTRING, IDENT,
    DEF, RETURN, IF, ELIF, ELSE, WHILE, FOR, IN, BREAK, CONTINUE, PASS,
    AND, OR, NOT, TRUE, FALSE, NONE, LAMBDA,
    PLUS, MINUS, STAR, STAR_STAR, SLASH, SLASH_SLASH, PERCENT,
    EQ, PLUS_EQ, MINUS_EQ, STAR_EQ, SLASH_EQ, PERCENT_EQ,
    EQ_EQ, BANG_EQ, LT, LT_EQ, GT, GT_EQ,
    LPAREN, RPAREN, LBRACKET, RBRACKET, LBRACE, RBRACE,
    COMMA, COLON, DOT,
    NEWLINE, INDENT, DEDENT, EOF,
}

data class PyToken(val type: PyTokenType, val lexeme: String, val line: Int, val col: Int)

class PythonLexer(private val source: String) {
    private val keywords = mapOf(
        "def" to PyTokenType.DEF, "return" to PyTokenType.RETURN,
        "if" to PyTokenType.IF, "elif" to PyTokenType.ELIF, "else" to PyTokenType.ELSE,
        "while" to PyTokenType.WHILE, "for" to PyTokenType.FOR, "in" to PyTokenType.IN,
        "break" to PyTokenType.BREAK, "continue" to PyTokenType.CONTINUE, "pass" to PyTokenType.PASS,
        "and" to PyTokenType.AND, "or" to PyTokenType.OR, "not" to PyTokenType.NOT,
        "True" to PyTokenType.TRUE, "False" to PyTokenType.FALSE, "None" to PyTokenType.NONE,
        "lambda" to PyTokenType.LAMBDA,
    )

    fun tokenize(): List<PyToken> {
        val tokens = mutableListOf<PyToken>()
        val indentStack = ArrayDeque<Int>().apply { addLast(0) }
        val lines = source.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        var bracketDepth = 0

        for ((lineIdx, rawLine) in lines.withIndex()) {
            val lineNum = lineIdx + 1
            val stripped = rawLine.trim()
            if (stripped.isEmpty() || stripped.startsWith("#")) continue

            // Compute indentation only outside brackets
            if (bracketDepth == 0) {
                var indent = 0
                for (ch in rawLine) {
                    when (ch) {
                        ' ' -> indent++
                        '\t' -> indent += 4
                        else -> break
                    }
                }
                val top = indentStack.last()
                if (indent > top) {
                    indentStack.addLast(indent)
                    tokens += PyToken(PyTokenType.INDENT, "", lineNum, 1)
                } else {
                    while (indent < indentStack.last()) {
                        indentStack.removeLast()
                        tokens += PyToken(PyTokenType.DEDENT, "", lineNum, 1)
                    }
                    if (indent != indentStack.last()) {
                        throw CompileException(lineNum, 1, "Inconsistent indentation", "Python Lexer")
                    }
                }
            }

            var i = 0
            while (i < rawLine.length) {
                val ch = rawLine[i]
                val col = i + 1
                when {
                    ch == ' ' || ch == '\t' -> i++
                    ch == '#' -> break
                    ch == '(' -> { bracketDepth++; tokens += PyToken(PyTokenType.LPAREN, "(", lineNum, col); i++ }
                    ch == ')' -> { bracketDepth = (bracketDepth - 1).coerceAtLeast(0); tokens += PyToken(PyTokenType.RPAREN, ")", lineNum, col); i++ }
                    ch == '[' -> { bracketDepth++; tokens += PyToken(PyTokenType.LBRACKET, "[", lineNum, col); i++ }
                    ch == ']' -> { bracketDepth = (bracketDepth - 1).coerceAtLeast(0); tokens += PyToken(PyTokenType.RBRACKET, "]", lineNum, col); i++ }
                    ch == '{' -> { bracketDepth++; tokens += PyToken(PyTokenType.LBRACE, "{", lineNum, col); i++ }
                    ch == '}' -> { bracketDepth = (bracketDepth - 1).coerceAtLeast(0); tokens += PyToken(PyTokenType.RBRACE, "}", lineNum, col); i++ }
                    ch == ',' -> { tokens += PyToken(PyTokenType.COMMA, ",", lineNum, col); i++ }
                    ch == ':' -> { tokens += PyToken(PyTokenType.COLON, ":", lineNum, col); i++ }
                    ch == '.' -> { tokens += PyToken(PyTokenType.DOT, ".", lineNum, col); i++ }
                    (ch == 'f' || ch == 'F') && i + 1 < rawLine.length && (rawLine[i + 1] == '"' || rawLine[i + 1] == '\'') -> {
                        val (strVal, nextIdx) = readString(rawLine, i + 1, lineNum)
                        tokens += PyToken(PyTokenType.FSTRING, strVal, lineNum, col)
                        i = nextIdx
                    }
                    ch == '"' || ch == '\'' -> {
                        val (strVal, nextIdx) = readString(rawLine, i, lineNum)
                        tokens += PyToken(PyTokenType.STRING, strVal, lineNum, col)
                        i = nextIdx
                    }
                    ch.isDigit() -> {
                        val start = i
                        var hasDot = false
                        while (i < rawLine.length) {
                            val c = rawLine[i]
                            if (c.isDigit() || c == '_') i++
                            else if (c == '.' && !hasDot && i + 1 < rawLine.length && rawLine[i + 1].isDigit()) {
                                hasDot = true; i++
                            } else break
                        }
                        tokens += PyToken(PyTokenType.NUMBER, rawLine.substring(start, i).replace("_", ""), lineNum, col)
                    }
                    ch.isLetter() || ch == '_' -> {
                        val start = i
                        while (i < rawLine.length && (rawLine[i].isLetterOrDigit() || rawLine[i] == '_')) i++
                        val word = rawLine.substring(start, i)
                        tokens += PyToken(keywords[word] ?: PyTokenType.IDENT, word, lineNum, col)
                    }
                    else -> {
                        val two = if (i + 1 < rawLine.length) rawLine.substring(i, i + 2) else ""
                        val twoType = when (two) {
                            "**" -> PyTokenType.STAR_STAR
                            "//" -> PyTokenType.SLASH_SLASH
                            "==" -> PyTokenType.EQ_EQ
                            "!=" -> PyTokenType.BANG_EQ
                            "<=" -> PyTokenType.LT_EQ
                            ">=" -> PyTokenType.GT_EQ
                            "+=" -> PyTokenType.PLUS_EQ
                            "-=" -> PyTokenType.MINUS_EQ
                            "*=" -> PyTokenType.STAR_EQ
                            "/=" -> PyTokenType.SLASH_EQ
                            "%=" -> PyTokenType.PERCENT_EQ
                            else -> null
                        }
                        if (twoType != null) {
                            tokens += PyToken(twoType, two, lineNum, col)
                            i += 2
                        } else {
                            val oneType = when (ch) {
                                '+' -> PyTokenType.PLUS
                                '-' -> PyTokenType.MINUS
                                '*' -> PyTokenType.STAR
                                '/' -> PyTokenType.SLASH
                                '%' -> PyTokenType.PERCENT
                                '=' -> PyTokenType.EQ
                                '<' -> PyTokenType.LT
                                '>' -> PyTokenType.GT
                                else -> throw CompileException(lineNum, col, "Unexpected character '$ch'", "Python Lexer")
                            }
                            tokens += PyToken(oneType, ch.toString(), lineNum, col)
                            i++
                        }
                    }
                }
            }

            if (bracketDepth == 0) {
                tokens += PyToken(PyTokenType.NEWLINE, "\\n", lineNum, rawLine.length + 1)
            }
        }

        while (indentStack.size > 1) {
            indentStack.removeLast()
            tokens += PyToken(PyTokenType.DEDENT, "", lines.size + 1, 1)
        }
        tokens += PyToken(PyTokenType.EOF, "", lines.size + 1, 1)
        return tokens
    }

    private fun readString(line: String, startQuoteIdx: Int, lineNum: Int): Pair<String, Int> {
        val quote = line[startQuoteIdx]
        var i = startQuoteIdx + 1
        val sb = StringBuilder()
        while (i < line.length && line[i] != quote) {
            val c = line[i++]
            if (c == '\\' && i < line.length) {
                when (val esc = line[i++]) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    'r' -> sb.append('\r')
                    '\\' -> sb.append('\\')
                    '"' -> sb.append('"')
                    '\'' -> sb.append('\'')
                    else -> sb.append(esc)
                }
            } else {
                sb.append(c)
            }
        }
        if (i >= line.length) throw CompileException(lineNum, startQuoteIdx + 1, "Unterminated string literal", "Python Lexer")
        return sb.toString() to (i + 1)
    }
}

sealed interface PyStmt { val line: Int }
sealed interface PyExpr { val line: Int }

data class PyDefStmt(val name: String, val params: List<Pair<String, PyExpr?>>, val body: List<PyStmt>, override val line: Int) : PyStmt
data class PyIfStmt(val branches: List<Pair<PyExpr, List<PyStmt>>>, val elseBody: List<PyStmt>?, override val line: Int) : PyStmt
data class PyWhileStmt(val cond: PyExpr, val body: List<PyStmt>, override val line: Int) : PyStmt
data class PyForStmt(val targets: List<String>, val iterable: PyExpr, val body: List<PyStmt>, override val line: Int) : PyStmt
data class PyAssignStmt(val targets: List<PyExpr>, val op: PyTokenType, val value: PyExpr, override val line: Int) : PyStmt
data class PyReturnStmt(val value: PyExpr?, override val line: Int) : PyStmt
data class PyBreakStmt(override val line: Int) : PyStmt
data class PyContinueStmt(override val line: Int) : PyStmt
data class PyPassStmt(override val line: Int) : PyStmt
data class PyExprStmt(val expr: PyExpr, override val line: Int) : PyStmt

data class PyNumExpr(val value: Double, val isInt: Boolean, override val line: Int) : PyExpr
data class PyStrExpr(val value: String, override val line: Int) : PyExpr
data class PyFStrExpr(val template: String, override val line: Int) : PyExpr
data class PyBoolExpr(val value: Boolean, override val line: Int) : PyExpr
data class PyNoneExpr(override val line: Int) : PyExpr
data class PyIdentExpr(val name: String, override val line: Int) : PyExpr
data class PyUnaryExpr(val op: PyTokenType, val operand: PyExpr, override val line: Int) : PyExpr
data class PyBinaryExpr(val left: PyExpr, val op: String, val right: PyExpr, override val line: Int) : PyExpr
data class PyTernaryExpr(val thenExpr: PyExpr, val cond: PyExpr, val elseExpr: PyExpr, override val line: Int) : PyExpr
data class PyCallExpr(val callee: PyExpr, val args: List<PyExpr>, val kwargs: List<Pair<String, PyExpr>>, override val line: Int) : PyExpr
data class PyIndexExpr(val target: PyExpr, val index: PyExpr, override val line: Int) : PyExpr
data class PySliceExpr(val target: PyExpr, val start: PyExpr?, val stop: PyExpr?, val step: PyExpr?, override val line: Int) : PyExpr
data class PyAttrExpr(val target: PyExpr, val attr: String, override val line: Int) : PyExpr
data class PyListExpr(val elements: List<PyExpr>, override val line: Int) : PyExpr
data class PyListCompExpr(val element: PyExpr, val varName: String, val iterable: PyExpr, val condition: PyExpr?, override val line: Int) : PyExpr
data class PyDictExpr(val entries: List<Pair<PyExpr, PyExpr>>, override val line: Int) : PyExpr
data class PyTupleExpr(val elements: List<PyExpr>, override val line: Int) : PyExpr
data class PyLambdaExpr(val params: List<String>, val body: PyExpr, override val line: Int) : PyExpr

class PythonParser(private val tokens: List<PyToken>) {
    private var cur = 0

    fun parse(): List<PyStmt> {
        val stmts = mutableListOf<PyStmt>()
        skipNewlines()
        while (!isAtEnd()) {
            stmts += statement()
            skipNewlines()
        }
        return stmts
    }

    private fun statement(): PyStmt {
        return when {
            match(PyTokenType.DEF) -> defStmt()
            match(PyTokenType.IF) -> ifStmt()
            match(PyTokenType.WHILE) -> whileStmt()
            match(PyTokenType.FOR) -> forStmt()
            else -> simpleStmt()
        }
    }

    private fun defStmt(): PyDefStmt {
        val tok = previous()
        val name = consume(PyTokenType.IDENT, "Expected function name after 'def'").lexeme
        consume(PyTokenType.LPAREN, "Expected '(' after function name")
        val params = mutableListOf<Pair<String, PyExpr?>>()
        if (!check(PyTokenType.RPAREN)) {
            do {
                val pName = consume(PyTokenType.IDENT, "Expected parameter name").lexeme
                val defaultVal = if (match(PyTokenType.EQ)) expression() else null
                params += pName to defaultVal
            } while (match(PyTokenType.COMMA))
        }
        consume(PyTokenType.RPAREN, "Expected ')'")
        consume(PyTokenType.COLON, "Expected ':' after function signature")
        val body = parseSuite()
        return PyDefStmt(name, params, body, tok.line)
    }

    private fun ifStmt(): PyIfStmt {
        val tok = previous()
        val branches = mutableListOf<Pair<PyExpr, List<PyStmt>>>()
        val cond = expression()
        consume(PyTokenType.COLON, "Expected ':' after if condition")
        branches += cond to parseSuite()
        while (match(PyTokenType.ELIF)) {
            val c = expression()
            consume(PyTokenType.COLON, "Expected ':' after elif condition")
            branches += c to parseSuite()
        }
        val elseBody = if (match(PyTokenType.ELSE)) {
            consume(PyTokenType.COLON, "Expected ':' after else")
            parseSuite()
        } else null
        return PyIfStmt(branches, elseBody, tok.line)
    }

    private fun whileStmt(): PyWhileStmt {
        val tok = previous()
        val cond = expression()
        consume(PyTokenType.COLON, "Expected ':' after while condition")
        return PyWhileStmt(cond, parseSuite(), tok.line)
    }

    private fun forStmt(): PyForStmt {
        val tok = previous()
        val targets = mutableListOf<String>()
        targets += consume(PyTokenType.IDENT, "Expected loop variable name").lexeme
        while (match(PyTokenType.COMMA)) {
            targets += consume(PyTokenType.IDENT, "Expected loop variable name").lexeme
        }
        consume(PyTokenType.IN, "Expected 'in' in for loop")
        val iter = expression()
        consume(PyTokenType.COLON, "Expected ':' after for iterable")
        return PyForStmt(targets, iter, parseSuite(), tok.line)
    }

    private fun parseSuite(): List<PyStmt> {
        if (match(PyTokenType.NEWLINE)) {
            skipNewlines()
            consume(PyTokenType.INDENT, "Expected an indented block")
            val body = mutableListOf<PyStmt>()
            while (!check(PyTokenType.DEDENT) && !isAtEnd()) {
                body += statement()
                skipNewlines()
            }
            match(PyTokenType.DEDENT)
            return body
        }
        return listOf(simpleStmt())
    }

    private fun simpleStmt(): PyStmt {
        val stmt = when {
            match(PyTokenType.RETURN) -> {
                val tok = previous()
                val v = if (!check(PyTokenType.NEWLINE) && !isAtEnd()) expressionOrTuple() else null
                PyReturnStmt(v, tok.line)
            }
            match(PyTokenType.BREAK) -> PyBreakStmt(previous().line)
            match(PyTokenType.CONTINUE) -> PyContinueStmt(previous().line)
            match(PyTokenType.PASS) -> PyPassStmt(previous().line)
            else -> {
                val first = expression()
                val targets = mutableListOf(first)
                while (match(PyTokenType.COMMA)) {
                    if (check(PyTokenType.EQ) || check(PyTokenType.NEWLINE) || isAtEnd()) break
                    targets += expression()
                }
                if (match(PyTokenType.EQ, PyTokenType.PLUS_EQ, PyTokenType.MINUS_EQ, PyTokenType.STAR_EQ, PyTokenType.SLASH_EQ, PyTokenType.PERCENT_EQ)) {
                    val op = previous()
                    val rhs = expressionOrTuple()
                    PyAssignStmt(targets, op.type, rhs, op.line)
                } else {
                    val expr = if (targets.size == 1) first else PyTupleExpr(targets, first.line)
                    PyExprStmt(expr, expr.line)
                }
            }
        }
        match(PyTokenType.NEWLINE)
        return stmt
    }

    private fun expressionOrTuple(): PyExpr {
        val first = expression()
        if (!match(PyTokenType.COMMA)) return first
        val items = mutableListOf(first)
        if (!check(PyTokenType.NEWLINE) && !check(PyTokenType.RPAREN) && !isAtEnd()) {
            do {
                items += expression()
            } while (match(PyTokenType.COMMA))
        }
        return PyTupleExpr(items, first.line)
    }

    fun expression(): PyExpr {
        if (match(PyTokenType.LAMBDA)) {
            val tok = previous()
            val params = mutableListOf<String>()
            if (!check(PyTokenType.COLON)) {
                do { params += consume(PyTokenType.IDENT, "Expected lambda parameter").lexeme } while (match(PyTokenType.COMMA))
            }
            consume(PyTokenType.COLON, "Expected ':' in lambda")
            return PyLambdaExpr(params, expression(), tok.line)
        }
        val expr = orExpr()
        if (match(PyTokenType.IF)) {
            val tok = previous()
            val cond = orExpr()
            consume(PyTokenType.ELSE, "Expected 'else' in conditional expression")
            val elseExpr = expression()
            return PyTernaryExpr(expr, cond, elseExpr, tok.line)
        }
        return expr
    }

    private fun orExpr(): PyExpr {
        var left = andExpr()
        while (match(PyTokenType.OR)) left = PyBinaryExpr(left, "or", andExpr(), previous().line)
        return left
    }

    private fun andExpr(): PyExpr {
        var left = notExpr()
        while (match(PyTokenType.AND)) left = PyBinaryExpr(left, "and", notExpr(), previous().line)
        return left
    }

    private fun notExpr(): PyExpr {
        if (match(PyTokenType.NOT)) return PyUnaryExpr(PyTokenType.NOT, notExpr(), previous().line)
        return comparison()
    }

    private fun comparison(): PyExpr {
        var left = addSub()
        while (true) {
            val op = when {
                match(PyTokenType.EQ_EQ) -> "=="
                match(PyTokenType.BANG_EQ) -> "!="
                match(PyTokenType.LT) -> "<"
                match(PyTokenType.LT_EQ) -> "<="
                match(PyTokenType.GT) -> ">"
                match(PyTokenType.GT_EQ) -> ">="
                match(PyTokenType.IN) -> "in"
                check(PyTokenType.NOT) && cur + 1 < tokens.size && tokens[cur + 1].type == PyTokenType.IN -> {
                    advance(); advance(); "not in"
                }
                else -> break
            }
            left = PyBinaryExpr(left, op, addSub(), left.line)
        }
        return left
    }

    private fun addSub(): PyExpr {
        var left = mulDiv()
        while (match(PyTokenType.PLUS, PyTokenType.MINUS)) {
            val op = previous().lexeme
            left = PyBinaryExpr(left, op, mulDiv(), left.line)
        }
        return left
    }

    private fun mulDiv(): PyExpr {
        var left = unary()
        while (match(PyTokenType.STAR, PyTokenType.SLASH, PyTokenType.SLASH_SLASH, PyTokenType.PERCENT)) {
            val op = previous().lexeme
            left = PyBinaryExpr(left, op, unary(), left.line)
        }
        return left
    }

    private fun unary(): PyExpr {
        if (match(PyTokenType.MINUS, PyTokenType.PLUS)) {
            val tok = previous()
            return PyUnaryExpr(tok.type, unary(), tok.line)
        }
        return power()
    }

    private fun power(): PyExpr {
        val base = postfix()
        if (match(PyTokenType.STAR_STAR)) {
            return PyBinaryExpr(base, "**", unary(), previous().line)
        }
        return base
    }

    private fun postfix(): PyExpr {
        var expr = primary()
        while (true) {
            expr = when {
                match(PyTokenType.LPAREN) -> {
                    val tok = previous()
                    val args = mutableListOf<PyExpr>()
                    val kwargs = mutableListOf<Pair<String, PyExpr>>()
                    if (!check(PyTokenType.RPAREN)) {
                        do {
                            if (check(PyTokenType.RPAREN)) break
                            if (check(PyTokenType.IDENT) && cur + 1 < tokens.size && tokens[cur + 1].type == PyTokenType.EQ) {
                                val k = advance().lexeme
                                advance()
                                kwargs += k to expression()
                            } else {
                                args += expression()
                            }
                        } while (match(PyTokenType.COMMA))
                    }
                    consume(PyTokenType.RPAREN, "Expected ')' after arguments")
                    PyCallExpr(expr, args, kwargs, tok.line)
                }
                match(PyTokenType.LBRACKET) -> {
                    val tok = previous()
                    var start: PyExpr? = null
                    var isSlice = false
                    if (!check(PyTokenType.COLON)) {
                        start = expression()
                    }
                    if (match(PyTokenType.COLON)) {
                        isSlice = true
                        val stop = if (!check(PyTokenType.COLON) && !check(PyTokenType.RBRACKET)) expression() else null
                        val step = if (match(PyTokenType.COLON) && !check(PyTokenType.RBRACKET)) expression() else null
                        consume(PyTokenType.RBRACKET, "Expected ']' after slice")
                        PySliceExpr(expr, start, stop, step, tok.line)
                    } else {
                        consume(PyTokenType.RBRACKET, "Expected ']' after index")
                        PyIndexExpr(expr, start ?: PyNoneExpr(tok.line), tok.line)
                    }
                }
                match(PyTokenType.DOT) -> {
                    val tok = previous()
                    val attr = consume(PyTokenType.IDENT, "Expected attribute name after '.'").lexeme
                    PyAttrExpr(expr, attr, tok.line)
                }
                else -> return expr
            }
        }
    }

    private fun primary(): PyExpr {
        val tok = peek()
        return when {
            match(PyTokenType.NUMBER) -> {
                val isInt = !tok.lexeme.contains('.')
                PyNumExpr(tok.lexeme.toDouble(), isInt, tok.line)
            }
            match(PyTokenType.STRING) -> PyStrExpr(tok.lexeme, tok.line)
            match(PyTokenType.FSTRING) -> PyFStrExpr(tok.lexeme, tok.line)
            match(PyTokenType.TRUE) -> PyBoolExpr(true, tok.line)
            match(PyTokenType.FALSE) -> PyBoolExpr(false, tok.line)
            match(PyTokenType.NONE) -> PyNoneExpr(tok.line)
            match(PyTokenType.IDENT) -> PyIdentExpr(tok.lexeme, tok.line)
            match(PyTokenType.LPAREN) -> {
                if (match(PyTokenType.RPAREN)) return PyTupleExpr(emptyList(), tok.line)
                val first = expression()
                if (match(PyTokenType.COMMA)) {
                    val elems = mutableListOf(first)
                    if (!check(PyTokenType.RPAREN)) {
                        do {
                            if (check(PyTokenType.RPAREN)) break
                            elems += expression()
                        } while (match(PyTokenType.COMMA))
                    }
                    consume(PyTokenType.RPAREN, "Expected ')'")
                    PyTupleExpr(elems, tok.line)
                } else {
                    consume(PyTokenType.RPAREN, "Expected ')'")
                    first
                }
            }
            match(PyTokenType.LBRACKET) -> {
                if (match(PyTokenType.RBRACKET)) return PyListExpr(emptyList(), tok.line)
                val first = expression()
                if (match(PyTokenType.FOR)) {
                    val varName = consume(PyTokenType.IDENT, "Expected comprehension variable").lexeme
                    consume(PyTokenType.IN, "Expected 'in' in list comprehension")
                    val iter = orExpr()
                    val cond = if (match(PyTokenType.IF)) expression() else null
                    consume(PyTokenType.RBRACKET, "Expected ']' after comprehension")
                    PyListCompExpr(first, varName, iter, cond, tok.line)
                } else {
                    val elems = mutableListOf(first)
                    while (match(PyTokenType.COMMA)) {
                        if (check(PyTokenType.RBRACKET)) break
                        elems += expression()
                    }
                    consume(PyTokenType.RBRACKET, "Expected ']'")
                    PyListExpr(elems, tok.line)
                }
            }
            match(PyTokenType.LBRACE) -> {
                val entries = mutableListOf<Pair<PyExpr, PyExpr>>()
                if (!check(PyTokenType.RBRACE)) {
                    do {
                        if (check(PyTokenType.RBRACE)) break
                        val k = expression()
                        consume(PyTokenType.COLON, "Expected ':' in dict literal")
                        val v = expression()
                        entries += k to v
                    } while (match(PyTokenType.COMMA))
                }
                consume(PyTokenType.RBRACE, "Expected '}'")
                PyDictExpr(entries, tok.line)
            }
            else -> throw CompileException(tok.line, tok.col, "Unexpected token '${tok.lexeme.ifEmpty { tok.type.name }}'", "Python Parser")
        }
    }

    private fun skipNewlines() {
        while (match(PyTokenType.NEWLINE)) { /* skip */ }
    }

    private fun match(vararg types: PyTokenType): Boolean {
        for (t in types) if (check(t)) { advance(); return true }
        return false
    }

    private fun check(type: PyTokenType): Boolean = !isAtEnd() && peek().type == type
    private fun advance(): PyToken { if (!isAtEnd()) cur++; return previous() }
    private fun isAtEnd(): Boolean = peek().type == PyTokenType.EOF
    private fun peek(): PyToken = tokens[cur]
    private fun previous(): PyToken = tokens[cur - 1]
    private fun consume(type: PyTokenType, msg: String): PyToken {
        if (check(type)) return advance()
        val tok = peek()
        throw CompileException(tok.line, tok.col, msg, "Python Parser")
    }
}
