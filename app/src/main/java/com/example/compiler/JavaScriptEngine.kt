package com.example.compiler

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.coroutines.resume

class JavaScriptEngine(private val context: Context) {

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun execute(source: String, stdin: String): ExecutionResult {
        val startNs = System.nanoTime()
        val tokens = tokenizeJs(source)
        val inspection = CompilerInspection(
            tokenCount = tokens.size,
            tokensPreview = tokens.take(80),
            astSummary = "ES2022 Script (${source.lines().size} lines, ${tokens.size} lexical tokens)\n  Engine: Sandboxed On-Device V8 WebView (offline, zero network)",
            bytecodeDisassembly = listOf(
                "; Sandboxed V8 JIT / Ignition Bytecode Engine",
                "; Network loads: BLOCKED",
                "; File access: DISABLED",
                "; Captured globals: console.log/warn/error, prompt(stdin)",
            ),
            instructionCount = tokens.size,
        )

        val resultJson = withContext(Dispatchers.Main) {
            withTimeoutOrNull(3500L) {
                evaluateInSandboxedWebView(source, stdin)
            }
        }

        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)

        if (resultJson == null) {
            return ExecutionResult(
                success = false,
                stdout = "",
                stderr = "TimeoutError: JavaScript execution exceeded 3500 ms limit.",
                durationMs = elapsedMs,
                compileDurationMs = 1L,
                diagnostics = listOf(
                    CompilerDiagnostic(
                        line = 1,
                        column = 1,
                        message = "Execution timed out (possible infinite loop)",
                        severity = DiagnosticSeverity.ERROR,
                        stage = "V8 Runtime",
                    )
                ),
                inspection = inspection,
            )
        }

        return try {
            val unwrapped = decodeWebViewJsonString(resultJson)
            val obj = JSONObject(unwrapped)
            val ok = obj.optBoolean("ok", false)
            val stdout = obj.optString("stdout", "")
            val stderr = obj.optString("stderr", "")
            val ret = if (obj.isNull("returnValue")) null else obj.optString("returnValue", "")
            val errLine = obj.optInt("line", 1).coerceAtLeast(1)

            ExecutionResult(
                success = ok,
                stdout = stdout,
                stderr = stderr,
                returnValue = ret?.takeIf { it.isNotEmpty() && it != "undefined" },
                durationMs = elapsedMs,
                compileDurationMs = 1L,
                diagnostics = if (!ok && stderr.isNotBlank()) {
                    listOf(
                        CompilerDiagnostic(
                            line = errLine,
                            column = 1,
                            message = stderr,
                            severity = DiagnosticSeverity.ERROR,
                            stage = "V8 JS",
                        )
                    )
                } else emptyList(),
                inspection = inspection,
            )
        } catch (e: Exception) {
            ExecutionResult(
                success = false,
                stdout = "",
                stderr = "EngineError: ${e.message}",
                durationMs = elapsedMs,
                compileDurationMs = 1L,
                inspection = inspection,
            )
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun evaluateInSandboxedWebView(source: String, stdin: String): String =
        suspendCancellableCoroutine { cont ->
            val webView = WebView(context.applicationContext).apply {
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.blockNetworkLoads = true
                settings.blockNetworkImage = true
                settings.domStorageEnabled = false
                settings.databaseEnabled = false
            }

            cont.invokeOnCancellation {
                webView.stopLoading()
                webView.destroy()
            }

            val escapedCode = JSONObject.quote(source)
            val escapedStdin = JSONObject.quote(stdin)

            val harness = """
                (function() {
                  var __out = [];
                  var __err = [];
                  var __stdinLines = ($escapedStdin).length > 0 ? ($escapedStdin).split(/\r?\n/) : [];
                  var __stdinIdx = 0;
                  function __fmt(v) {
                    if (v === null) return "null";
                    if (v === undefined) return "undefined";
                    if (typeof v === "object") {
                      try { return JSON.stringify(v); } catch (_) { return String(v); }
                    }
                    return String(v);
                  }
                  var console = {
                    log: function() {
                      var parts = [];
                      for (var i = 0; i < arguments.length; i++) parts.push(__fmt(arguments[i]));
                      __out.push(parts.join(" "));
                    },
                    info: function() {
                      var parts = [];
                      for (var i = 0; i < arguments.length; i++) parts.push(__fmt(arguments[i]));
                      __out.push(parts.join(" "));
                    },
                    warn: function() {
                      var parts = [];
                      for (var i = 0; i < arguments.length; i++) parts.push(__fmt(arguments[i]));
                      __out.push("[warn] " + parts.join(" "));
                    },
                    error: function() {
                      var parts = [];
                      for (var i = 0; i < arguments.length; i++) parts.push(__fmt(arguments[i]));
                      __err.push(parts.join(" "));
                    }
                  };
                  function prompt() {
                    return __stdinIdx < __stdinLines.length ? __stdinLines[__stdinIdx++] : "";
                  }
                  var readLine = prompt;
                  try {
                    var __fn = new Function("console", "prompt", "readLine", $escapedCode);
                    var __res = __fn(console, prompt, readLine);
                    return JSON.stringify({
                      ok: true,
                      stdout: __out.join("\n"),
                      stderr: __err.join("\n"),
                      returnValue: __res === undefined ? null : __fmt(__res),
                      line: 1
                    });
                  } catch (e) {
                    var lineNum = 1;
                    if (e && e.stack) {
                      var m = e.stack.match(/<anonymous>:(\d+):/);
                      if (m) lineNum = Math.max(1, parseInt(m[1], 10) - 2);
                    }
                    return JSON.stringify({
                      ok: false,
                      stdout: __out.join("\n"),
                      stderr: (e && e.name ? e.name + ": " : "") + (e && e.message ? e.message : String(e)),
                      returnValue: null,
                      line: lineNum
                    });
                  }
                })();
            """.trimIndent()

            webView.evaluateJavascript(harness) { value ->
                if (cont.isActive) {
                    cont.resume(value ?: "")
                }
                webView.destroy()
            }
        }

    private fun decodeWebViewJsonString(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            return JSONObject("{\"v\":$trimmed}").getString("v")
        }
        return trimmed
    }

    private fun tokenizeJs(source: String): List<String> {
        val regex = Regex("//.*|/\\*[\\s\\S]*?\\*/|`[^`]*`|'[^']*'|\"[^\"]*\"|\\b\\d+(?:\\.\\d+)?\\b|\\b[A-Za-z_$][A-Za-z0-9_$]*\\b|[(){}\\[\\];,.=<>!+\\-*/%&|?:]+")
        return regex.findAll(source).map { it.value }.toList()
    }
}
