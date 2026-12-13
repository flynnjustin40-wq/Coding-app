package com.example.ui.editor

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.example.compiler.CodeLanguage
import com.example.ui.theme.SyntaxPalette

class SyntaxHighlightTransformation(
    private val language: CodeLanguage,
    private val palette: SyntaxPalette,
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        return TransformedText(
            text = SyntaxHighlighter.highlight(text.text, language, palette),
            offsetMapping = OffsetMapping.Identity,
        )
    }
}

object SyntaxHighlighter {

    private val pythonKeywords = setOf(
        "def", "class", "if", "elif", "else", "for", "while", "in", "not", "and", "or",
        "return", "break", "continue", "pass", "lambda", "import", "from", "as", "with",
        "try", "except", "finally", "raise", "yield", "True", "False", "None",
    )
    private val pythonBuiltins = setOf(
        "print", "len", "range", "sum", "min", "max", "abs", "round", "pow", "int",
        "float", "str", "bool", "list", "dict", "tuple", "set", "sorted", "reversed",
        "enumerate", "zip", "map", "filter", "input", "type", "chr", "ord",
    )

    private val jsKeywords = setOf(
        "const", "let", "var", "function", "return", "if", "else", "for", "while", "do",
        "switch", "case", "default", "break", "continue", "new", "class", "extends",
        "try", "catch", "finally", "throw", "async", "await", "import", "export", "of",
        "in", "typeof", "instanceof", "true", "false", "null", "undefined", "this",
    )
    private val jsBuiltins = setOf(
        "console", "Math", "JSON", "Array", "Object", "String", "Number", "Boolean",
        "Date", "Map", "Set", "RegExp", "Promise", "prompt", "readLine", "parseInt", "parseFloat",
    )

    private val cppKeywords = setOf(
        "using", "namespace", "if", "else", "for", "while", "do", "switch", "case",
        "default", "return", "break", "continue", "const", "static", "struct", "class",
        "public", "private", "protected", "true", "false", "nullptr", "new", "delete",
    )
    private val cppTypes = setOf(
        "int", "long", "double", "float", "bool", "char", "void", "auto", "string",
        "vector", "size_t", "std", "cout", "cin", "endl", "printf", "sort", "reverse", "swap",
    )

    private val fsKeywords = setOf(
        "fn", "fun", "function", "let", "var", "val", "const", "if", "else", "while",
        "for", "return", "break", "continue", "true", "false", "null", "and", "or",
    )
    private val fsBuiltins = setOf(
        "print", "println", "len", "abs", "sqrt", "pow", "floor", "ceil", "round",
        "min", "max", "sin", "cos", "random", "range", "str", "num", "int", "typeof", "readLine", "clock",
    )

    private val sqlKeywords = setOf(
        "SELECT", "FROM", "WHERE", "CREATE", "TABLE", "INSERT", "INTO", "VALUES",
        "UPDATE", "SET", "DELETE", "DROP", "ALTER", "JOIN", "LEFT", "RIGHT", "INNER",
        "OUTER", "ON", "GROUP", "BY", "HAVING", "ORDER", "ASC", "DESC", "LIMIT",
        "OFFSET", "AS", "AND", "OR", "NOT", "IN", "IS", "NULL", "PRIMARY", "KEY",
        "UNIQUE", "DISTINCT", "WITH", "UNION", "ALL", "CASE", "WHEN", "THEN", "ELSE",
        "END", "EXPLAIN", "QUERY", "PLAN", "PRAGMA",
    )
    private val sqlTypesAndFns = setOf(
        "INTEGER", "INT", "TEXT", "REAL", "BLOB", "NUMERIC", "BOOLEAN", "VARCHAR",
        "COUNT", "SUM", "AVG", "MIN", "MAX", "ROUND", "COALESCE", "LENGTH", "UPPER", "LOWER",
    )

    fun highlight(code: String, language: CodeLanguage, palette: SyntaxPalette): AnnotatedString {
        if (code.isEmpty()) return AnnotatedString("")
        return buildAnnotatedString {
            append(code)
            val n = code.length
            var i = 0

            while (i < n) {
                val ch = code[i]
                val next = if (i + 1 < n) code[i + 1] else '\u0000'

                // 1. Preprocessor (#include / #define in C++)
                if (language == CodeLanguage.CPP && ch == '#') {
                    val end = code.indexOf('\n', i).let { if (it < 0) n else it }
                    addStyle(SpanStyle(color = palette.preprocessor, fontWeight = FontWeight.Medium), i, end)
                    i = end
                    continue
                }

                // 2. Single-line comments
                if ((language == CodeLanguage.PYTHON && ch == '#') ||
                    (language == CodeLanguage.SQL && ch == '-' && next == '-') ||
                    ((language == CodeLanguage.JAVASCRIPT || language == CodeLanguage.CPP || language == CodeLanguage.FORGESCRIPT) && ch == '/' && next == '/')
                ) {
                    val end = code.indexOf('\n', i).let { if (it < 0) n else it }
                    addStyle(SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic), i, end)
                    i = end
                    continue
                }

                // 3. Block comments /* ... */
                if (language != CodeLanguage.PYTHON && ch == '/' && next == '*') {
                    val close = code.indexOf("*/", i + 2)
                    val end = if (close < 0) n else close + 2
                    addStyle(SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic), i, end)
                    i = end
                    continue
                }

                // 4. Strings (including f-strings and JS template literals)
                if (ch == '"' || ch == '\'' || (language == CodeLanguage.JAVASCRIPT && ch == '`')) {
                    val start = if (language == CodeLanguage.PYTHON && i > 0 && (code[i - 1] == 'f' || code[i - 1] == 'F')) i - 1 else i
                    val quote = ch
                    var j = i + 1
                    while (j < n && code[j] != quote) {
                        if (code[j] == '\\' && j + 1 < n) j += 2 else j++
                    }
                    val end = if (j < n) j + 1 else n
                    addStyle(SpanStyle(color = palette.string), start, end)
                    i = end
                    continue
                }

                // 5. Numbers
                if (ch.isDigit() && (i == 0 || (!code[i - 1].isLetterOrDigit() && code[i - 1] != '_'))) {
                    var j = i + 1
                    while (j < n && (code[j].isDigit() || code[j] == '.' || code[j] == '_' || code[j] == 'x' || code[j] == 'X')) j++
                    addStyle(SpanStyle(color = palette.number), i, j)
                    i = j
                    continue
                }

                // 6. Identifiers, keywords, types, builtins, function calls
                if (ch.isLetter() || ch == '_' || (language == CodeLanguage.JAVASCRIPT && ch == '$')) {
                    var j = i + 1
                    while (j < n && (code[j].isLetterOrDigit() || code[j] == '_' || (language == CodeLanguage.JAVASCRIPT && code[j] == '$'))) j++
                    val word = code.substring(i, j)
                    val isCall = j < n && code[j] == '('

                    val style: SpanStyle? = when (language) {
                        CodeLanguage.PYTHON -> when {
                            word in pythonKeywords -> SpanStyle(color = palette.keyword, fontWeight = FontWeight.SemiBold)
                            word in pythonBuiltins -> SpanStyle(color = palette.typeName)
                            isCall -> SpanStyle(color = palette.function)
                            else -> null
                        }
                        CodeLanguage.JAVASCRIPT -> when {
                            word in jsKeywords -> SpanStyle(color = palette.keyword, fontWeight = FontWeight.SemiBold)
                            word in jsBuiltins -> SpanStyle(color = palette.typeName)
                            isCall -> SpanStyle(color = palette.function)
                            else -> null
                        }
                        CodeLanguage.CPP -> when {
                            word in cppKeywords -> SpanStyle(color = palette.keyword, fontWeight = FontWeight.SemiBold)
                            word in cppTypes -> SpanStyle(color = palette.typeName, fontWeight = FontWeight.Medium)
                            isCall -> SpanStyle(color = palette.function)
                            else -> null
                        }
                        CodeLanguage.FORGESCRIPT -> when {
                            word in fsKeywords -> SpanStyle(color = palette.keyword, fontWeight = FontWeight.SemiBold)
                            word in fsBuiltins -> SpanStyle(color = palette.typeName)
                            isCall -> SpanStyle(color = palette.function)
                            else -> null
                        }
                        CodeLanguage.SQL -> {
                            val upper = word.uppercase()
                            when {
                                upper in sqlKeywords -> SpanStyle(color = palette.keyword, fontWeight = FontWeight.SemiBold)
                                upper in sqlTypesAndFns -> SpanStyle(color = palette.typeName, fontWeight = FontWeight.Medium)
                                isCall -> SpanStyle(color = palette.function)
                                else -> null
                            }
                        }
                    }
                    if (style != null) addStyle(style, i, j)
                    i = j
                    continue
                }

                // 7. Operators & brackets
                if (ch in "+-*/%=<>!&|?:;{}()[]") {
                    addStyle(SpanStyle(color = palette.operator), i, i + 1)
                }
                i++
            }
        }
    }
}
