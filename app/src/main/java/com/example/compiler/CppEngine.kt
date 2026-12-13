package com.example.compiler

import kotlin.math.*

private class CppReturnSignal(val value: Any?) : RuntimeException(null, null, false, false)
private class CppBreakSignal : RuntimeException(null, null, false, false)
private class CppContinueSignal : RuntimeException(null, null, false, false)

private object CppCoutStream
private object CppCinStream
private object CppEndlToken
private data class CppVectorRef(val list: MutableList<Any?>)

private class CppScope(val parent: CppScope? = null) {
    val vars = linkedMapOf<String, Any?>()

    fun define(name: String, value: Any?) {
        vars[name] = value
    }

    fun get(name: String, line: Int): Any? {
        if (vars.containsKey(name)) return vars[name]
        if (parent != null) return parent.get(name, line)
        throw VmRuntimeException(line, "Use of undeclared identifier '$name'")
    }

    fun set(name: String, value: Any?, line: Int) {
        if (vars.containsKey(name)) {
            vars[name] = value
        } else if (parent != null) {
            parent.set(name, value, line)
        } else {
            throw VmRuntimeException(line, "Use of undeclared identifier '$name'")
        }
    }
}

class CppRuntime(private val program: CppProgram, stdin: String) {
    private val output = StringBuilder()
    private val stdinTokens = ArrayDeque(stdin.trim().split(Regex("\\s+")).filter { it.isNotEmpty() })
    private val stdinLines = ArrayDeque(if (stdin.isEmpty()) emptyList() else stdin.lines())
    private val functions = program.functions.associateBy { it.name }
    private val globalScope = CppScope()
    private var steps = 0
    private var callDepth = 0
    private val startNs = System.nanoTime()

    fun run(): Triple<String, String?, Int> {
        for (g in program.globals) execStmt(g, globalScope)

        val mainFn = functions["main"]
        val retVal = if (mainFn != null) {
            callFunction(mainFn, emptyList(), mainFn.line)
        } else null

        return Triple(output.toString(), retVal?.let(::cppStr), steps)
    }

    private fun tick(line: Int) {
        steps++
        if (steps > 300_000) throw VmRuntimeException(line, "Execution stopped: exceeded 300,000 steps")
        if ((steps and 4095) == 0 && (System.nanoTime() - startNs) > 3_000_000_000L) {
            throw VmRuntimeException(line, "Execution timed out after 3000 ms")
        }
    }

    private fun callFunction(fn: CppFnDecl, args: List<Any?>, line: Int): Any? {
        if (callDepth >= 256) throw VmRuntimeException(line, "Stack overflow in '${fn.name}()'")
        callDepth++
        try {
            val fnScope = CppScope(globalScope)
            fn.params.forEachIndexed { idx, p ->
                val raw = args.getOrNull(idx)
                val bound = if (!p.isRef && raw is MutableList<*>) raw.toMutableList() else raw
                fnScope.define(p.name, bound)
            }
            return try {
                for (s in fn.body) execStmt(s, fnScope)
                if (fn.returnType == "int" || fn.returnType == "long") 0L else null
            } catch (ret: CppReturnSignal) {
                ret.value
            }
        } finally {
            callDepth--
        }
    }

    private fun execStmt(stmt: CppStmt, scope: CppScope) {
        tick(stmt.line)
        when (stmt) {
            is CppFnDecl -> Unit
            is CppBreakStmt -> throw CppBreakSignal()
            is CppContinueStmt -> throw CppContinueSignal()
            is CppReturnStmt -> throw CppReturnSignal(stmt.value?.let { evalExpr(it, scope) })
            is CppBlockStmt -> {
                val child = CppScope(scope)
                for (s in stmt.stmts) execStmt(s, child)
            }
            is CppVarDecl -> {
                for ((name, init) in stmt.vars) {
                    val value = if (init != null) {
                        val evaluated = evalExpr(init, scope)
                        coerceForType(stmt.typeName, evaluated)
                    } else defaultForType(stmt.typeName)
                    scope.define(name, value)
                }
            }
            is CppExprStmt -> evalExpr(stmt.expr, scope)
            is CppIfStmt -> {
                if (isTruthy(evalExpr(stmt.cond, scope))) execStmt(stmt.thenBranch, scope)
                else stmt.elseBranch?.let { execStmt(it, scope) }
            }
            is CppWhileStmt -> {
                while (isTruthy(evalExpr(stmt.cond, scope))) {
                    tick(stmt.line)
                    try { execStmt(stmt.body, scope) }
                    catch (_: CppContinueSignal) { continue }
                    catch (_: CppBreakSignal) { break }
                }
            }
            is CppDoWhileStmt -> {
                do {
                    tick(stmt.line)
                    try { execStmt(stmt.body, scope) }
                    catch (_: CppContinueSignal) { /* check cond */ }
                    catch (_: CppBreakSignal) { break }
                } while (isTruthy(evalExpr(stmt.cond, scope)))
            }
            is CppForStmt -> {
                val loopScope = CppScope(scope)
                stmt.init?.let { execStmt(it, loopScope) }
                while (stmt.cond == null || isTruthy(evalExpr(stmt.cond, loopScope))) {
                    tick(stmt.line)
                    try { execStmt(stmt.body, loopScope) }
                    catch (_: CppContinueSignal) { /* run inc */ }
                    catch (_: CppBreakSignal) { break }
                    stmt.inc?.let { evalExpr(it, loopScope) }
                }
            }
            is CppRangeForStmt -> {
                val iter = evalExpr(stmt.iterable, scope)
                val items: List<Any?> = when (iter) {
                    is List<*> -> iter
                    is String -> iter.map { it.toString() }
                    else -> throw VmRuntimeException(stmt.line, "Range-for target is not iterable")
                }
                for (item in items) {
                    tick(stmt.line)
                    val iterScope = CppScope(scope)
                    iterScope.define(stmt.varName, item)
                    try { execStmt(stmt.body, iterScope) }
                    catch (_: CppContinueSignal) { continue }
                    catch (_: CppBreakSignal) { break }
                }
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun evalExpr(expr: CppExpr, scope: CppScope): Any? {
        tick(expr.line)
        return when (expr) {
            is CppNumExpr -> if (expr.isInt) expr.value.toLong() else expr.value
            is CppStrExpr -> expr.value
            is CppBoolExpr -> expr.value
            is CppInitListExpr -> expr.elements.map { evalExpr(it, scope) }.toMutableList()
            is CppIdentExpr -> when (expr.name) {
                "cout" -> CppCoutStream
                "cin" -> CppCinStream
                "endl" -> CppEndlToken
                else -> scope.get(expr.name, expr.line)
            }
            is CppTernaryExpr -> {
                if (isTruthy(evalExpr(expr.cond, scope))) evalExpr(expr.thenExpr, scope)
                else evalExpr(expr.elseExpr, scope)
            }
            is CppUnaryExpr -> evalUnary(expr, scope)
            is CppAssignExpr -> evalAssign(expr, scope)
            is CppBinaryExpr -> evalBinary(expr, scope)
            is CppIndexExpr -> {
                val target = evalExpr(expr.target, scope)
                val idx = asDouble(evalExpr(expr.index, scope), expr.line).toInt()
                when (target) {
                    is List<*> -> {
                        if (idx !in target.indices) throw VmRuntimeException(expr.line, "Vector index $idx out of bounds (size=${target.size})")
                        target[idx]
                    }
                    is String -> {
                        if (idx !in target.indices) throw VmRuntimeException(expr.line, "String index $idx out of bounds")
                        target[idx].toString()
                    }
                    else -> throw VmRuntimeException(expr.line, "Subscript on non-indexable value")
                }
            }
            is CppMemberExpr -> throw VmRuntimeException(expr.line, "Member '.${expr.member}' must be invoked")
            is CppCallExpr -> evalCall(expr, scope)
        }
    }

    private fun evalUnary(expr: CppUnaryExpr, scope: CppScope): Any? {
        return when (expr.op) {
            CppTokenType.BANG -> !isTruthy(evalExpr(expr.operand, scope))
            CppTokenType.MINUS -> {
                val v = evalExpr(expr.operand, scope)
                if (v is Long) -v else -asDouble(v, expr.line)
            }
            CppTokenType.PLUS -> evalExpr(expr.operand, scope)
            CppTokenType.PLUS_PLUS, CppTokenType.MINUS_MINUS -> {
                val delta = if (expr.op == CppTokenType.PLUS_PLUS) 1L else -1L
                val old = evalExpr(expr.operand, scope)
                val updated: Any = if (old is Long) old + delta else asDouble(old, expr.line) + delta
                assignToTarget(expr.operand, updated, scope, expr.line)
                if (expr.isPostfix) old else updated
            }
            else -> evalExpr(expr.operand, scope)
        }
    }

    private fun evalAssign(expr: CppAssignExpr, scope: CppScope): Any? {
        val rhs = evalExpr(expr.value, scope)
        val newVal = if (expr.op == CppTokenType.EQ) rhs else {
            val prev = evalExpr(expr.target, scope)
            val binOp = when (expr.op) {
                CppTokenType.PLUS_EQ -> CppTokenType.PLUS
                CppTokenType.MINUS_EQ -> CppTokenType.MINUS
                CppTokenType.STAR_EQ -> CppTokenType.STAR
                CppTokenType.SLASH_EQ -> CppTokenType.SLASH
                CppTokenType.PERCENT_EQ -> CppTokenType.PERCENT
                else -> CppTokenType.PLUS
            }
            applyMath(prev, binOp, rhs, expr.line)
        }
        assignToTarget(expr.target, newVal, scope, expr.line)
        return newVal
    }

    @Suppress("UNCHECKED_CAST")
    private fun assignToTarget(target: CppExpr, value: Any?, scope: CppScope, line: Int) {
        when (target) {
            is CppIdentExpr -> scope.set(target.name, value, line)
            is CppIndexExpr -> {
                val list = evalExpr(target.target, scope) as? MutableList<Any?>
                    ?: throw VmRuntimeException(line, "Index assignment requires vector")
                val idx = asDouble(evalExpr(target.index, scope), line).toInt()
                if (idx !in list.indices) throw VmRuntimeException(line, "Vector index $idx out of bounds")
                list[idx] = value
            }
            else -> throw VmRuntimeException(line, "Invalid assignment target")
        }
    }

    private fun evalBinary(expr: CppBinaryExpr, scope: CppScope): Any? {
        if (expr.op == CppTokenType.AND_AND) {
            return isTruthy(evalExpr(expr.left, scope)) && isTruthy(evalExpr(expr.right, scope))
        }
        if (expr.op == CppTokenType.OR_OR) {
            return isTruthy(evalExpr(expr.left, scope)) || isTruthy(evalExpr(expr.right, scope))
        }

        // Stream output: cout << x << endl
        if (expr.op == CppTokenType.SHL) {
            val l = evalExpr(expr.left, scope)
            if (l === CppCoutStream) {
                val r = evalExpr(expr.right, scope)
                if (r === CppEndlToken) output.append('\n') else output.append(cppStr(r))
                return CppCoutStream
            }
            val r = evalExpr(expr.right, scope)
            return asDouble(l, expr.line).toLong() shl asDouble(r, expr.line).toInt()
        }

        // Stream input: cin >> x >> y
        if (expr.op == CppTokenType.SHR) {
            val l = evalExpr(expr.left, scope)
            if (l === CppCinStream) {
                val rawTok = stdinTokens.removeFirstOrNull() ?: "0"
                val parsed: Any = rawTok.toLongOrNull() ?: rawTok.toDoubleOrNull() ?: rawTok
                assignToTarget(expr.right, parsed, scope, expr.line)
                return CppCinStream
            }
            val r = evalExpr(expr.right, scope)
            return asDouble(l, expr.line).toLong() shr asDouble(r, expr.line).toInt()
        }

        val l = evalExpr(expr.left, scope)
        val r = evalExpr(expr.right, scope)
        return when (expr.op) {
            CppTokenType.PLUS, CppTokenType.MINUS, CppTokenType.STAR, CppTokenType.SLASH, CppTokenType.PERCENT ->
                applyMath(l, expr.op, r, expr.line)
            CppTokenType.EQ_EQ -> if (l is Number && r is Number) l.toDouble() == r.toDouble() else l == r
            CppTokenType.BANG_EQ -> if (l is Number && r is Number) l.toDouble() != r.toDouble() else l != r
            CppTokenType.LT -> compareCpp(l, r) < 0
            CppTokenType.LT_EQ -> compareCpp(l, r) <= 0
            CppTokenType.GT -> compareCpp(l, r) > 0
            CppTokenType.GT_EQ -> compareCpp(l, r) >= 0
            else -> throw VmRuntimeException(expr.line, "Unsupported operator ${expr.op}")
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun evalCall(expr: CppCallExpr, scope: CppScope): Any? {
        if (expr.callee is CppMemberExpr) {
            val receiver = evalExpr(expr.callee.target, scope)
            val args = expr.args.map { evalExpr(it, scope) }
            val m = expr.callee.member
            return when (receiver) {
                is MutableList<*> -> {
                    val vec = receiver as MutableList<Any?>
                    when (m) {
                        "push_back", "emplace_back" -> { vec += args.firstOrNull(); null }
                        "pop_back" -> if (vec.isNotEmpty()) vec.removeAt(vec.lastIndex) else null
                        "size" -> vec.size.toLong()
                        "empty" -> vec.isEmpty()
                        "front" -> vec.firstOrNull()
                        "back" -> vec.lastOrNull()
                        "clear" -> { vec.clear(); null }
                        "begin", "end" -> CppVectorRef(vec)
                        else -> throw VmRuntimeException(expr.line, "vector has no member '$m'")
                    }
                }
                is String -> when (m) {
                    "size", "length" -> receiver.length.toLong()
                    "empty" -> receiver.isEmpty()
                    "substr" -> {
                        val start = asDouble(args.getOrNull(0) ?: 0L, expr.line).toInt().coerceIn(0, receiver.length)
                        val count = args.getOrNull(1)?.let { asDouble(it, expr.line).toInt() } ?: (receiver.length - start)
                        receiver.substring(start, (start + count).coerceAtMost(receiver.length))
                    }
                    else -> throw VmRuntimeException(expr.line, "string has no member '$m'")
                }
                else -> throw VmRuntimeException(expr.line, "Cannot invoke '.$m()' on receiver")
            }
        }

        val fnName = (expr.callee as? CppIdentExpr)?.name
            ?: throw VmRuntimeException(expr.line, "Invalid function call")

        // Special std::swap(a, b) & getline(cin, s)
        if (fnName == "swap" && expr.args.size == 2) {
            val a = evalExpr(expr.args[0], scope)
            val b = evalExpr(expr.args[1], scope)
            assignToTarget(expr.args[0], b, scope, expr.line)
            assignToTarget(expr.args[1], a, scope, expr.line)
            return null
        }
        if (fnName == "getline" && expr.args.size >= 2) {
            val lineStr = stdinLines.removeFirstOrNull() ?: ""
            assignToTarget(expr.args[1], lineStr, scope, expr.line)
            return lineStr.isNotEmpty()
        }

        val args = expr.args.map { evalExpr(it, scope) }
        val userFn = functions[fnName]
        if (userFn != null) return callFunction(userFn, args, expr.line)

        return when (fnName) {
            "printf" -> {
                val fmt = cppStr(args.firstOrNull())
                val formatted = formatPrintf(fmt, args.drop(1))
                output.append(formatted)
                formatted.length.toLong()
            }
            "sort" -> {
                val ref = args.firstOrNull() as? CppVectorRef
                    ?: throw VmRuntimeException(expr.line, "sort() expects vec.begin(), vec.end()")
                ref.list.sortWith(::compareCpp)
                null
            }
            "reverse" -> {
                val ref = args.firstOrNull() as? CppVectorRef
                    ?: throw VmRuntimeException(expr.line, "reverse() expects vec.begin(), vec.end()")
                ref.list.reverse()
                null
            }
            "abs", "fabs" -> {
                val x = args.firstOrNull()
                if (x is Long) abs(x) else abs(asDouble(x, expr.line))
            }
            "sqrt" -> sqrt(asDouble(args.firstOrNull(), expr.line))
            "pow" -> asDouble(args.getOrNull(0), expr.line).pow(asDouble(args.getOrNull(1), expr.line))
            "floor" -> floor(asDouble(args.firstOrNull(), expr.line))
            "ceil" -> ceil(asDouble(args.firstOrNull(), expr.line))
            "sin" -> sin(asDouble(args.firstOrNull(), expr.line))
            "cos" -> cos(asDouble(args.firstOrNull(), expr.line))
            "min" -> if (compareCpp(args.getOrNull(0), args.getOrNull(1)) <= 0) args[0] else args[1]
            "max" -> if (compareCpp(args.getOrNull(0), args.getOrNull(1)) >= 0) args[0] else args[1]
            "to_string" -> cppStr(args.firstOrNull())
            "stoi", "stol" -> cppStr(args.firstOrNull()).trim().toLongOrNull() ?: 0L
            "stod" -> cppStr(args.firstOrNull()).trim().toDoubleOrNull() ?: 0.0
            else -> throw VmRuntimeException(expr.line, "Undefined function '$fnName()'")
        }
    }

    private fun formatPrintf(fmt: String, args: List<Any?>): String {
        var idx = 0
        return Regex("%[-+#0 ]*\\d*(?:\\.\\d+)?[dfsclx%]").replace(fmt) { match ->
            val spec = match.value
            if (spec == "%%") "%"
            else {
                val arg = args.getOrNull(idx++)
                when (spec.last()) {
                    'd', 'l' -> asDouble(arg, 1).toLong().toString()
                    'f' -> {
                        val precision = Regex("\\.(\\d+)").find(spec)?.groupValues?.get(1)?.toIntOrNull() ?: 6
                        "%.${precision}f".format(asDouble(arg, 1))
                    }
                    'x' -> asDouble(arg, 1).toLong().toString(16)
                    else -> cppStr(arg)
                }
            }
        }
    }

    private fun applyMath(l: Any?, op: CppTokenType, r: Any?, line: Int): Any {
        return when (op) {
            CppTokenType.PLUS -> when {
                l is String || r is String -> cppStr(l) + cppStr(r)
                l is Long && r is Long -> l + r
                else -> asDouble(l, line) + asDouble(r, line)
            }
            CppTokenType.MINUS -> if (l is Long && r is Long) l - r else asDouble(l, line) - asDouble(r, line)
            CppTokenType.STAR -> if (l is Long && r is Long) l * r else asDouble(l, line) * asDouble(r, line)
            CppTokenType.SLASH -> {
                val b = asDouble(r, line)
                if (b == 0.0) throw VmRuntimeException(line, "Division by zero")
                if (l is Long && r is Long) l / r else asDouble(l, line) / b
            }
            CppTokenType.PERCENT -> {
                val b = asDouble(r, line).toLong()
                if (b == 0L) throw VmRuntimeException(line, "Modulo by zero")
                asDouble(l, line).toLong() % b
            }
            else -> 0L
        }
    }

    private fun coerceForType(typeName: String, value: Any?): Any? = when {
        typeName.startsWith("vector") -> (value as? MutableList<*>) ?: mutableListOf<Any?>()
        typeName == "int" || typeName == "long" || typeName == "long long" -> (value as? Number)?.toLong() ?: value
        typeName == "double" || typeName == "float" -> (value as? Number)?.toDouble() ?: value
        typeName == "bool" -> isTruthy(value)
        typeName == "string" -> cppStr(value)
        else -> value
    }

    private fun defaultForType(typeName: String): Any = when {
        typeName.startsWith("vector") -> mutableListOf<Any?>()
        typeName == "double" || typeName == "float" -> 0.0
        typeName == "bool" -> false
        typeName == "string" -> ""
        else -> 0L
    }

    private fun compareCpp(a: Any?, b: Any?): Int = when {
        a is Number && b is Number -> a.toDouble().compareTo(b.toDouble())
        a is String && b is String -> a.compareTo(b)
        else -> cppStr(a).compareTo(cppStr(b))
    }

    private fun asDouble(v: Any?, line: Int): Double = when (v) {
        is Long -> v.toDouble()
        is Double -> v
        is Int -> v.toDouble()
        is Boolean -> if (v) 1.0 else 0.0
        else -> throw VmRuntimeException(line, "Expected numeric expression, got '${cppStr(v)}'")
    }

    private fun isTruthy(v: Any?): Boolean = when (v) {
        null -> false
        is Boolean -> v
        is Long -> v != 0L
        is Double -> v != 0.0
        is String -> v.isNotEmpty()
        else -> true
    }

    private fun cppStr(v: Any?): String = when (v) {
        null -> ""
        true -> "1"
        false -> "0"
        is List<*> -> "{${v.joinToString(", ") { cppStr(it) }}}"
        else -> v.toString()
    }
}

object CppEngine {
    fun execute(source: String, stdin: String): ExecutionResult {
        val compileStart = System.nanoTime()
        return try {
            val tokens = CppLexer(source).tokenize()
            val program = CppParser(tokens).parse()
            val compileMs = ((System.nanoTime() - compileStart) / 1_000_000L).coerceAtLeast(1L)

            val runStart = System.nanoTime()
            val (stdout, retVal, steps) = CppRuntime(program, stdin).run()
            val runMs = ((System.nanoTime() - runStart) / 1_000_000L).coerceAtLeast(1L)

            val astSummary = buildString {
                appendLine("C++ Translation Unit (${program.functions.size} functions, ${program.globals.size} globals)")
                program.functions.forEach { fn ->
                    val sig = fn.params.joinToString(", ") { "${it.typeName}${if (it.isRef) "&" else ""} ${it.name}" }
                    appendLine("  ${fn.returnType} ${fn.name}($sig) [line ${fn.line}, ${fn.body.size} stmts]")
                }
            }.trimEnd()

            val irPreview = buildList {
                add("; On-Device C++17 AST & Runtime Engine")
                program.functions.forEach { fn ->
                    add("define ${fn.returnType} @${fn.name}(${fn.params.joinToString(", ") { it.typeName }}) {")
                    add("  ; ${fn.body.size} statements compiled")
                    add("}")
                }
                add("; Executed $steps runtime steps | exit=$retVal")
            }

            ExecutionResult(
                success = true,
                stdout = stdout.trimEnd('\n'),
                stderr = "",
                returnValue = retVal,
                durationMs = runMs,
                compileDurationMs = compileMs,
                inspection = CompilerInspection(
                    tokenCount = (tokens.size - 1).coerceAtLeast(0),
                    tokensPreview = tokens.dropLast(1).take(80).map { "${it.type}(${it.lexeme})" },
                    astSummary = astSummary,
                    bytecodeDisassembly = irPreview,
                    instructionCount = steps,
                ),
            )
        } catch (e: CompileException) {
            val elapsed = ((System.nanoTime() - compileStart) / 1_000_000L).coerceAtLeast(1L)
            ExecutionResult(
                success = false,
                stdout = "",
                stderr = e.message,
                durationMs = elapsed,
                compileDurationMs = elapsed,
                diagnostics = listOf(CompilerDiagnostic(e.line, e.column, e.message, DiagnosticSeverity.ERROR, e.stage)),
            )
        } catch (e: VmRuntimeException) {
            ExecutionResult(
                success = false,
                stdout = "",
                stderr = "RuntimeError (Line ${e.line}): ${e.message}",
                diagnostics = listOf(CompilerDiagnostic(e.line, 1, e.message, DiagnosticSeverity.ERROR, "C++ Runtime")),
            )
        }
    }
}
