package com.example.compiler

import kotlin.math.*

private class PyReturnSignal(val value: Any?) : RuntimeException(null, null, false, false)
private class PyBreakSignal : RuntimeException(null, null, false, false)
private class PyContinueSignal : RuntimeException(null, null, false, false)

private data class PyFunction(
    val name: String,
    val params: List<Pair<String, PyExpr?>>,
    val body: List<PyStmt>,
    val closure: PyEnv,
)

private data class PyLambda(
    val params: List<String>,
    val body: PyExpr,
    val closure: PyEnv,
)

private data class PyTuple(val items: List<Any?>)

private class PyEnv(val parent: PyEnv? = null) {
    val values = linkedMapOf<String, Any?>()

    fun get(name: String, line: Int): Any? {
        if (values.containsKey(name)) return values[name]
        if (parent != null) return parent.get(name, line)
        throw VmRuntimeException(line, "NameError: name '$name' is not defined")
    }

    fun set(name: String, value: Any?) {
        values[name] = value
    }
}

class PythonEvaluator(stdin: String) {
    private val output = StringBuilder()
    private val stdinLines = if (stdin.isEmpty()) ArrayDeque() else ArrayDeque(stdin.lines())
    private val globalEnv = PyEnv()
    private var steps = 0
    private var callDepth = 0
    private val startNs = System.nanoTime()

    fun execute(stmts: List<PyStmt>): Pair<String, Int> {
        execBlock(stmts, globalEnv)
        return output.toString() to steps
    }

    private fun tick(line: Int) {
        steps++
        if (steps > 250_000) throw VmRuntimeException(line, "Execution stopped: exceeded 250,000 steps")
        if ((steps and 4095) == 0 && (System.nanoTime() - startNs) > 3_000_000_000L) {
            throw VmRuntimeException(line, "TimeoutError: execution exceeded 3000 ms")
        }
    }

    private fun execBlock(stmts: List<PyStmt>, env: PyEnv) {
        for (s in stmts) execStmt(s, env)
    }

    @Suppress("UNCHECKED_CAST")
    private fun execStmt(stmt: PyStmt, env: PyEnv) {
        tick(stmt.line)
        when (stmt) {
            is PyPassStmt -> Unit
            is PyBreakStmt -> throw PyBreakSignal()
            is PyContinueStmt -> throw PyContinueSignal()
            is PyReturnStmt -> throw PyReturnSignal(stmt.value?.let { evalExpr(it, env) })
            is PyDefStmt -> env.set(stmt.name, PyFunction(stmt.name, stmt.params, stmt.body, env))
            is PyExprStmt -> evalExpr(stmt.expr, env)
            is PyIfStmt -> {
                for ((cond, body) in stmt.branches) {
                    if (isTruthy(evalExpr(cond, env))) {
                        execBlock(body, env)
                        return
                    }
                }
                stmt.elseBody?.let { execBlock(it, env) }
            }
            is PyWhileStmt -> {
                while (isTruthy(evalExpr(stmt.cond, env))) {
                    tick(stmt.line)
                    try {
                        execBlock(stmt.body, env)
                    } catch (_: PyContinueSignal) {
                        continue
                    } catch (_: PyBreakSignal) {
                        break
                    }
                }
            }
            is PyForStmt -> {
                val iterVal = toIterable(evalExpr(stmt.iterable, env), stmt.line)
                for (item in iterVal) {
                    tick(stmt.line)
                    if (stmt.targets.size == 1) {
                        env.set(stmt.targets[0], item)
                    } else {
                        val unpacked = toIterable(item, stmt.line)
                        if (unpacked.size != stmt.targets.size) {
                            throw VmRuntimeException(stmt.line, "ValueError: cannot unpack ${unpacked.size} values into ${stmt.targets.size} targets")
                        }
                        stmt.targets.forEachIndexed { i, name -> env.set(name, unpacked[i]) }
                    }
                    try {
                        execBlock(stmt.body, env)
                    } catch (_: PyContinueSignal) {
                        continue
                    } catch (_: PyBreakSignal) {
                        break
                    }
                }
            }
            is PyAssignStmt -> {
                val rhs = evalExpr(stmt.value, env)
                if (stmt.targets.size > 1 && stmt.op == PyTokenType.EQ) {
                    val items = toIterable(rhs, stmt.line)
                    if (items.size != stmt.targets.size) {
                        throw VmRuntimeException(stmt.line, "ValueError: unpacking mismatch")
                    }
                    stmt.targets.forEachIndexed { idx, t -> assignSingle(t, items[idx], PyTokenType.EQ, env, stmt.line) }
                } else {
                    assignSingle(stmt.targets[0], rhs, stmt.op, env, stmt.line)
                }
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun assignSingle(target: PyExpr, rhs: Any?, op: PyTokenType, env: PyEnv, line: Int) {
        val newVal = if (op == PyTokenType.EQ) rhs else {
            val prev = evalExpr(target, env)
            when (op) {
                PyTokenType.PLUS_EQ -> applyBinary(prev, "+", rhs, line)
                PyTokenType.MINUS_EQ -> applyBinary(prev, "-", rhs, line)
                PyTokenType.STAR_EQ -> applyBinary(prev, "*", rhs, line)
                PyTokenType.SLASH_EQ -> applyBinary(prev, "/", rhs, line)
                PyTokenType.PERCENT_EQ -> applyBinary(prev, "%", rhs, line)
                else -> rhs
            }
        }
        when (target) {
            is PyIdentExpr -> env.set(target.name, newVal)
            is PyIndexExpr -> {
                val col = evalExpr(target.target, env)
                val idx = evalExpr(target.index, env)
                when (col) {
                    is MutableList<*> -> {
                        val list = col as MutableList<Any?>
                        val i = normalizeIndex(asNum(idx, line).toInt(), list.size, line)
                        list[i] = newVal
                    }
                    is MutableMap<*, *> -> {
                        (col as MutableMap<Any?, Any?>)[idx] = newVal
                    }
                    else -> throw VmRuntimeException(line, "TypeError: object does not support item assignment")
                }
            }
            else -> throw VmRuntimeException(line, "SyntaxError: invalid assignment target")
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun evalExpr(expr: PyExpr, env: PyEnv): Any? {
        tick(expr.line)
        return when (expr) {
            is PyNumExpr -> if (expr.isInt) expr.value.toLong() else expr.value
            is PyStrExpr -> expr.value
            is PyBoolExpr -> expr.value
            is PyNoneExpr -> null
            is PyIdentExpr -> env.get(expr.name, expr.line)
            is PyLambdaExpr -> PyLambda(expr.params, expr.body, env)
            is PyTupleExpr -> PyTuple(expr.elements.map { evalExpr(it, env) })
            is PyListExpr -> expr.elements.map { evalExpr(it, env) }.toMutableList()
            is PyDictExpr -> {
                val map = linkedMapOf<Any?, Any?>()
                for ((k, v) in expr.entries) map[evalExpr(k, env)] = evalExpr(v, env)
                map
            }
            is PyListCompExpr -> {
                val iterVal = toIterable(evalExpr(expr.iterable, env), expr.line)
                val result = mutableListOf<Any?>()
                val compEnv = PyEnv(env)
                for (item in iterVal) {
                    tick(expr.line)
                    compEnv.set(expr.varName, item)
                    if (expr.condition == null || isTruthy(evalExpr(expr.condition, compEnv))) {
                        result += evalExpr(expr.element, compEnv)
                    }
                }
                result
            }
            is PyFStrExpr -> evalFString(expr.template, env, expr.line)
            is PyTernaryExpr -> {
                if (isTruthy(evalExpr(expr.cond, env))) evalExpr(expr.thenExpr, env)
                else evalExpr(expr.elseExpr, env)
            }
            is PyUnaryExpr -> {
                val v = evalExpr(expr.operand, env)
                when (expr.op) {
                    PyTokenType.NOT -> !isTruthy(v)
                    PyTokenType.MINUS -> if (v is Long) -v else -asNum(v, expr.line)
                    PyTokenType.PLUS -> v
                    else -> v
                }
            }
            is PyBinaryExpr -> {
                when (expr.op) {
                    "and" -> {
                        val l = evalExpr(expr.left, env)
                        if (!isTruthy(l)) l else evalExpr(expr.right, env)
                    }
                    "or" -> {
                        val l = evalExpr(expr.left, env)
                        if (isTruthy(l)) l else evalExpr(expr.right, env)
                    }
                    else -> applyBinary(evalExpr(expr.left, env), expr.op, evalExpr(expr.right, env), expr.line)
                }
            }
            is PyIndexExpr -> {
                val target = evalExpr(expr.target, env)
                val idx = evalExpr(expr.index, env)
                when (target) {
                    is List<*> -> target[normalizeIndex(asNum(idx, expr.line).toInt(), target.size, expr.line)]
                    is PyTuple -> target.items[normalizeIndex(asNum(idx, expr.line).toInt(), target.items.size, expr.line)]
                    is String -> target[normalizeIndex(asNum(idx, expr.line).toInt(), target.length, expr.line)].toString()
                    is Map<*, *> -> {
                        if (!target.containsKey(idx)) throw VmRuntimeException(expr.line, "KeyError: ${pyRepr(idx)}")
                        target[idx]
                    }
                    else -> throw VmRuntimeException(expr.line, "TypeError: object is not subscriptable")
                }
            }
            is PySliceExpr -> evalSlice(expr, env)
            is PyAttrExpr -> throw VmRuntimeException(expr.line, "Attribute '${expr.attr}' must be called as a method")
            is PyCallExpr -> evalCall(expr, env)
        }
    }

    private fun evalFString(template: String, env: PyEnv, line: Int): String {
        val sb = StringBuilder()
        var i = 0
        while (i < template.length) {
            if (template[i] == '{') {
                if (i + 1 < template.length && template[i + 1] == '{') {
                    sb.append('{'); i += 2; continue
                }
                val end = template.indexOf('}', i + 1)
                if (end < 0) throw VmRuntimeException(line, "f-string: unmatched '{'")
                val inner = template.substring(i + 1, end)
                val colonIdx = inner.indexOf(':')
                val exprText = if (colonIdx >= 0) inner.substring(0, colonIdx) else inner
                val fmtSpec = if (colonIdx >= 0) inner.substring(colonIdx + 1) else null
                val subTokens = PythonLexer(exprText).tokenize()
                val subExpr = PythonParser(subTokens).expression()
                val value = evalExpr(subExpr, env)
                sb.append(formatWithSpec(value, fmtSpec))
                i = end + 1
            } else if (template[i] == '}' && i + 1 < template.length && template[i + 1] == '}') {
                sb.append('}'); i += 2
            } else {
                sb.append(template[i++])
            }
        }
        return sb.toString()
    }

    private fun formatWithSpec(value: Any?, spec: String?): String {
        if (spec == null) return pyStr(value)
        val match = Regex("\\.(\\d+)f").find(spec)
        if (match != null && (value is Double || value is Long)) {
            val digits = match.groupValues[1].toInt()
            return "%.${digits}f".format((value as Number).toDouble())
        }
        return pyStr(value)
    }

    private fun evalSlice(expr: PySliceExpr, env: PyEnv): Any {
        val target = evalExpr(expr.target, env)
        val step = expr.step?.let { asNum(evalExpr(it, env), expr.line).toInt() } ?: 1
        if (step == 0) throw VmRuntimeException(expr.line, "ValueError: slice step cannot be zero")

        val size = when (target) {
            is List<*> -> target.size
            is String -> target.length
            is PyTuple -> target.items.size
            else -> throw VmRuntimeException(expr.line, "TypeError: object is not sliceable")
        }

        val start = expr.start?.let {
            val s = asNum(evalExpr(it, env), expr.line).toInt()
            if (s < 0) (size + s).coerceAtLeast(0) else s.coerceAtMost(size)
        } ?: if (step > 0) 0 else size - 1

        val stop = expr.stop?.let {
            val e = asNum(evalExpr(it, env), expr.line).toInt()
            if (e < 0) (size + e).coerceAtLeast(-1) else e.coerceAtMost(size)
        } ?: if (step > 0) size else -1

        val indices = mutableListOf<Int>()
        var idx = start
        while ((step > 0 && idx < stop) || (step < 0 && idx > stop)) {
            if (idx in 0 until size) indices += idx
            idx += step
        }

        return when (target) {
            is String -> indices.map { target[it] }.joinToString("")
            is PyTuple -> PyTuple(indices.map { target.items[it] })
            is List<*> -> indices.map { target[it] }.toMutableList()
            else -> emptyList<Any?>()
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun evalCall(expr: PyCallExpr, env: PyEnv): Any? {
        if (expr.callee is PyAttrExpr) {
            val receiver = evalExpr(expr.callee.target, env)
            val args = expr.args.map { evalExpr(it, env) }
            return invokeMethod(receiver, expr.callee.attr, args, expr.line)
        }
        val args = expr.args.map { evalExpr(it, env) }
        val kwargs = expr.kwargs.associate { (k, v) -> k to evalExpr(v, env) }

        if (expr.callee is PyIdentExpr) {
            val builtin = tryInvokeBuiltin(expr.callee.name, args, kwargs, expr.line)
            if (builtin.first) return builtin.second
        }

        val fn = evalExpr(expr.callee, env)
        return invokeCallable(fn, args, kwargs, expr.line)
    }

    private fun invokeCallable(fn: Any?, args: List<Any?>, kwargs: Map<String, Any?>, line: Int): Any? {
        if (callDepth >= 200) throw VmRuntimeException(line, "RecursionError: maximum recursion depth exceeded")
        return when (fn) {
            is PyFunction -> {
                callDepth++
                try {
                    val fnEnv = PyEnv(fn.closure)
                    fn.params.forEachIndexed { idx, (pName, defaultExpr) ->
                        val value = when {
                            idx < args.size -> args[idx]
                            kwargs.containsKey(pName) -> kwargs[pName]
                            defaultExpr != null -> evalExpr(defaultExpr, fn.closure)
                            else -> throw VmRuntimeException(line, "TypeError: ${fn.name}() missing required argument '$pName'")
                        }
                        fnEnv.set(pName, value)
                    }
                    try {
                        execBlock(fn.body, fnEnv)
                        null
                    } catch (ret: PyReturnSignal) {
                        ret.value
                    }
                } finally {
                    callDepth--
                }
            }
            is PyLambda -> {
                callDepth++
                try {
                    val fnEnv = PyEnv(fn.closure)
                    fn.params.forEachIndexed { idx, pName ->
                        fnEnv.set(pName, args.getOrNull(idx))
                    }
                    evalExpr(fn.body, fnEnv)
                } finally {
                    callDepth--
                }
            }
            else -> throw VmRuntimeException(line, "TypeError: object is not callable")
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun tryInvokeBuiltin(name: String, args: List<Any?>, kwargs: Map<String, Any?>, line: Int): Pair<Boolean, Any?> {
        val result: Any? = when (name) {
            "print" -> {
                val sep = kwargs["sep"]?.let(::pyStr) ?: " "
                val end = kwargs["end"]?.let(::pyStr) ?: "\n"
                output.append(args.joinToString(sep) { pyStr(it) }).append(end)
                null
            }
            "len" -> when (val x = args.firstOrNull()) {
                is String -> x.length.toLong()
                is List<*> -> x.size.toLong()
                is PyTuple -> x.items.size.toLong()
                is Map<*, *> -> x.size.toLong()
                else -> throw VmRuntimeException(line, "TypeError: object has no len()")
            }
            "range" -> {
                val start = if (args.size >= 2) asNum(args[0], line).toInt() else 0
                val stop = if (args.size >= 2) asNum(args[1], line).toInt() else asNum(args.getOrNull(0), line).toInt()
                val step = if (args.size >= 3) asNum(args[2], line).toInt() else 1
                if (step == 0) throw VmRuntimeException(line, "ValueError: range() arg 3 must not be zero")
                val res = mutableListOf<Any?>()
                var cur = start
                while ((step > 0 && cur < stop) || (step < 0 && cur > stop)) {
                    res += cur.toLong()
                    cur += step
                    if (res.size > 100_000) throw VmRuntimeException(line, "MemoryError: range too large")
                }
                res
            }
            "sum" -> {
                var total = 0.0
                var allInt = true
                for (item in toIterable(args.firstOrNull(), line)) {
                    if (item !is Long) allInt = false
                    total += asNum(item, line)
                }
                if (allInt) total.toLong() else total
            }
            "min" -> {
                val items = if (args.size == 1) toIterable(args[0], line) else args
                items.minByOrNull { asNum(it, line) }
            }
            "max" -> {
                val items = if (args.size == 1) toIterable(args[0], line) else args
                items.maxByOrNull { asNum(it, line) }
            }
            "abs" -> {
                val x = args.firstOrNull()
                if (x is Long) abs(x) else abs(asNum(x, line))
            }
            "round" -> {
                val v = asNum(args.firstOrNull(), line)
                val digits = args.getOrNull(1)?.let { asNum(it, line).toInt() }
                if (digits == null) round(v).toLong()
                else {
                    val p = 10.0.pow(digits)
                    round(v * p) / p
                }
            }
            "pow" -> asNum(args.getOrNull(0), line).pow(asNum(args.getOrNull(1), line))
            "int" -> when (val x = args.firstOrNull()) {
                is Long -> x
                is Double -> x.toLong()
                is Boolean -> if (x) 1L else 0L
                is String -> x.trim().toLongOrNull() ?: throw VmRuntimeException(line, "ValueError: invalid int '$x'")
                else -> 0L
            }
            "float" -> when (val x = args.firstOrNull()) {
                is Number -> x.toDouble()
                is String -> x.trim().toDoubleOrNull() ?: throw VmRuntimeException(line, "ValueError: invalid float '$x'")
                else -> 0.0
            }
            "str" -> pyStr(args.firstOrNull())
            "bool" -> isTruthy(args.firstOrNull())
            "list" -> toIterable(args.firstOrNull() ?: emptyList<Any?>(), line).toMutableList()
            "sorted" -> {
                val items = toIterable(args.firstOrNull(), line).toMutableList()
                val rev = isTruthy(kwargs["reverse"])
                val keyFn = kwargs["key"]
                items.sortWith { a, b ->
                    val ka = if (keyFn != null) invokeCallable(keyFn, listOf(a), emptyMap(), line) else a
                    val kb = if (keyFn != null) invokeCallable(keyFn, listOf(b), emptyMap(), line) else b
                    val cmp = comparePy(ka, kb)
                    if (rev) -cmp else cmp
                }
                items
            }
            "reversed" -> toIterable(args.firstOrNull(), line).reversed().toMutableList()
            "enumerate" -> {
                val start = args.getOrNull(1)?.let { asNum(it, line).toInt() } ?: 0
                toIterable(args.firstOrNull(), line).mapIndexed { i, v -> PyTuple(listOf((i + start).toLong(), v)) }.toMutableList()
            }
            "zip" -> {
                val lists = args.map { toIterable(it, line) }
                val minLen = lists.minOfOrNull { it.size } ?: 0
                (0 until minLen).map { idx -> PyTuple(lists.map { it[idx] }) }.toMutableList()
            }
            "map" -> {
                val fn = args.getOrNull(0)
                toIterable(args.getOrNull(1), line).map { invokeCallable(fn, listOf(it), emptyMap(), line) }.toMutableList()
            }
            "filter" -> {
                val fn = args.getOrNull(0)
                toIterable(args.getOrNull(1), line).filter { isTruthy(invokeCallable(fn, listOf(it), emptyMap(), line)) }.toMutableList()
            }
            "input" -> {
                args.firstOrNull()?.let { output.append(pyStr(it)) }
                stdinLines.removeFirstOrNull() ?: ""
            }
            "type" -> when (args.firstOrNull()) {
                null -> "<class 'NoneType'>"
                is Long -> "<class 'int'>"
                is Double -> "<class 'float'>"
                is Boolean -> "<class 'bool'>"
                is String -> "<class 'str'>"
                is List<*> -> "<class 'list'>"
                is Map<*, *> -> "<class 'dict'>"
                is PyTuple -> "<class 'tuple'>"
                else -> "<class 'function'>"
            }
            "chr" -> asNum(args.firstOrNull(), line).toInt().toChar().toString()
            "ord" -> (args.firstOrNull() as? String)?.firstOrNull()?.code?.toLong()
                ?: throw VmRuntimeException(line, "TypeError: ord() expected single character")
            else -> return false to null
        }
        return true to result
    }

    @Suppress("UNCHECKED_CAST")
    private fun invokeMethod(receiver: Any?, method: String, args: List<Any?>, line: Int): Any? {
        return when (receiver) {
            is MutableList<*> -> {
                val list = receiver as MutableList<Any?>
                when (method) {
                    "append" -> { list += args.firstOrNull(); null }
                    "pop" -> if (list.isEmpty()) throw VmRuntimeException(line, "IndexError: pop from empty list") else list.removeAt(list.lastIndex)
                    "extend" -> { list.addAll(toIterable(args.firstOrNull(), line)); null }
                    "sort" -> { list.sortWith(::comparePy); null }
                    "reverse" -> { list.reverse(); null }
                    "count" -> list.count { it == args.firstOrNull() }.toLong()
                    "copy" -> list.toMutableList()
                    else -> throw VmRuntimeException(line, "AttributeError: 'list' object has no attribute '$method'")
                }
            }
            is String -> when (method) {
                "upper" -> receiver.uppercase()
                "lower" -> receiver.lowercase()
                "title" -> receiver.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
                "strip" -> receiver.trim()
                "split" -> {
                    val sep = args.firstOrNull()?.let(::pyStr)
                    if (sep == null) receiver.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.toMutableList<Any?>()
                    else receiver.split(sep).toMutableList<Any?>()
                }
                "join" -> toIterable(args.firstOrNull(), line).joinToString(receiver) { pyStr(it) }
                "replace" -> receiver.replace(pyStr(args.getOrNull(0)), pyStr(args.getOrNull(1)))
                "startswith" -> receiver.startsWith(pyStr(args.getOrNull(0)))
                "endswith" -> receiver.endsWith(pyStr(args.getOrNull(0)))
                "find" -> receiver.indexOf(pyStr(args.getOrNull(0))).toLong()
                else -> throw VmRuntimeException(line, "AttributeError: 'str' object has no attribute '$method'")
            }
            is MutableMap<*, *> -> {
                val map = receiver as MutableMap<Any?, Any?>
                when (method) {
                    "keys" -> map.keys.toMutableList()
                    "values" -> map.values.toMutableList()
                    "items" -> map.entries.map { PyTuple(listOf(it.key, it.value)) }.toMutableList()
                    "get" -> if (map.containsKey(args.getOrNull(0))) map[args.getOrNull(0)] else args.getOrNull(1)
                    "pop" -> map.remove(args.getOrNull(0))
                    else -> throw VmRuntimeException(line, "AttributeError: 'dict' object has no attribute '$method'")
                }
            }
            else -> throw VmRuntimeException(line, "AttributeError: object has no attribute '$method'")
        }
    }

    private fun applyBinary(l: Any?, op: String, r: Any?, line: Int): Any? {
        return when (op) {
            "+" -> when {
                l is String && r is String -> l + r
                l is List<*> && r is List<*> -> (l + r).toMutableList()
                l is Long && r is Long -> l + r
                else -> asNum(l, line) + asNum(r, line)
            }
            "-" -> if (l is Long && r is Long) l - r else asNum(l, line) - asNum(r, line)
            "*" -> when {
                l is String && r is Number -> l.repeat(r.toInt().coerceAtLeast(0))
                r is String && l is Number -> r.repeat(l.toInt().coerceAtLeast(0))
                l is List<*> && r is Number -> buildList { repeat(r.toInt().coerceAtLeast(0)) { addAll(l) } }.toMutableList()
                l is Long && r is Long -> l * r
                else -> asNum(l, line) * asNum(r, line)
            }
            "/" -> {
                val b = asNum(r, line)
                if (b == 0.0) throw VmRuntimeException(line, "ZeroDivisionError: division by zero")
                asNum(l, line) / b
            }
            "//" -> {
                val b = asNum(r, line)
                if (b == 0.0) throw VmRuntimeException(line, "ZeroDivisionError: integer division by zero")
                floor(asNum(l, line) / b).toLong()
            }
            "%" -> {
                val b = asNum(r, line)
                if (b == 0.0) throw VmRuntimeException(line, "ZeroDivisionError: modulo by zero")
                if (l is Long && r is Long) ((l % r) + r) % r else ((asNum(l, line) % b) + b) % b
            }
            "**" -> {
                val res = asNum(l, line).pow(asNum(r, line))
                if (l is Long && r is Long && r >= 0 && res < Long.MAX_VALUE) res.toLong() else res
            }
            "==" -> compareEq(l, r)
            "!=" -> !compareEq(l, r)
            "<" -> comparePy(l, r) < 0
            "<=" -> comparePy(l, r) <= 0
            ">" -> comparePy(l, r) > 0
            ">=" -> comparePy(l, r) >= 0
            "in" -> containsPy(r, l, line)
            "not in" -> !containsPy(r, l, line)
            else -> throw VmRuntimeException(line, "Unsupported operator '$op'")
        }
    }

    private fun containsPy(container: Any?, elem: Any?, line: Int): Boolean = when (container) {
        is String -> container.contains(pyStr(elem))
        is List<*> -> container.any { compareEq(it, elem) }
        is PyTuple -> container.items.any { compareEq(it, elem) }
        is Map<*, *> -> container.containsKey(elem)
        else -> throw VmRuntimeException(line, "TypeError: argument is not iterable")
    }

    private fun compareEq(a: Any?, b: Any?): Boolean = when {
        a is Number && b is Number -> a.toDouble() == b.toDouble()
        else -> a == b
    }

    private fun comparePy(a: Any?, b: Any?): Int = when {
        a is Number && b is Number -> a.toDouble().compareTo(b.toDouble())
        a is String && b is String -> a.compareTo(b)
        else -> pyStr(a).compareTo(pyStr(b))
    }

    private fun normalizeIndex(i: Int, size: Int, line: Int): Int {
        val actual = if (i < 0) size + i else i
        if (actual !in 0 until size) throw VmRuntimeException(line, "IndexError: index $i out of range (len=$size)")
        return actual
    }

    private fun toIterable(value: Any?, line: Int): List<Any?> = when (value) {
        is List<*> -> value
        is PyTuple -> value.items
        is String -> value.map { it.toString() }
        is Map<*, *> -> value.keys.toList()
        else -> throw VmRuntimeException(line, "TypeError: object is not iterable")
    }

    private fun asNum(v: Any?, line: Int): Double = when (v) {
        is Long -> v.toDouble()
        is Double -> v
        is Int -> v.toDouble()
        is Boolean -> if (v) 1.0 else 0.0
        else -> throw VmRuntimeException(line, "TypeError: expected number, got ${pyStr(v)}")
    }

    private fun isTruthy(v: Any?): Boolean = when (v) {
        null -> false
        is Boolean -> v
        is Long -> v != 0L
        is Double -> v != 0.0
        is String -> v.isNotEmpty()
        is List<*> -> v.isNotEmpty()
        is PyTuple -> v.items.isNotEmpty()
        is Map<*, *> -> v.isNotEmpty()
        else -> true
    }

    private fun pyRepr(v: Any?): String = when (v) {
        is String -> "'$v'"
        else -> pyStr(v)
    }

    private fun pyStr(v: Any?): String = when (v) {
        null -> "None"
        true -> "True"
        false -> "False"
        is List<*> -> "[${v.joinToString(", ") { pyRepr(it) }}]"
        is PyTuple -> if (v.items.size == 1) "(${pyRepr(v.items[0])},)" else "(${v.items.joinToString(", ") { pyRepr(it) }})"
        is Map<*, *> -> "{${v.entries.joinToString(", ") { "${pyRepr(it.key)}: ${pyRepr(it.value)}" }}}"
        else -> v.toString()
    }
}

object PythonEngine {
    fun execute(source: String, stdin: String): ExecutionResult {
        val compileStart = System.nanoTime()
        return try {
            val tokens = PythonLexer(source).tokenize()
            val stmts = PythonParser(tokens).parse()
            val compileMs = ((System.nanoTime() - compileStart) / 1_000_000L).coerceAtLeast(1L)

            val runStart = System.nanoTime()
            val (stdout, steps) = PythonEvaluator(stdin).execute(stmts)
            val runMs = ((System.nanoTime() - runStart) / 1_000_000L).coerceAtLeast(1L)

            val astLines = buildString {
                appendLine("Python Module (${stmts.size} top-level statements)")
                stmts.forEach { s -> appendLine("  ${s::class.simpleName} [line ${s.line}]") }
            }.trimEnd()

            ExecutionResult(
                success = true,
                stdout = stdout.trimEnd('\n'),
                stderr = "",
                durationMs = runMs,
                compileDurationMs = compileMs,
                inspection = CompilerInspection(
                    tokenCount = tokens.count { it.type != PyTokenType.NEWLINE && it.type != PyTokenType.EOF },
                    tokensPreview = tokens.filter { it.type != PyTokenType.NEWLINE && it.type != PyTokenType.EOF }
                        .take(80).map { "${it.type}(${it.lexeme})" },
                    astSummary = astLines,
                    bytecodeDisassembly = listOf(
                        "; On-Device Python 3 AST Runtime",
                        "; Parsed ${stmts.size} top-level nodes",
                        "; Executed $steps AST evaluation steps",
                    ),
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
                diagnostics = listOf(
                    CompilerDiagnostic(e.line, e.column, e.message, DiagnosticSeverity.ERROR, e.stage)
                ),
            )
        } catch (e: VmRuntimeException) {
            ExecutionResult(
                success = false,
                stdout = "",
                stderr = "Line ${e.line}: ${e.message}",
                diagnostics = listOf(
                    CompilerDiagnostic(e.line, 1, e.message, DiagnosticSeverity.ERROR, "PyVM")
                ),
            )
        }
    }
}
