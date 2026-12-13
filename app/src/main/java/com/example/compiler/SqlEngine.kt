package com.example.compiler

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException

object SqlEngine {

    fun execute(source: String): ExecutionResult {
        val startNs = System.nanoTime()
        val statements = splitSqlStatements(source)
        val tokens = tokenizeSql(source)
        val inspectionBase = CompilerInspection(
            tokenCount = tokens.size,
            tokensPreview = tokens.take(80),
            astSummary = "SQL Batch (${statements.size} statement${if (statements.size == 1) "" else "s"})\n" +
                statements.mapIndexed { idx, s ->
                    "  [${idx + 1}] ${s.text.lineSequence().firstOrNull()?.trim()?.take(60) ?: ""} (line ${s.startLine})"
                }.joinToString("\n"),
            bytecodeDisassembly = listOf("; Executed natively on Android SQLite ${SQLiteDatabase.create(null).use { db ->
                db.rawQuery("SELECT sqlite_version()", null).use { c -> if (c.moveToFirst()) c.getString(0) else "3.x" }
            }} in-memory engine"),
        )

        if (statements.isEmpty()) {
            return ExecutionResult(
                success = true,
                stdout = "-- No SQL statements to execute.",
                stderr = "",
                durationMs = 1L,
                compileDurationMs = 1L,
                inspection = inspectionBase,
            )
        }

        val out = StringBuilder()
        val tables = mutableListOf<SqlTableResult>()
        var db: SQLiteDatabase? = null

        return try {
            db = SQLiteDatabase.create(null)
            var totalSteps = 0

            for ((idx, stmt) in statements.withIndex()) {
                val sql = stmt.text.trim()
                val upper = sql.uppercase()
                val returnsRows = upper.startsWith("SELECT") ||
                    upper.startsWith("WITH") ||
                    upper.startsWith("PRAGMA") ||
                    upper.startsWith("EXPLAIN") ||
                    upper.startsWith("VALUES")

                if (returnsRows) {
                    db.rawQuery(sql, null).use { cursor ->
                        val cols = cursor.columnNames.toList()
                        val rows = mutableListOf<List<String>>()
                        while (cursor.moveToNext() && rows.size < 500) {
                            rows += cols.indices.map { cIdx ->
                                when (cursor.getType(cIdx)) {
                                    android.database.Cursor.FIELD_TYPE_NULL -> "NULL"
                                    android.database.Cursor.FIELD_TYPE_BLOB -> "<BLOB>"
                                    else -> cursor.getString(cIdx) ?: "NULL"
                                }
                            }
                        }
                        val title = "Result #${tables.size + 1} (${rows.size} row${if (rows.size == 1) "" else "s"})"
                        tables += SqlTableResult(title, cols, rows)
                        out.appendLine(formatAsciiTable(title, cols, rows))
                        out.appendLine()
                        totalSteps += rows.size + 1
                    }
                } else {
                    db.execSQL(sql)
                    val keyword = upper.substringBefore(' ').substringBefore('\n')
                    out.appendLine("[OK] Statement ${idx + 1} ($keyword) executed.")
                    totalSteps++
                }
            }

            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            ExecutionResult(
                success = true,
                stdout = out.toString().trimEnd(),
                stderr = "",
                durationMs = elapsedMs,
                compileDurationMs = 1L,
                sqlTables = tables,
                inspection = inspectionBase.copy(instructionCount = totalSteps),
            )
        } catch (e: SQLiteException) {
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
            val msg = e.message ?: "SQLite execution error"
            ExecutionResult(
                success = false,
                stdout = out.toString().trimEnd(),
                stderr = "SQLiteError: $msg",
                durationMs = elapsedMs,
                compileDurationMs = 1L,
                diagnostics = listOf(
                    CompilerDiagnostic(
                        line = 1,
                        column = 1,
                        message = msg,
                        severity = DiagnosticSeverity.ERROR,
                        stage = "SQLite",
                    )
                ),
                sqlTables = tables,
                inspection = inspectionBase,
            )
        } finally {
            db?.close()
        }
    }

    private data class SqlStatement(val text: String, val startLine: Int)

    private fun splitSqlStatements(source: String): List<SqlStatement> {
        val result = mutableListOf<SqlStatement>()
        val current = StringBuilder()
        var i = 0
        var line = 1
        var stmtStartLine = 1
        var inSingle = false
        var inDouble = false

        while (i < source.length) {
            val ch = source[i]
            val next = if (i + 1 < source.length) source[i + 1] else '\u0000'

            if (!inSingle && !inDouble && ch == '-' && next == '-') {
                while (i < source.length && source[i] != '\n') i++
                continue
            }
            if (!inSingle && !inDouble && ch == '/' && next == '*') {
                i += 2
                while (i + 1 < source.length && !(source[i] == '*' && source[i + 1] == '/')) {
                    if (source[i] == '\n') line++
                    i++
                }
                i += 2
                continue
            }

            if (ch == '\'' && !inDouble) inSingle = !inSingle
            else if (ch == '"' && !inSingle) inDouble = !inDouble

            if (ch == ';' && !inSingle && !inDouble) {
                val trimmed = current.toString().trim()
                if (trimmed.isNotEmpty()) {
                    result += SqlStatement(trimmed, stmtStartLine)
                }
                current.clear()
                stmtStartLine = line
            } else {
                if (current.isEmpty() && !ch.isWhitespace()) {
                    stmtStartLine = line
                }
                current.append(ch)
            }

            if (ch == '\n') line++
            i++
        }

        val tail = current.toString().trim()
        if (tail.isNotEmpty()) {
            result += SqlStatement(tail, stmtStartLine)
        }
        return result
    }

    private fun tokenizeSql(source: String): List<String> {
        val regex = Regex("'[^']*'|\"[^\"]*\"|\\b\\d+(?:\\.\\d+)?\\b|\\b[A-Za-z_][A-Za-z0-9_]*\\b|[(),;=<>!*+-/]")
        return regex.findAll(source).map { it.value }.toList()
    }

    private fun formatAsciiTable(title: String, columns: List<String>, rows: List<List<String>>): String {
        if (columns.isEmpty()) return "$title (empty)"
        val widths = columns.indices.map { colIdx ->
            val maxCell = rows.maxOfOrNull { it.getOrElse(colIdx) { "" }.length } ?: 0
            maxOf(columns[colIdx].length, maxCell).coerceAtMost(28)
        }
        val border = "+" + widths.joinToString("+") { "-".repeat(it + 2) } + "+"
        val sb = StringBuilder()
        sb.appendLine(title)
        sb.appendLine(border)
        sb.appendLine(
            "| " + columns.mapIndexed { idx, col ->
                col.take(widths[idx]).padEnd(widths[idx])
            }.joinToString(" | ") + " |"
        )
        sb.appendLine(border)
        for (row in rows) {
            sb.appendLine(
                "| " + row.mapIndexed { idx, cell ->
                    cell.take(widths[idx]).padEnd(widths[idx])
                }.joinToString(" | ") + " |"
            )
        }
        sb.append(border)
        return sb.toString()
    }
}
