package com.example.compiler

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class OnDeviceCompiler(context: Context) {
    private val jsEngine = JavaScriptEngine(context.applicationContext)

    suspend fun compileAndRun(
        language: CodeLanguage,
        source: String,
        stdin: String = "",
    ): ExecutionResult {
        return when (language) {
            CodeLanguage.PYTHON -> withContext(Dispatchers.Default) {
                PythonEngine.execute(source, stdin)
            }
            CodeLanguage.JAVASCRIPT -> jsEngine.execute(source, stdin)
            CodeLanguage.CPP -> withContext(Dispatchers.Default) {
                CppEngine.execute(source, stdin)
            }
            CodeLanguage.FORGESCRIPT -> withContext(Dispatchers.Default) {
                ForgeScriptEngine.execute(source, stdin)
            }
            CodeLanguage.SQL -> withContext(Dispatchers.Default) {
                SqlEngine.execute(source)
            }
        }
    }
}
