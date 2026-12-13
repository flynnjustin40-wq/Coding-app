package com.example.compiler

enum class CppTokenType {
    NUMBER, STRING, CHAR, IDENT,
    INT, LONG, DOUBLE, FLOAT, BOOL, VOID, AUTO, STRING_TYPE, VECTOR, CONST,
    IF, ELSE, FOR, WHILE, DO, RETURN, BREAK, CONTINUE, TRUE, FALSE, USING, NAMESPACE,
    PLUS, MINUS, STAR, SLASH, PERCENT,
    PLUS_PLUS, MINUS_MINUS,
    EQ, PLUS_EQ, MINUS_EQ, STAR_EQ, SLASH_EQ, PERCENT_EQ,
    EQ_EQ, BANG_EQ, LT, LT_EQ, GT, GT_EQ,
    AND_AND, OR_OR, BANG,
    SHL, SHR, AMP, PIPE, CARET,
    LPAREN, RPAREN, LBRACE, RBRACE, LBRACKET, RBRACKET,
    COMMA, SEMICOLON, COLON, COLON_COLON, DOT, QUESTION, EOF,
}

data class CppToken(val type: CppTokenType, val lexeme: String, val line: Int, val col: Int)

class CppLexer(private val source: String) {
    private var pos = 0
    private var line = 1
    private var col = 1

    private val keywords = mapOf(
        "int" to CppTokenType.INT, "long" to CppTokenType.LONG,
        "double" to CppTokenType.DOUBLE, "float" to CppTokenType.FLOAT,
        "bool" to CppTokenType.BOOL, "char" to CppTokenType.INT,
        "void" to CppTokenType.VOID, "auto" to CppTokenType.AUTO,
        "string" to CppTokenType.STRING_TYPE, "vector" to CppTokenType.VECTOR,
        "const" to CppTokenType.CONST, "size_t" to CppTokenType.LONG,
        "if" to CppTokenType.IF, "else" to CppTokenType.ELSE,
        "for" to CppTokenType.FOR, "while" to CppTokenType.WHILE, "do" to CppTokenType.DO,
        "return" to CppTokenType.RETURN, "break" to CppTokenType.BREAK, "continue" to CppTokenType.CONTINUE,
        "true" to CppTokenType.TRUE, "false" to CppTokenType.FALSE,
        "using" to CppTokenType.USING, "namespace" to CppTokenType.NAMESPACE,
    )

    fun tokenize(): List<CppToken> {
        val tokens = mutableListOf<CppToken>()
        while (!isAtEnd()) {
            skipWhitespaceCommentsAndPreprocessor()
            if (isAtEnd()) break

            val sl = line
            val sc = col
            val ch = advance()
            when (ch) {
                '(' -> tokens += CppToken(CppTokenType.LPAREN, "(", sl, sc)
                ')' -> tokens += CppToken(CppTokenType.RPAREN, ")", sl, sc)
                '{' -> tokens += CppToken(CppTokenType.LBRACE, "{", sl, sc)
                '}' -> tokens += CppToken(CppTokenType.RBRACE, "}", sl, sc)
                '[' -> tokens += CppToken(CppTokenType.LBRACKET, "[", sl, sc)
                ']' -> tokens += CppToken(CppTokenType.RBRACKET, "]", sl, sc)
                ',' -> tokens += CppToken(CppTokenType.COMMA, ",", sl, sc)
                ';' -> tokens += CppToken(CppTokenType.SEMICOLON, ";", sl, sc)
                '.' -> tokens += CppToken(CppTokenType.DOT, ".", sl, sc)
                '?' -> tokens += CppToken(CppTokenType.QUESTION, "?", sl, sc)
                '^' -> tokens += CppToken(CppTokenType.CARET, "^", sl, sc)
                ':' -> {
                    if (match(':')) tokens += CppToken(CppTokenType.COLON_COLON, "::", sl, sc)
                    else tokens += CppToken(CppTokenType.COLON, ":", sl, sc)
                }
                '+' -> when {
                    match('+') -> tokens += CppToken(CppTokenType.PLUS_PLUS, "++", sl, sc)
                    match('=') -> tokens += CppToken(CppTokenType.PLUS_EQ, "+=", sl, sc)
                    else -> tokens += CppToken(CppTokenType.PLUS, "+", sl, sc)
                }
                '-' -> when {
                    match('-') -> tokens += CppToken(CppTokenType.MINUS_MINUS, "--", sl, sc)
                    match('=') -> tokens += CppToken(CppTokenType.MINUS_EQ, "-=", sl, sc)
                    else -> tokens += CppToken(CppTokenType.MINUS, "-", sl, sc)
                }
                '*' -> {
                    if (match('=')) tokens += CppToken(CppTokenType.STAR_EQ, "*=", sl, sc)
                    else tokens += CppToken(CppTokenType.STAR, "*", sl, sc)
                }
                '/' -> {
                    if (match('=')) tokens += CppToken(CppTokenType.SLASH_EQ, "/=", sl, sc)
                    else tokens += CppToken(CppTokenType.SLASH, "/", sl, sc)
                }
                '%' -> {
                    if (match('=')) tokens += CppToken(CppTokenType.PERCENT_EQ, "%=", sl, sc)
                    else tokens += CppToken(CppTokenType.PERCENT, "%", sl, sc)
                }
                '=' -> {
                    if (match('=')) tokens += CppToken(CppTokenType.EQ_EQ, "==", sl, sc)
                    else tokens += CppToken(CppTokenType.EQ, "=", sl, sc)
                }
                '!' -> {
                    if (match('=')) tokens += CppToken(CppTokenType.BANG_EQ, "!=", sl, sc)
                    else tokens += CppToken(CppTokenType.BANG, "!", sl, sc)
                }
                '<' -> when {
                    match('<') -> tokens += CppToken(CppTokenType.SHL, "<<", sl, sc)
                    match('=') -> tokens += CppToken(CppTokenType.LT_EQ, "<=", sl, sc)
                    else -> tokens += CppToken(CppTokenType.LT, "<", sl, sc)
                }
                '>' -> when {
                    match('>') -> tokens += CppToken(CppTokenType.SHR, ">>", sl, sc)
                    match('=') -> tokens += CppToken(CppTokenType.GT_EQ, ">=", sl, sc)
                    else -> tokens += CppToken(CppTokenType.GT, ">", sl, sc)
                }
                '&' -> {
                    if (match('&')) tokens += CppToken(CppTokenType.AND_AND, "&&", sl, sc)
                    else tokens += CppToken(CppTokenType.AMP, "&", sl, sc)
                }
                '|' -> {
                    if (match('|')) tokens += CppToken(CppTokenType.OR_OR, "||", sl, sc)
                    else tokens += CppToken(CppTokenType.PIPE, "|", sl, sc)
                }
                '"' -> tokens += readString(sl, sc)
                '\'' -> tokens += readChar(sl, sc)
                else -> when {
                    ch.isDigit() -> tokens += readNumber(ch, sl, sc)
                    ch.isLetter() || ch == '_' -> tokens += readIdent(ch, sl, sc)
                    else -> throw CompileException(sl, sc, "Unexpected character '$ch'", "C++ Lexer")
                }
            }
        }
        tokens += CppToken(CppTokenType.EOF, "", line, col)
        return tokens
    }

    private fun skipWhitespaceCommentsAndPreprocessor() {
        while (!isAtEnd()) {
            when (peek()) {
                ' ', '\r', '\t', '\n' -> advance()
                '#' -> while (!isAtEnd() && peek() != '\n') advance()
                '/' -> {
                    if (peekNext() == '/') {
                        while (!isAtEnd() && peek() != '\n') advance()
                    } else if (peekNext() == '*') {
                        advance(); advance()
                        while (!isAtEnd() && !(peek() == '*' && peekNext() == '/')) advance()
                        if (!isAtEnd()) { advance(); advance() }
                    } else return
                }
                else -> return
            }
        }
    }

    private fun readString(sl: Int, sc: Int): CppToken {
        val sb = StringBuilder()
        while (!isAtEnd() && peek() != '"') {
            val c = advance()
            if (c == '\\' && !isAtEnd()) {
                when (val esc = advance()) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    'r' -> sb.append('\r')
                    '\\' -> sb.append('\\')
                    '"' -> sb.append('"')
                    else -> sb.append(esc)
                }
            } else sb.append(c)
        }
        if (isAtEnd()) throw CompileException(sl, sc, "Unterminated string literal", "C++ Lexer")
        advance()
        return CppToken(CppTokenType.STRING, sb.toString(), sl, sc)
    }

    private fun readChar(sl: Int, sc: Int): CppToken {
        val c = if (peek() == '\\') {
            advance()
            when (val esc = advance()) {
                'n' -> '\n'; 't' -> '\t'; else -> esc
            }
        } else advance()
        if (!match('\'')) throw CompileException(sl, sc, "Unterminated char literal", "C++ Lexer")
        return CppToken(CppTokenType.CHAR, c.toString(), sl, sc)
    }

    private fun readNumber(first: Char, sl: Int, sc: Int): CppToken {
        val sb = StringBuilder().append(first)
        var hasDot = false
        while (!isAtEnd()) {
            val c = peek()
            if (c.isDigit()) sb.append(advance())
            else if (c == '.' && !hasDot && peekNext().isDigit()) { hasDot = true; sb.append(advance()) }
            else if (c == 'f' || c == 'F' || c == 'L' || c == 'l' || c == 'u' || c == 'U') advance()
            else break
        }
        return CppToken(CppTokenType.NUMBER, sb.toString(), sl, sc)
    }

    private fun readIdent(first: Char, sl: Int, sc: Int): CppToken {
        val sb = StringBuilder().append(first)
        while (!isAtEnd() && (peek().isLetterOrDigit() || peek() == '_')) sb.append(advance())
        val text = sb.toString()
        return CppToken(keywords[text] ?: CppTokenType.IDENT, text, sl, sc)
    }

    private fun isAtEnd() = pos >= source.length
    private fun peek() = if (isAtEnd()) '\u0000' else source[pos]
    private fun peekNext() = if (pos + 1 >= source.length) '\u0000' else source[pos + 1]
    private fun advance(): Char {
        val c = source[pos++]
        if (c == '\n') { line++; col = 1 } else col++
        return c
    }

    private fun match(expected: Char): Boolean {
        if (isAtEnd() || source[pos] != expected) return false
        advance(); return true
    }
}

sealed interface CppStmt { val line: Int }
sealed interface CppExpr { val line: Int }

data class CppProgram(val functions: List<CppFnDecl>, val globals: List<CppStmt>)
data class CppParam(val typeName: String, val name: String, val isRef: Boolean = false)
data class CppFnDecl(val returnType: String, val name: String, val params: List<CppParam>, val body: List<CppStmt>, override val line: Int) : CppStmt
data class CppVarDecl(val typeName: String, val vars: List<Pair<String, CppExpr?>>, override val line: Int) : CppStmt
data class CppBlockStmt(val stmts: List<CppStmt>, override val line: Int) : CppStmt
data class CppIfStmt(val cond: CppExpr, val thenBranch: CppStmt, val elseBranch: CppStmt?, override val line: Int) : CppStmt
data class CppWhileStmt(val cond: CppExpr, val body: CppStmt, override val line: Int) : CppStmt
data class CppDoWhileStmt(val body: CppStmt, val cond: CppExpr, override val line: Int) : CppStmt
data class CppForStmt(val init: CppStmt?, val cond: CppExpr?, val inc: CppExpr?, val body: CppStmt, override val line: Int) : CppStmt
data class CppRangeForStmt(val varName: String, val iterable: CppExpr, val body: CppStmt, override val line: Int) : CppStmt
data class CppReturnStmt(val value: CppExpr?, override val line: Int) : CppStmt
data class CppBreakStmt(override val line: Int) : CppStmt
data class CppContinueStmt(override val line: Int) : CppStmt
data class CppExprStmt(val expr: CppExpr, override val line: Int) : CppStmt

data class CppNumExpr(val value: Double, val isInt: Boolean, override val line: Int) : CppExpr
data class CppStrExpr(val value: String, override val line: Int) : CppExpr
data class CppBoolExpr(val value: Boolean, override val line: Int) : CppExpr
data class CppIdentExpr(val name: String, override val line: Int) : CppExpr
data class CppUnaryExpr(val op: CppTokenType, val operand: CppExpr, val isPostfix: Boolean = false, override val line: Int) : CppExpr
data class CppBinaryExpr(val left: CppExpr, val op: CppTokenType, val right: CppExpr, override val line: Int) : CppExpr
data class CppTernaryExpr(val cond: CppExpr, val thenExpr: CppExpr, val elseExpr: CppExpr, override val line: Int) : CppExpr
data class CppAssignExpr(val target: CppExpr, val op: CppTokenType, val value: CppExpr, override val line: Int) : CppExpr
data class CppCallExpr(val callee: CppExpr, val args: List<CppExpr>, override val line: Int) : CppExpr
data class CppIndexExpr(val target: CppExpr, val index: CppExpr, override val line: Int) : CppExpr
data class CppMemberExpr(val target: CppExpr, val member: String, override val line: Int) : CppExpr
data class CppInitListExpr(val elements: List<CppExpr>, override val line: Int) : CppExpr

class CppParser(private val tokens: List<CppToken>) {
    private var cur = 0

    fun parse(): CppProgram {
        val functions = mutableListOf<CppFnDecl>()
        val globals = mutableListOf<CppStmt>()
        while (!isAtEnd()) {
            if (match(CppTokenType.USING)) {
                while (!isAtEnd() && !match(CppTokenType.SEMICOLON)) advance()
                continue
            }
            if (isTypeStart()) {
                val saved = cur
                val typeName = parseType()
                if (check(CppTokenType.IDENT) && peekAt(1).type == CppTokenType.LPAREN) {
                    val nameTok = advance()
                    consume(CppTokenType.LPAREN, "Expected '('")
                    val params = mutableListOf<CppParam>()
                    if (!check(CppTokenType.RPAREN)) {
                        do {
                            val pType = parseType()
                            val isRef = match(CppTokenType.AMP)
                            val pName = consume(CppTokenType.IDENT, "Expected parameter name").lexeme
                            params += CppParam(pType, pName, isRef)
                        } while (match(CppTokenType.COMMA))
                    }
                    consume(CppTokenType.RPAREN, "Expected ')'")
                    if (match(CppTokenType.SEMICOLON)) continue // forward declaration
                    consume(CppTokenType.LBRACE, "Expected '{' for function body")
                    val body = parseBlockBody()
                    functions += CppFnDecl(typeName, nameTok.lexeme, params, body, nameTok.line)
                } else {
                    cur = saved
                    globals += parseVarDecl()
                }
            } else {
                globals += statement()
            }
        }
        return CppProgram(functions, globals)
    }

    private fun isTypeStart(): Boolean {
        val t = peek().type
        if (t in setOf(
                CppTokenType.CONST, CppTokenType.INT, CppTokenType.LONG, CppTokenType.DOUBLE,
                CppTokenType.FLOAT, CppTokenType.BOOL, CppTokenType.VOID, CppTokenType.AUTO,
                CppTokenType.STRING_TYPE, CppTokenType.VECTOR
            )
        ) return true
        // std::string or std::vector<...>
        if (t == CppTokenType.IDENT && peek().lexeme == "std" && peekAt(1).type == CppTokenType.COLON_COLON) {
            val next = peekAt(2).type
            return next == CppTokenType.STRING_TYPE || next == CppTokenType.VECTOR
        }
        return false
    }

    private fun parseType(): String {
        val sb = StringBuilder()
        while (match(CppTokenType.CONST)) { /* skip const qualifier */ }
        if (check(CppTokenType.IDENT) && peek().lexeme == "std" && peekAt(1).type == CppTokenType.COLON_COLON) {
            advance(); advance()
        }
        val base = advance()
        sb.append(base.lexeme)
        if (base.type == CppTokenType.LONG && match(CppTokenType.LONG)) {
            sb.append(" long")
        }
        if (match(CppTokenType.LT)) {
            sb.append("<").append(parseType())
            while (match(CppTokenType.COMMA)) sb.append(",").append(parseType())
            consume(CppTokenType.GT, "Expected '>' in template type")
            sb.append(">")
        }
        match(CppTokenType.AMP) // ignore reference qualifier on var decls
        return sb.toString()
    }

    private fun parseVarDecl(consumeSemi: Boolean = true): CppVarDecl {
        val startLine = peek().line
        val typeName = parseType()
        val vars = mutableListOf<Pair<String, CppExpr?>>()
        do {
            val name = consume(CppTokenType.IDENT, "Expected variable name").lexeme
            val init: CppExpr? = when {
                match(CppTokenType.EQ) -> parseInitializer()
                match(CppTokenType.LBRACE) -> parseInitList(previous().line)
                match(CppTokenType.LPAREN) -> {
                    val args = mutableListOf<CppExpr>()
                    if (!check(CppTokenType.RPAREN)) {
                        do { args += expression() } while (match(CppTokenType.COMMA))
                    }
                    consume(CppTokenType.RPAREN, "Expected ')'")
                    if (args.size == 1) args[0] else CppInitListExpr(args, startLine)
                }
                else -> null
            }
            vars += name to init
        } while (match(CppTokenType.COMMA))
        if (consumeSemi) consume(CppTokenType.SEMICOLON, "Expected ';' after variable declaration")
        return CppVarDecl(typeName, vars, startLine)
    }

    private fun parseInitializer(): CppExpr {
        return if (match(CppTokenType.LBRACE)) parseInitList(previous().line) else expression()
    }

    private fun parseInitList(line: Int): CppInitListExpr {
        val elems = mutableListOf<CppExpr>()
        if (!check(CppTokenType.RBRACE)) {
            do {
                if (check(CppTokenType.RBRACE)) break
                elems += parseInitializer()
            } while (match(CppTokenType.COMMA))
        }
        consume(CppTokenType.RBRACE, "Expected '}' after initializer list")
        return CppInitListExpr(elems, line)
    }

    private fun parseBlockBody(): List<CppStmt> {
        val stmts = mutableListOf<CppStmt>()
        while (!check(CppTokenType.RBRACE) && !isAtEnd()) stmts += statement()
        consume(CppTokenType.RBRACE, "Expected '}'")
        return stmts
    }

    private fun statement(): CppStmt {
        return when {
            match(CppTokenType.LBRACE) -> CppBlockStmt(parseBlockBody(), previous().line)
            match(CppTokenType.IF) -> {
                val tok = previous()
                consume(CppTokenType.LPAREN, "Expected '(' after 'if'")
                val cond = expression()
                consume(CppTokenType.RPAREN, "Expected ')'")
                val thenB = statement()
                val elseB = if (match(CppTokenType.ELSE)) statement() else null
                CppIfStmt(cond, thenB, elseB, tok.line)
            }
            match(CppTokenType.WHILE) -> {
                val tok = previous()
                consume(CppTokenType.LPAREN, "Expected '(' after 'while'")
                val cond = expression()
                consume(CppTokenType.RPAREN, "Expected ')'")
                CppWhileStmt(cond, statement(), tok.line)
            }
            match(CppTokenType.DO) -> {
                val tok = previous()
                val body = statement()
                consume(CppTokenType.WHILE, "Expected 'while' after do-block")
                consume(CppTokenType.LPAREN, "Expected '('")
                val cond = expression()
                consume(CppTokenType.RPAREN, "Expected ')'")
                consume(CppTokenType.SEMICOLON, "Expected ';' after do-while")
                CppDoWhileStmt(body, cond, tok.line)
            }
            match(CppTokenType.FOR) -> parseForStmt(previous().line)
            match(CppTokenType.RETURN) -> {
                val tok = previous()
                val v = if (!check(CppTokenType.SEMICOLON)) expression() else null
                consume(CppTokenType.SEMICOLON, "Expected ';' after return")
                CppReturnStmt(v, tok.line)
            }
            match(CppTokenType.BREAK) -> {
                val tok = previous()
                consume(CppTokenType.SEMICOLON, "Expected ';'")
                CppBreakStmt(tok.line)
            }
            match(CppTokenType.CONTINUE) -> {
                val tok = previous()
                consume(CppTokenType.SEMICOLON, "Expected ';'")
                CppContinueStmt(tok.line)
            }
            isTypeStart() -> parseVarDecl()
            else -> {
                val expr = expression()
                consume(CppTokenType.SEMICOLON, "Expected ';' after statement")
                CppExprStmt(expr, expr.line)
            }
        }
    }

    private fun parseForStmt(line: Int): CppStmt {
        consume(CppTokenType.LPAREN, "Expected '(' after 'for'")
        // Check for range-based for: for (auto x : vec)
        if (isTypeStart()) {
            val saved = cur
            parseType()
            if (check(CppTokenType.IDENT) && peekAt(1).type == CppTokenType.COLON) {
                val varName = advance().lexeme
                advance() // ':'
                val iter = expression()
                consume(CppTokenType.RPAREN, "Expected ')' after range-for")
                return CppRangeForStmt(varName, iter, statement(), line)
            }
            cur = saved
        }
        val init: CppStmt? = when {
            match(CppTokenType.SEMICOLON) -> null
            isTypeStart() -> parseVarDecl(consumeSemi = true)
            else -> {
                val e = expression()
                consume(CppTokenType.SEMICOLON, "Expected ';'")
                CppExprStmt(e, e.line)
            }
        }
        val cond = if (!check(CppTokenType.SEMICOLON)) expression() else null
        consume(CppTokenType.SEMICOLON, "Expected ';' after for condition")
        val inc = if (!check(CppTokenType.RPAREN)) expression() else null
        consume(CppTokenType.RPAREN, "Expected ')' after for header")
        return CppForStmt(init, cond, inc, statement(), line)
    }

    private fun expression(): CppExpr = assignment()

    private fun assignment(): CppExpr {
        val left = ternary()
        if (match(CppTokenType.EQ, CppTokenType.PLUS_EQ, CppTokenType.MINUS_EQ, CppTokenType.STAR_EQ, CppTokenType.SLASH_EQ, CppTokenType.PERCENT_EQ)) {
            val op = previous()
            return CppAssignExpr(left, op.type, assignment(), op.line)
        }
        return left
    }

    private fun ternary(): CppExpr {
        val cond = orExpr()
        if (match(CppTokenType.QUESTION)) {
            val thenE = expression()
            consume(CppTokenType.COLON, "Expected ':' in ternary expression")
            return CppTernaryExpr(cond, thenE, ternary(), cond.line)
        }
        return cond
    }

    private fun orExpr(): CppExpr {
        var left = andExpr()
        while (match(CppTokenType.OR_OR)) left = CppBinaryExpr(left, CppTokenType.OR_OR, andExpr(), left.line)
        return left
    }

    private fun andExpr(): CppExpr {
        var left = equality()
        while (match(CppTokenType.AND_AND)) left = CppBinaryExpr(left, CppTokenType.AND_AND, equality(), left.line)
        return left
    }

    private fun equality(): CppExpr {
        var left = comparison()
        while (match(CppTokenType.EQ_EQ, CppTokenType.BANG_EQ)) {
            val op = previous().type
            left = CppBinaryExpr(left, op, comparison(), left.line)
        }
        return left
    }

    private fun comparison(): CppExpr {
        var left = shift()
        while (match(CppTokenType.LT, CppTokenType.LT_EQ, CppTokenType.GT, CppTokenType.GT_EQ)) {
            val op = previous().type
            left = CppBinaryExpr(left, op, shift(), left.line)
        }
        return left
    }

    private fun shift(): CppExpr {
        var left = addSub()
        while (match(CppTokenType.SHL, CppTokenType.SHR)) {
            val op = previous().type
            left = CppBinaryExpr(left, op, addSub(), left.line)
        }
        return left
    }

    private fun addSub(): CppExpr {
        var left = mulDiv()
        while (match(CppTokenType.PLUS, CppTokenType.MINUS)) {
            val op = previous().type
            left = CppBinaryExpr(left, op, mulDiv(), left.line)
        }
        return left
    }

    private fun mulDiv(): CppExpr {
        var left = unary()
        while (match(CppTokenType.STAR, CppTokenType.SLASH, CppTokenType.PERCENT)) {
            val op = previous().type
            left = CppBinaryExpr(left, op, unary(), left.line)
        }
        return left
    }

    private fun unary(): CppExpr {
        if (match(CppTokenType.BANG, CppTokenType.MINUS, CppTokenType.PLUS, CppTokenType.PLUS_PLUS, CppTokenType.MINUS_MINUS)) {
            val op = previous()
            return CppUnaryExpr(op.type, unary(), isPostfix = false, line = op.line)
        }
        return postfix()
    }

    private fun postfix(): CppExpr {
        var expr = primary()
        while (true) {
            expr = when {
                match(CppTokenType.LPAREN) -> {
                    val tok = previous()
                    val args = mutableListOf<CppExpr>()
                    if (!check(CppTokenType.RPAREN)) {
                        do { args += expression() } while (match(CppTokenType.COMMA))
                    }
                    consume(CppTokenType.RPAREN, "Expected ')' after call arguments")
                    CppCallExpr(expr, args, tok.line)
                }
                match(CppTokenType.LBRACKET) -> {
                    val tok = previous()
                    val idx = expression()
                    consume(CppTokenType.RBRACKET, "Expected ']'")
                    CppIndexExpr(expr, idx, tok.line)
                }
                match(CppTokenType.DOT) -> {
                    val tok = previous()
                    val member = consume(CppTokenType.IDENT, "Expected member name").lexeme
                    CppMemberExpr(expr, member, tok.line)
                }
                match(CppTokenType.PLUS_PLUS, CppTokenType.MINUS_MINUS) -> {
                    val op = previous()
                    CppUnaryExpr(op.type, expr, isPostfix = true, line = op.line)
                }
                else -> return expr
            }
        }
    }

    private fun primary(): CppExpr {
        val tok = peek()
        return when {
            match(CppTokenType.NUMBER) -> CppNumExpr(tok.lexeme.toDouble(), !tok.lexeme.contains('.'), tok.line)
            match(CppTokenType.STRING) -> CppStrExpr(tok.lexeme, tok.line)
            match(CppTokenType.CHAR) -> CppStrExpr(tok.lexeme, tok.line)
            match(CppTokenType.TRUE) -> CppBoolExpr(true, tok.line)
            match(CppTokenType.FALSE) -> CppBoolExpr(false, tok.line)
            match(CppTokenType.LBRACE) -> parseInitList(tok.line)
            match(CppTokenType.LPAREN) -> {
                val e = expression()
                consume(CppTokenType.RPAREN, "Expected ')'")
                e
            }
            match(CppTokenType.IDENT) -> {
                var name = tok.lexeme
                if (name == "std" && match(CppTokenType.COLON_COLON)) {
                    name = advance().lexeme
                }
                CppIdentExpr(name, tok.line)
            }
            else -> throw CompileException(tok.line, tok.col, "Unexpected token '${tok.lexeme.ifEmpty { "EOF" }}'", "C++ Parser")
        }
    }

    private fun match(vararg types: CppTokenType): Boolean {
        for (t in types) if (check(t)) { advance(); return true }
        return false
    }

    private fun check(type: CppTokenType) = !isAtEnd() && peek().type == type
    private fun advance(): CppToken { if (!isAtEnd()) cur++; return previous() }
    private fun isAtEnd() = peek().type == CppTokenType.EOF
    private fun peek() = tokens[cur]
    private fun peekAt(offset: Int) = tokens[(cur + offset).coerceAtMost(tokens.lastIndex)]
    private fun previous() = tokens[cur - 1]
    private fun consume(type: CppTokenType, msg: String): CppToken {
        if (check(type)) return advance()
        val t = peek()
        throw CompileException(t.line, t.col, msg, "C++ Parser")
    }
}
