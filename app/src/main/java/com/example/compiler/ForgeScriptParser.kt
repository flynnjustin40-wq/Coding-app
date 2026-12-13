package com.example.compiler

sealed interface FsStmt {
    val line: Int
}

sealed interface FsExpr {
    val line: Int
}

data class FsProgram(val statements: List<FsStmt>)

data class FsFnDecl(
    val name: String,
    val params: List<String>,
    val body: List<FsStmt>,
    override val line: Int,
) : FsStmt

data class FsVarDecl(
    val name: String,
    val initializer: FsExpr?,
    override val line: Int,
) : FsStmt

data class FsBlockStmt(val statements: List<FsStmt>, override val line: Int) : FsStmt
data class FsIfStmt(val condition: FsExpr, val thenBranch: FsStmt, val elseBranch: FsStmt?, override val line: Int) : FsStmt
data class FsWhileStmt(val condition: FsExpr, val body: FsStmt, override val line: Int) : FsStmt
data class FsForStmt(
    val init: FsStmt?,
    val condition: FsExpr?,
    val increment: FsExpr?,
    val body: FsStmt,
    override val line: Int,
) : FsStmt

data class FsReturnStmt(val value: FsExpr?, override val line: Int) : FsStmt
data class FsBreakStmt(override val line: Int) : FsStmt
data class FsContinueStmt(override val line: Int) : FsStmt
data class FsExprStmt(val expr: FsExpr, override val line: Int) : FsStmt

data class FsNumberExpr(val value: Double, override val line: Int) : FsExpr
data class FsStringExpr(val value: String, override val line: Int) : FsExpr
data class FsBoolExpr(val value: Boolean, override val line: Int) : FsExpr
data class FsNullExpr(override val line: Int) : FsExpr
data class FsIdentExpr(val name: String, override val line: Int) : FsExpr
data class FsUnaryExpr(val op: FsTokenType, val operand: FsExpr, override val line: Int) : FsExpr
data class FsBinaryExpr(val left: FsExpr, val op: FsTokenType, val right: FsExpr, override val line: Int) : FsExpr
data class FsAssignExpr(val target: FsExpr, val op: FsTokenType, val value: FsExpr, override val line: Int) : FsExpr
data class FsCallExpr(val callee: FsExpr, val args: List<FsExpr>, override val line: Int) : FsExpr
data class FsIndexExpr(val target: FsExpr, val index: FsExpr, override val line: Int) : FsExpr
data class FsMemberExpr(val target: FsExpr, val member: String, override val line: Int) : FsExpr
data class FsArrayExpr(val elements: List<FsExpr>, override val line: Int) : FsExpr
data class FsMapExpr(val entries: List<Pair<String, FsExpr>>, override val line: Int) : FsExpr

class ForgeScriptParser(private val tokens: List<FsToken>) {
    private var current = 0

    fun parse(): FsProgram {
        val stmts = mutableListOf<FsStmt>()
        while (!isAtEnd()) {
            stmts += declaration()
        }
        return FsProgram(stmts)
    }

    private fun declaration(): FsStmt {
        return when {
            match(FsTokenType.FN) -> fnDeclaration()
            match(FsTokenType.LET, FsTokenType.VAR, FsTokenType.CONST) -> varDeclaration()
            else -> statement()
        }
    }

    private fun fnDeclaration(): FsFnDecl {
        val fnToken = previous()
        val name = consume(FsTokenType.IDENTIFIER, "Expected function name after 'fn'").lexeme
        consume(FsTokenType.LPAREN, "Expected '(' after function name '$name'")
        val params = mutableListOf<String>()
        if (!check(FsTokenType.RPAREN)) {
            do {
                params += consume(FsTokenType.IDENTIFIER, "Expected parameter name").lexeme
            } while (match(FsTokenType.COMMA))
        }
        consume(FsTokenType.RPAREN, "Expected ')' after parameters")
        consume(FsTokenType.LBRACE, "Expected '{' before function body")
        val body = blockStatements()
        return FsFnDecl(name, params, body, fnToken.line)
    }

    private fun varDeclaration(): FsVarDecl {
        val kw = previous()
        val name = consume(FsTokenType.IDENTIFIER, "Expected variable name").lexeme
        val init = if (match(FsTokenType.EQ)) expression() else null
        match(FsTokenType.SEMICOLON)
        return FsVarDecl(name, init, kw.line)
    }

    private fun statement(): FsStmt {
        return when {
            match(FsTokenType.IF) -> ifStatement()
            match(FsTokenType.WHILE) -> whileStatement()
            match(FsTokenType.FOR) -> forStatement()
            match(FsTokenType.RETURN) -> returnStatement()
            match(FsTokenType.BREAK) -> {
                val tok = previous()
                match(FsTokenType.SEMICOLON)
                FsBreakStmt(tok.line)
            }
            match(FsTokenType.CONTINUE) -> {
                val tok = previous()
                match(FsTokenType.SEMICOLON)
                FsContinueStmt(tok.line)
            }
            match(FsTokenType.LBRACE) -> {
                val tok = previous()
                FsBlockStmt(blockStatements(), tok.line)
            }
            else -> {
                val expr = expression()
                match(FsTokenType.SEMICOLON)
                FsExprStmt(expr, expr.line)
            }
        }
    }

    private fun blockStatements(): List<FsStmt> {
        val stmts = mutableListOf<FsStmt>()
        while (!check(FsTokenType.RBRACE) && !isAtEnd()) {
            stmts += declaration()
        }
        consume(FsTokenType.RBRACE, "Expected '}' to close block")
        return stmts
    }

    private fun ifStatement(): FsIfStmt {
        val tok = previous()
        val hasParen = match(FsTokenType.LPAREN)
        val cond = expression()
        if (hasParen) consume(FsTokenType.RPAREN, "Expected ')' after if condition")
        val thenBranch = statement()
        val elseBranch = if (match(FsTokenType.ELSE)) statement() else null
        return FsIfStmt(cond, thenBranch, elseBranch, tok.line)
    }

    private fun whileStatement(): FsWhileStmt {
        val tok = previous()
        val hasParen = match(FsTokenType.LPAREN)
        val cond = expression()
        if (hasParen) consume(FsTokenType.RPAREN, "Expected ')' after while condition")
        val body = statement()
        return FsWhileStmt(cond, body, tok.line)
    }

    private fun forStatement(): FsForStmt {
        val tok = previous()
        consume(FsTokenType.LPAREN, "Expected '(' after 'for'")
        val init: FsStmt? = when {
            match(FsTokenType.SEMICOLON) -> null
            match(FsTokenType.LET, FsTokenType.VAR, FsTokenType.CONST) -> varDeclaration()
            else -> {
                val expr = expression()
                consume(FsTokenType.SEMICOLON, "Expected ';' after for initializer")
                FsExprStmt(expr, expr.line)
            }
        }
        val cond: FsExpr? = if (!check(FsTokenType.SEMICOLON)) expression() else null
        consume(FsTokenType.SEMICOLON, "Expected ';' after for condition")
        val inc: FsExpr? = if (!check(FsTokenType.RPAREN)) expression() else null
        consume(FsTokenType.RPAREN, "Expected ')' after for clauses")
        val body = statement()
        return FsForStmt(init, cond, inc, body, tok.line)
    }

    private fun returnStatement(): FsReturnStmt {
        val tok = previous()
        val value = if (!check(FsTokenType.SEMICOLON) && !check(FsTokenType.RBRACE) && !isAtEnd() && peek().line == tok.line) {
            expression()
        } else null
        match(FsTokenType.SEMICOLON)
        return FsReturnStmt(value, tok.line)
    }

    private fun expression(): FsExpr = assignment()

    private fun assignment(): FsExpr {
        val expr = orExpr()
        if (match(FsTokenType.EQ, FsTokenType.PLUS_EQ, FsTokenType.MINUS_EQ, FsTokenType.STAR_EQ, FsTokenType.SLASH_EQ)) {
            val op = previous()
            val value = assignment()
            if (expr is FsIdentExpr || expr is FsIndexExpr || expr is FsMemberExpr) {
                return FsAssignExpr(expr, op.type, value, op.line)
            }
            throw CompileException(op.line, op.column, "Invalid assignment target", "Parser")
        }
        return expr
    }

    private fun orExpr(): FsExpr {
        var expr = andExpr()
        while (match(FsTokenType.OR_OR)) {
            val op = previous()
            expr = FsBinaryExpr(expr, op.type, andExpr(), op.line)
        }
        return expr
    }

    private fun andExpr(): FsExpr {
        var expr = equality()
        while (match(FsTokenType.AND_AND)) {
            val op = previous()
            expr = FsBinaryExpr(expr, op.type, equality(), op.line)
        }
        return expr
    }

    private fun equality(): FsExpr {
        var expr = comparison()
        while (match(FsTokenType.EQ_EQ, FsTokenType.BANG_EQ)) {
            val op = previous()
            expr = FsBinaryExpr(expr, op.type, comparison(), op.line)
        }
        return expr
    }

    private fun comparison(): FsExpr {
        var expr = term()
        while (match(FsTokenType.LT, FsTokenType.LT_EQ, FsTokenType.GT, FsTokenType.GT_EQ)) {
            val op = previous()
            expr = FsBinaryExpr(expr, op.type, term(), op.line)
        }
        return expr
    }

    private fun term(): FsExpr {
        var expr = factor()
        while (match(FsTokenType.PLUS, FsTokenType.MINUS)) {
            val op = previous()
            expr = FsBinaryExpr(expr, op.type, factor(), op.line)
        }
        return expr
    }

    private fun factor(): FsExpr {
        var expr = unary()
        while (match(FsTokenType.STAR, FsTokenType.SLASH, FsTokenType.PERCENT)) {
            val op = previous()
            expr = FsBinaryExpr(expr, op.type, unary(), op.line)
        }
        return expr
    }

    private fun unary(): FsExpr {
        if (match(FsTokenType.BANG, FsTokenType.MINUS)) {
            val op = previous()
            return FsUnaryExpr(op.type, unary(), op.line)
        }
        return postfix()
    }

    private fun postfix(): FsExpr {
        var expr = primary()
        while (true) {
            expr = when {
                match(FsTokenType.LPAREN) -> {
                    val tok = previous()
                    val args = mutableListOf<FsExpr>()
                    if (!check(FsTokenType.RPAREN)) {
                        do {
                            args += expression()
                        } while (match(FsTokenType.COMMA))
                    }
                    consume(FsTokenType.RPAREN, "Expected ')' after arguments")
                    FsCallExpr(expr, args, tok.line)
                }
                match(FsTokenType.LBRACKET) -> {
                    val tok = previous()
                    val idx = expression()
                    consume(FsTokenType.RBRACKET, "Expected ']' after index")
                    FsIndexExpr(expr, idx, tok.line)
                }
                match(FsTokenType.DOT) -> {
                    val tok = previous()
                    val member = consume(FsTokenType.IDENTIFIER, "Expected property or method name after '.'").lexeme
                    FsMemberExpr(expr, member, tok.line)
                }
                else -> return expr
            }
        }
    }

    private fun primary(): FsExpr {
        val tok = peek()
        return when {
            match(FsTokenType.NUMBER) -> FsNumberExpr(tok.lexeme.toDouble(), tok.line)
            match(FsTokenType.STRING) -> FsStringExpr(tok.lexeme, tok.line)
            match(FsTokenType.TRUE) -> FsBoolExpr(true, tok.line)
            match(FsTokenType.FALSE) -> FsBoolExpr(false, tok.line)
            match(FsTokenType.NULL) -> FsNullExpr(tok.line)
            match(FsTokenType.IDENTIFIER) -> FsIdentExpr(tok.lexeme, tok.line)
            match(FsTokenType.LPAREN) -> {
                val expr = expression()
                consume(FsTokenType.RPAREN, "Expected ')' after expression")
                expr
            }
            match(FsTokenType.LBRACKET) -> {
                val elements = mutableListOf<FsExpr>()
                if (!check(FsTokenType.RBRACKET)) {
                    do {
                        if (check(FsTokenType.RBRACKET)) break
                        elements += expression()
                    } while (match(FsTokenType.COMMA))
                }
                consume(FsTokenType.RBRACKET, "Expected ']' after array elements")
                FsArrayExpr(elements, tok.line)
            }
            match(FsTokenType.LBRACE) -> {
                val entries = mutableListOf<Pair<String, FsExpr>>()
                if (!check(FsTokenType.RBRACE)) {
                    do {
                        if (check(FsTokenType.RBRACE)) break
                        val keyTok = when {
                            match(FsTokenType.IDENTIFIER) -> previous().lexeme
                            match(FsTokenType.STRING) -> previous().lexeme
                            else -> throw CompileException(peek().line, peek().column, "Expected map key", "Parser")
                        }
                        consume(FsTokenType.COLON, "Expected ':' after map key '$keyTok'")
                        val value = expression()
                        entries += keyTok to value
                    } while (match(FsTokenType.COMMA))
                }
                consume(FsTokenType.RBRACE, "Expected '}' after map literal")
                FsMapExpr(entries, tok.line)
            }
            else -> throw CompileException(tok.line, tok.column, "Unexpected token '${tok.lexeme.ifEmpty { "EOF" }}'", "Parser")
        }
    }

    private fun match(vararg types: FsTokenType): Boolean {
        for (t in types) {
            if (check(t)) {
                advance()
                return true
            }
        }
        return false
    }

    private fun check(type: FsTokenType): Boolean = !isAtEnd() && peek().type == type
    private fun advance(): FsToken {
        if (!isAtEnd()) current++
        return previous()
    }

    private fun isAtEnd(): Boolean = peek().type == FsTokenType.EOF
    private fun peek(): FsToken = tokens[current]
    private fun previous(): FsToken = tokens[current - 1]

    private fun consume(type: FsTokenType, message: String): FsToken {
        if (check(type)) return advance()
        val tok = peek()
        throw CompileException(tok.line, tok.column, message, "Parser")
    }
}

object ForgeScriptAstFormatter {
    fun summarize(program: FsProgram): String {
        val sb = StringBuilder("Program (${program.statements.size} top-level nodes)\n")
        program.statements.forEach { formatStmt(it, 1, sb) }
        return sb.toString().trimEnd()
    }

    private fun formatStmt(stmt: FsStmt, depth: Int, sb: StringBuilder) {
        val pad = "  ".repeat(depth)
        when (stmt) {
            is FsFnDecl -> {
                sb.appendLine("${pad}FnDecl ${stmt.name}(${stmt.params.joinToString(", ")}) [line ${stmt.line}]")
                stmt.body.forEach { formatStmt(it, depth + 1, sb) }
            }
            is FsVarDecl -> sb.appendLine("${pad}VarDecl ${stmt.name} [line ${stmt.line}]")
            is FsIfStmt -> {
                sb.appendLine("${pad}IfStmt [line ${stmt.line}]")
                formatStmt(stmt.thenBranch, depth + 1, sb)
                stmt.elseBranch?.let {
                    sb.appendLine("${pad}Else")
                    formatStmt(it, depth + 1, sb)
                }
            }
            is FsWhileStmt -> {
                sb.appendLine("${pad}WhileStmt [line ${stmt.line}]")
                formatStmt(stmt.body, depth + 1, sb)
            }
            is FsForStmt -> {
                sb.appendLine("${pad}ForStmt [line ${stmt.line}]")
                formatStmt(stmt.body, depth + 1, sb)
            }
            is FsBlockStmt -> stmt.statements.forEach { formatStmt(it, depth, sb) }
            is FsReturnStmt -> sb.appendLine("${pad}Return [line ${stmt.line}]")
            is FsBreakStmt -> sb.appendLine("${pad}Break [line ${stmt.line}]")
            is FsContinueStmt -> sb.appendLine("${pad}Continue [line ${stmt.line}]")
            is FsExprStmt -> sb.appendLine("${pad}ExprStmt (${stmt.expr::class.simpleName}) [line ${stmt.line}]")
        }
    }
}
