package com.example.compiler

enum class FsTokenType {
    // Literals
    NUMBER,
    STRING,
    IDENTIFIER,

    // Keywords
    FN,
    LET,
    VAR,
    CONST,
    IF,
    ELSE,
    WHILE,
    FOR,
    RETURN,
    BREAK,
    CONTINUE,
    TRUE,
    FALSE,
    NULL,

    // Operators
    PLUS,
    MINUS,
    STAR,
    SLASH,
    PERCENT,
    PLUS_EQ,
    MINUS_EQ,
    STAR_EQ,
    SLASH_EQ,
    EQ,
    EQ_EQ,
    BANG,
    BANG_EQ,
    LT,
    LT_EQ,
    GT,
    GT_EQ,
    AND_AND,
    OR_OR,

    // Punctuation
    LPAREN,
    RPAREN,
    LBRACE,
    RBRACE,
    LBRACKET,
    RBRACKET,
    COMMA,
    DOT,
    COLON,
    SEMICOLON,
    EOF,
}

data class FsToken(
    val type: FsTokenType,
    val lexeme: String,
    val line: Int,
    val column: Int,
)

class ForgeScriptLexer(private val source: String) {
    private var pos = 0
    private var line = 1
    private var col = 1

    private val keywords = mapOf(
        "fn" to FsTokenType.FN,
        "fun" to FsTokenType.FN,
        "function" to FsTokenType.FN,
        "let" to FsTokenType.LET,
        "var" to FsTokenType.VAR,
        "val" to FsTokenType.CONST,
        "const" to FsTokenType.CONST,
        "if" to FsTokenType.IF,
        "else" to FsTokenType.ELSE,
        "while" to FsTokenType.WHILE,
        "for" to FsTokenType.FOR,
        "return" to FsTokenType.RETURN,
        "break" to FsTokenType.BREAK,
        "continue" to FsTokenType.CONTINUE,
        "true" to FsTokenType.TRUE,
        "false" to FsTokenType.FALSE,
        "null" to FsTokenType.NULL,
        "and" to FsTokenType.AND_AND,
        "or" to FsTokenType.OR_OR,
    )

    fun tokenize(): List<FsToken> {
        val tokens = mutableListOf<FsToken>()
        while (!isAtEnd()) {
            skipWhitespaceAndComments()
            if (isAtEnd()) break

            val startLine = line
            val startCol = col
            val ch = advance()

            when (ch) {
                '(' -> tokens += FsToken(FsTokenType.LPAREN, "(", startLine, startCol)
                ')' -> tokens += FsToken(FsTokenType.RPAREN, ")", startLine, startCol)
                '{' -> tokens += FsToken(FsTokenType.LBRACE, "{", startLine, startCol)
                '}' -> tokens += FsToken(FsTokenType.RBRACE, "}", startLine, startCol)
                '[' -> tokens += FsToken(FsTokenType.LBRACKET, "[", startLine, startCol)
                ']' -> tokens += FsToken(FsTokenType.RBRACKET, "]", startLine, startCol)
                ',' -> tokens += FsToken(FsTokenType.COMMA, ",", startLine, startCol)
                '.' -> tokens += FsToken(FsTokenType.DOT, ".", startLine, startCol)
                ':' -> tokens += FsToken(FsTokenType.COLON, ":", startLine, startCol)
                ';' -> tokens += FsToken(FsTokenType.SEMICOLON, ";", startLine, startCol)
                '%' -> tokens += FsToken(FsTokenType.PERCENT, "%", startLine, startCol)
                '+' -> {
                    if (match('=')) tokens += FsToken(FsTokenType.PLUS_EQ, "+=", startLine, startCol)
                    else tokens += FsToken(FsTokenType.PLUS, "+", startLine, startCol)
                }
                '-' -> {
                    if (match('=')) tokens += FsToken(FsTokenType.MINUS_EQ, "-=", startLine, startCol)
                    else tokens += FsToken(FsTokenType.MINUS, "-", startLine, startCol)
                }
                '*' -> {
                    if (match('=')) tokens += FsToken(FsTokenType.STAR_EQ, "*=", startLine, startCol)
                    else tokens += FsToken(FsTokenType.STAR, "*", startLine, startCol)
                }
                '/' -> {
                    if (match('=')) tokens += FsToken(FsTokenType.SLASH_EQ, "/=", startLine, startCol)
                    else tokens += FsToken(FsTokenType.SLASH, "/", startLine, startCol)
                }
                '=' -> {
                    if (match('=')) tokens += FsToken(FsTokenType.EQ_EQ, "==", startLine, startCol)
                    else tokens += FsToken(FsTokenType.EQ, "=", startLine, startCol)
                }
                '!' -> {
                    if (match('=')) tokens += FsToken(FsTokenType.BANG_EQ, "!=", startLine, startCol)
                    else tokens += FsToken(FsTokenType.BANG, "!", startLine, startCol)
                }
                '<' -> {
                    if (match('=')) tokens += FsToken(FsTokenType.LT_EQ, "<=", startLine, startCol)
                    else tokens += FsToken(FsTokenType.LT, "<", startLine, startCol)
                }
                '>' -> {
                    if (match('=')) tokens += FsToken(FsTokenType.GT_EQ, ">=", startLine, startCol)
                    else tokens += FsToken(FsTokenType.GT, ">", startLine, startCol)
                }
                '&' -> {
                    if (match('&')) tokens += FsToken(FsTokenType.AND_AND, "&&", startLine, startCol)
                    else throw CompileException(startLine, startCol, "Unexpected '&'. Did you mean '&&'?", "Lexer")
                }
                '|' -> {
                    if (match('|')) tokens += FsToken(FsTokenType.OR_OR, "||", startLine, startCol)
                    else throw CompileException(startLine, startCol, "Unexpected '|'. Did you mean '||'?", "Lexer")
                }
                '"', '\'' -> tokens += readString(ch, startLine, startCol)
                else -> {
                    when {
                        ch.isDigit() -> tokens += readNumber(ch, startLine, startCol)
                        ch.isLetter() || ch == '_' -> tokens += readIdentifier(ch, startLine, startCol)
                        else -> throw CompileException(startLine, startCol, "Unexpected character '$ch'", "Lexer")
                    }
                }
            }
        }
        tokens += FsToken(FsTokenType.EOF, "", line, col)
        return tokens
    }

    private fun skipWhitespaceAndComments() {
        while (!isAtEnd()) {
            when (peek()) {
                ' ', '\r', '\t' -> advance()
                '\n' -> advance()
                '/' -> {
                    if (peekNext() == '/') {
                        while (!isAtEnd() && peek() != '\n') advance()
                    } else if (peekNext() == '*') {
                        val startL = line
                        val startC = col
                        advance()
                        advance()
                        var closed = false
                        while (!isAtEnd()) {
                            if (peek() == '*' && peekNext() == '/') {
                                advance()
                                advance()
                                closed = true
                                break
                            }
                            advance()
                        }
                        if (!closed) {
                            throw CompileException(startL, startC, "Unterminated block comment", "Lexer")
                        }
                    } else {
                        return
                    }
                }
                else -> return
            }
        }
    }

    private fun readString(quote: Char, startLine: Int, startCol: Int): FsToken {
        val sb = StringBuilder()
        while (!isAtEnd() && peek() != quote) {
            val ch = advance()
            if (ch == '\\' && !isAtEnd()) {
                when (val esc = advance()) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    'r' -> sb.append('\r')
                    '\\' -> sb.append('\\')
                    '"' -> sb.append('"')
                    '\'' -> sb.append('\'')
                    else -> sb.append(esc)
                }
            } else {
                sb.append(ch)
            }
        }
        if (isAtEnd()) {
            throw CompileException(startLine, startCol, "Unterminated string literal", "Lexer")
        }
        advance() // closing quote
        return FsToken(FsTokenType.STRING, sb.toString(), startLine, startCol)
    }

    private fun readNumber(first: Char, startLine: Int, startCol: Int): FsToken {
        val sb = StringBuilder().append(first)
        var hasDot = false
        while (!isAtEnd()) {
            val c = peek()
            if (c.isDigit()) {
                sb.append(advance())
            } else if (c == '.' && !hasDot && peekNext().isDigit()) {
                hasDot = true
                sb.append(advance())
            } else {
                break
            }
        }
        return FsToken(FsTokenType.NUMBER, sb.toString(), startLine, startCol)
    }

    private fun readIdentifier(first: Char, startLine: Int, startCol: Int): FsToken {
        val sb = StringBuilder().append(first)
        while (!isAtEnd() && (peek().isLetterOrDigit() || peek() == '_')) {
            sb.append(advance())
        }
        val text = sb.toString()
        val type = keywords[text] ?: FsTokenType.IDENTIFIER
        return FsToken(type, text, startLine, startCol)
    }

    private fun isAtEnd(): Boolean = pos >= source.length
    private fun peek(): Char = if (isAtEnd()) '\u0000' else source[pos]
    private fun peekNext(): Char = if (pos + 1 >= source.length) '\u0000' else source[pos + 1]

    private fun advance(): Char {
        val c = source[pos++]
        if (c == '\n') {
            line++
            col = 1
        } else {
            col++
        }
        return c
    }

    private fun match(expected: Char): Boolean {
        if (isAtEnd() || source[pos] != expected) return false
        advance()
        return true
    }
}
