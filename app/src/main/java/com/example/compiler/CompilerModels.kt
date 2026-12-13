package com.example.compiler

enum class CodeLanguage(
    val id: String,
    val displayName: String,
    val shortLabel: String,
    val extension: String,
    val engineLabel: String,
    val commentPrefix: String,
) {
    PYTHON(
        id = "python",
        displayName = "Python",
        shortLabel = "PY",
        extension = ".py",
        engineLabel = "On-Device PyVM",
        commentPrefix = "#",
    ),
    JAVASCRIPT(
        id = "javascript",
        displayName = "JavaScript",
        shortLabel = "JS",
        extension = ".js",
        engineLabel = "On-Device V8",
        commentPrefix = "//",
    ),
    CPP(
        id = "cpp",
        displayName = "C++",
        shortLabel = "C++",
        extension = ".cpp",
        engineLabel = "On-Device C++17",
        commentPrefix = "//",
    ),
    FORGESCRIPT(
        id = "forgescript",
        displayName = "ForgeScript",
        shortLabel = "FS",
        extension = ".fs",
        engineLabel = "Bytecode VM",
        commentPrefix = "//",
    ),
    SQL(
        id = "sql",
        displayName = "SQLite SQL",
        shortLabel = "SQL",
        extension = ".sql",
        engineLabel = "SQLite In-Mem",
        commentPrefix = "--",
    );

    companion object {
        fun fromId(id: String): CodeLanguage =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: PYTHON
    }
}

enum class DiagnosticSeverity {
    ERROR,
    WARNING,
    INFO,
}

data class CompilerDiagnostic(
    val line: Int,
    val column: Int,
    val message: String,
    val severity: DiagnosticSeverity = DiagnosticSeverity.ERROR,
    val stage: String = "Compiler",
)

data class SqlTableResult(
    val title: String,
    val columns: List<String>,
    val rows: List<List<String>>,
)

data class CompilerInspection(
    val tokenCount: Int = 0,
    val tokensPreview: List<String> = emptyList(),
    val astSummary: String = "",
    val bytecodeDisassembly: List<String> = emptyList(),
    val instructionCount: Int = 0,
    val peakStackDepth: Int = 0,
)

data class ExecutionResult(
    val success: Boolean,
    val stdout: String,
    val stderr: String,
    val returnValue: String? = null,
    val durationMs: Long = 0L,
    val compileDurationMs: Long = 0L,
    val diagnostics: List<CompilerDiagnostic> = emptyList(),
    val sqlTables: List<SqlTableResult> = emptyList(),
    val inspection: CompilerInspection = CompilerInspection(),
)

class CompileException(
    val line: Int,
    val column: Int,
    override val message: String,
    val stage: String = "Syntax",
) : RuntimeException("[$stage] Line $line:$column — $message")

class VmRuntimeException(
    val line: Int,
    override val message: String,
) : RuntimeException("Line $line — $message")
