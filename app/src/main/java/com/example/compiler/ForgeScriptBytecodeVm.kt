package com.example.compiler

import kotlin.math.*
import kotlin.random.Random

enum class FsOpCode {
    PUSH_CONST,
    PUSH_NULL,
    POP,
    DUP,
    LOAD_VAR,
    STORE_VAR,
    DEFINE_VAR,
    ADD,
    SUB,
    MUL,
    DIV,
    MOD,
    NEG,
    NOT,
    EQ,
    NEQ,
    LT,
    LTE,
    GT,
    GTE,
    JUMP,
    JUMP_IF_FALSE,
    JUMP_IF_TRUE,
    CALL,
    CALL_METHOD,
    RETURN,
    MAKE_ARRAY,
    MAKE_MAP,
    GET_INDEX,
    SET_INDEX,
    GET_PROP,
    SET_PROP,
    HALT,
}

data class FsInstruction(
    val op: FsOpCode,
    val operand: Int = 0,
    val extra: Int = 0,
    val line: Int = 1,
)

data class FsFunctionChunk(
    val name: String,
    val params: List<String>,
    val instructions: List<FsInstruction>,
    val constants: List<Any?>,
)

data class FsCompiledProgram(
    val mainChunk: FsFunctionChunk,
    val functions: Map<String, FsFunctionChunk>,
)

class ForgeScriptBytecodeCompiler {
    private val functions = linkedMapOf<String, FsFunctionChunk>()

    fun compile(program: FsProgram): FsCompiledProgram {
        val mainBuilder = ChunkBuilder("<main>", emptyList())
        // Hoist top-level functions first so mutual recursion works
        for (stmt in program.statements) {
            if (stmt is FsFnDecl) {
                functions[stmt.name] = compileFunction(stmt)
            }
        }
        for (stmt in program.statements) {
            if (stmt !is FsFnDecl) {
                mainBuilder.compileStmt(stmt)
            }
        }
        mainBuilder.emit(FsOpCode.HALT, line = program.statements.lastOrNull()?.line ?: 1)
        return FsCompiledProgram(mainBuilder.build(), functions.toMap())
    }

    private fun compileFunction(fn: FsFnDecl): FsFunctionChunk {
        val builder = ChunkBuilder(fn.name, fn.params)
        for (stmt in fn.body) {
            builder.compileStmt(stmt)
        }
        builder.emit(FsOpCode.PUSH_NULL, line = fn.line)
        builder.emit(FsOpCode.RETURN, line = fn.line)
        return builder.build()
    }

    private class LoopContext(
        val continueTarget: Int,
        val breakJumps: MutableList<Int> = mutableListOf(),
        val continueJumps: MutableList<Int> = mutableListOf(),
    )

    private inner class ChunkBuilder(
        private val name: String,
        private val params: List<String>,
    ) {
        private val code = mutableListOf<FsInstruction>()
        private val constants = mutableListOf<Any?>()
        private val loops = ArrayDeque<LoopContext>()

        fun build(): FsFunctionChunk = FsFunctionChunk(name, params, code.toList(), constants.toList())

        fun emit(op: FsOpCode, operand: Int = 0, extra: Int = 0, line: Int = 1): Int {
            code += FsInstruction(op, operand, extra, line)
            return code.lastIndex
        }

        private fun addConst(value: Any?): Int {
            val existing = constants.indexOfFirst { it == value && (it?.javaClass == value?.javaClass) }
            if (existing >= 0) return existing
            constants += value
            return constants.lastIndex
        }

        private fun patchJump(index: Int, target: Int = code.size) {
            val ins = code[index]
            code[index] = ins.copy(operand = target)
        }

        fun compileStmt(stmt: FsStmt) {
            when (stmt) {
                is FsFnDecl -> {
                    functions[stmt.name] = compileFunction(stmt)
                }
                is FsVarDecl -> {
                    if (stmt.initializer != null) {
                        compileExpr(stmt.initializer)
                    } else {
                        emit(FsOpCode.PUSH_NULL, line = stmt.line)
                    }
                    val nameIdx = addConst(stmt.name)
                    emit(FsOpCode.DEFINE_VAR, nameIdx, line = stmt.line)
                }
                is FsBlockStmt -> {
                    for (s in stmt.statements) compileStmt(s)
                }
                is FsExprStmt -> {
                    compileExpr(stmt.expr)
                    emit(FsOpCode.POP, line = stmt.line)
                }
                is FsIfStmt -> {
                    compileExpr(stmt.condition)
                    val jumpFalse = emit(FsOpCode.JUMP_IF_FALSE, 0, line = stmt.line)
                    compileStmt(stmt.thenBranch)
                    if (stmt.elseBranch != null) {
                        val jumpEnd = emit(FsOpCode.JUMP, 0, line = stmt.line)
                        patchJump(jumpFalse)
                        compileStmt(stmt.elseBranch)
                        patchJump(jumpEnd)
                    } else {
                        patchJump(jumpFalse)
                    }
                }
                is FsWhileStmt -> {
                    val loopStart = code.size
                    val ctx = LoopContext(continueTarget = loopStart)
                    loops.addLast(ctx)

                    compileExpr(stmt.condition)
                    val exitJump = emit(FsOpCode.JUMP_IF_FALSE, 0, line = stmt.line)
                    compileStmt(stmt.body)
                    emit(FsOpCode.JUMP, loopStart, line = stmt.line)
                    patchJump(exitJump)

                    ctx.breakJumps.forEach { patchJump(it) }
                    ctx.continueJumps.forEach { patchJump(it, loopStart) }
                    loops.removeLast()
                }
                is FsForStmt -> {
                    stmt.init?.let { compileStmt(it) }
                    val condStart = code.size
                    val ctx = LoopContext(continueTarget = -1)
                    loops.addLast(ctx)

                    val exitJump = if (stmt.condition != null) {
                        compileExpr(stmt.condition)
                        emit(FsOpCode.JUMP_IF_FALSE, 0, line = stmt.line)
                    } else null

                    compileStmt(stmt.body)

                    val incStart = code.size
                    ctx.continueJumps.forEach { patchJump(it, incStart) }
                    stmt.increment?.let {
                        compileExpr(it)
                        emit(FsOpCode.POP, line = stmt.line)
                    }
                    emit(FsOpCode.JUMP, condStart, line = stmt.line)
                    exitJump?.let { patchJump(it) }
                    ctx.breakJumps.forEach { patchJump(it) }
                    loops.removeLast()
                }
                is FsBreakStmt -> {
                    val ctx = loops.lastOrNull()
                        ?: throw CompileException(stmt.line, 1, "'break' used outside of loop", "Compiler")
                    ctx.breakJumps += emit(FsOpCode.JUMP, 0, line = stmt.line)
                }
                is FsContinueStmt -> {
                    val ctx = loops.lastOrNull()
                        ?: throw CompileException(stmt.line, 1, "'continue' used outside of loop", "Compiler")
                    ctx.continueJumps += emit(FsOpCode.JUMP, 0, line = stmt.line)
                }
                is FsReturnStmt -> {
                    if (stmt.value != null) compileExpr(stmt.value)
                    else emit(FsOpCode.PUSH_NULL, line = stmt.line)
                    emit(FsOpCode.RETURN, line = stmt.line)
                }
            }
        }

        private fun compileExpr(expr: FsExpr) {
            when (expr) {
                is FsNumberExpr -> emit(FsOpCode.PUSH_CONST, addConst(expr.value), line = expr.line)
                is FsStringExpr -> emit(FsOpCode.PUSH_CONST, addConst(expr.value), line = expr.line)
                is FsBoolExpr -> emit(FsOpCode.PUSH_CONST, addConst(expr.value), line = expr.line)
                is FsNullExpr -> emit(FsOpCode.PUSH_NULL, line = expr.line)
                is FsIdentExpr -> emit(FsOpCode.LOAD_VAR, addConst(expr.name), line = expr.line)
                is FsUnaryExpr -> {
                    compileExpr(expr.operand)
                    when (expr.op) {
                        FsTokenType.MINUS -> emit(FsOpCode.NEG, line = expr.line)
                        FsTokenType.BANG -> emit(FsOpCode.NOT, line = expr.line)
                        else -> throw CompileException(expr.line, 1, "Unsupported unary op ${expr.op}", "Compiler")
                    }
                }
                is FsBinaryExpr -> {
                    if (expr.op == FsTokenType.AND_AND) {
                        compileExpr(expr.left)
                        emit(FsOpCode.DUP, line = expr.line)
                        val shortCircuit = emit(FsOpCode.JUMP_IF_FALSE, 0, line = expr.line)
                        emit(FsOpCode.POP, line = expr.line)
                        compileExpr(expr.right)
                        patchJump(shortCircuit)
                        return
                    }
                    if (expr.op == FsTokenType.OR_OR) {
                        compileExpr(expr.left)
                        emit(FsOpCode.DUP, line = expr.line)
                        val shortCircuit = emit(FsOpCode.JUMP_IF_TRUE, 0, line = expr.line)
                        emit(FsOpCode.POP, line = expr.line)
                        compileExpr(expr.right)
                        patchJump(shortCircuit)
                        return
                    }
                    compileExpr(expr.left)
                    compileExpr(expr.right)
                    val op = when (expr.op) {
                        FsTokenType.PLUS -> FsOpCode.ADD
                        FsTokenType.MINUS -> FsOpCode.SUB
                        FsTokenType.STAR -> FsOpCode.MUL
                        FsTokenType.SLASH -> FsOpCode.DIV
                        FsTokenType.PERCENT -> FsOpCode.MOD
                        FsTokenType.EQ_EQ -> FsOpCode.EQ
                        FsTokenType.BANG_EQ -> FsOpCode.NEQ
                        FsTokenType.LT -> FsOpCode.LT
                        FsTokenType.LT_EQ -> FsOpCode.LTE
                        FsTokenType.GT -> FsOpCode.GT
                        FsTokenType.GT_EQ -> FsOpCode.GTE
                        else -> throw CompileException(expr.line, 1, "Unsupported binary op ${expr.op}", "Compiler")
                    }
                    emit(op, line = expr.line)
                }
                is FsAssignExpr -> compileAssign(expr)
                is FsArrayExpr -> {
                    expr.elements.forEach { compileExpr(it) }
                    emit(FsOpCode.MAKE_ARRAY, expr.elements.size, line = expr.line)
                }
                is FsMapExpr -> {
                    for ((k, v) in expr.entries) {
                        emit(FsOpCode.PUSH_CONST, addConst(k), line = expr.line)
                        compileExpr(v)
                    }
                    emit(FsOpCode.MAKE_MAP, expr.entries.size, line = expr.line)
                }
                is FsIndexExpr -> {
                    compileExpr(expr.target)
                    compileExpr(expr.index)
                    emit(FsOpCode.GET_INDEX, line = expr.line)
                }
                is FsMemberExpr -> {
                    compileExpr(expr.target)
                    emit(FsOpCode.GET_PROP, addConst(expr.member), line = expr.line)
                }
                is FsCallExpr -> {
                    if (expr.callee is FsMemberExpr) {
                        compileExpr(expr.callee.target)
                        expr.args.forEach { compileExpr(it) }
                        emit(
                            FsOpCode.CALL_METHOD,
                            operand = addConst(expr.callee.member),
                            extra = expr.args.size,
                            line = expr.line,
                        )
                    } else if (expr.callee is FsIdentExpr) {
                        expr.args.forEach { compileExpr(it) }
                        emit(
                            FsOpCode.CALL,
                            operand = addConst(expr.callee.name),
                            extra = expr.args.size,
                            line = expr.line,
                        )
                    } else {
                        throw CompileException(expr.line, 1, "Callee must be a function or method name", "Compiler")
                    }
                }
            }
        }

        private fun compileAssign(expr: FsAssignExpr) {
            val compoundOp: FsOpCode? = when (expr.op) {
                FsTokenType.PLUS_EQ -> FsOpCode.ADD
                FsTokenType.MINUS_EQ -> FsOpCode.SUB
                FsTokenType.STAR_EQ -> FsOpCode.MUL
                FsTokenType.SLASH_EQ -> FsOpCode.DIV
                else -> null
            }

            when (val target = expr.target) {
                is FsIdentExpr -> {
                    val idx = addConst(target.name)
                    if (compoundOp != null) {
                        emit(FsOpCode.LOAD_VAR, idx, line = expr.line)
                        compileExpr(expr.value)
                        emit(compoundOp, line = expr.line)
                    } else {
                        compileExpr(expr.value)
                    }
                    emit(FsOpCode.STORE_VAR, idx, line = expr.line)
                }
                is FsIndexExpr -> {
                    compileExpr(target.target)
                    compileExpr(target.index)
                    if (compoundOp != null) {
                        compileExpr(target)
                        compileExpr(expr.value)
                        emit(compoundOp, line = expr.line)
                    } else {
                        compileExpr(expr.value)
                    }
                    emit(FsOpCode.SET_INDEX, line = expr.line)
                }
                is FsMemberExpr -> {
                    compileExpr(target.target)
                    val propIdx = addConst(target.member)
                    if (compoundOp != null) {
                        compileExpr(target)
                        compileExpr(expr.value)
                        emit(compoundOp, line = expr.line)
                    } else {
                        compileExpr(expr.value)
                    }
                    emit(FsOpCode.SET_PROP, propIdx, line = expr.line)
                }
                else -> throw CompileException(expr.line, 1, "Invalid assignment target", "Compiler")
            }
        }
    }
}

object ForgeScriptDisassembler {
    fun disassemble(compiled: FsCompiledProgram): List<String> {
        val lines = mutableListOf<String>()
        appendChunk(compiled.mainChunk, lines)
        for ((_, fn) in compiled.functions) {
            lines += ""
            appendChunk(fn, lines)
        }
        return lines
    }

    private fun appendChunk(chunk: FsFunctionChunk, out: MutableList<String>) {
        out += "; == fn ${chunk.name}(${chunk.params.joinToString(", ")}) =="
        chunk.instructions.forEachIndexed { idx, ins ->
            val addr = idx.toString().padStart(4, '0')
            val opName = ins.op.name.padEnd(14)
            val detail = when (ins.op) {
                FsOpCode.PUSH_CONST, FsOpCode.LOAD_VAR, FsOpCode.STORE_VAR, FsOpCode.DEFINE_VAR, FsOpCode.GET_PROP, FsOpCode.SET_PROP -> {
                    val c = chunk.constants.getOrNull(ins.operand)
                    "${ins.operand.toString().padEnd(4)} ; ${formatConst(c)}"
                }
                FsOpCode.CALL, FsOpCode.CALL_METHOD -> {
                    val c = chunk.constants.getOrNull(ins.operand)
                    "${ins.operand} argc=${ins.extra} ; $c"
                }
                FsOpCode.JUMP, FsOpCode.JUMP_IF_FALSE, FsOpCode.JUMP_IF_TRUE -> {
                    "-> ${ins.operand.toString().padStart(4, '0')}"
                }
                FsOpCode.MAKE_ARRAY, FsOpCode.MAKE_MAP -> "count=${ins.operand}"
                else -> ""
            }
            out += "$addr  $opName $detail".trimEnd()
        }
    }

    private fun formatConst(value: Any?): String = when (value) {
        is String -> "\"$value\""
        is Double -> if (value % 1.0 == 0.0 && abs(value) < 1e15) value.toLong().toString() else value.toString()
        else -> value.toString()
    }
}

class ForgeScriptVm(
    private val compiled: FsCompiledProgram,
    stdin: String,
    private val maxInstructions: Int = 300_000,
    private val maxCallDepth: Int = 256,
) {
    private val output = StringBuilder()
    private val stdinLines = if (stdin.isEmpty()) ArrayDeque() else ArrayDeque(stdin.lines())
    private val globals = linkedMapOf<String, Any?>()
    private val stack = mutableListOf<Any?>()
    private var instructionCount = 0
    private var peakStackDepth = 0

    private data class CallFrame(
        val chunk: FsFunctionChunk,
        var ip: Int = 0,
        val locals: MutableMap<String, Any?> = linkedMapOf(),
        val isGlobalFrame: Boolean = false,
    )

    private val frames = ArrayDeque<CallFrame>()

    data class VmRunStats(
        val stdout: String,
        val returnValue: String?,
        val instructionCount: Int,
        val peakStackDepth: Int,
    )

    fun run(): VmRunStats {
        frames.addLast(CallFrame(compiled.mainChunk, isGlobalFrame = true))
        val startNs = System.nanoTime()

        while (frames.isNotEmpty()) {
            val frame = frames.last()
            if (frame.ip >= frame.chunk.instructions.size) {
                frames.removeLast()
                continue
            }
            val ins = frame.chunk.instructions[frame.ip++]
            instructionCount++
            if (instructionCount > maxInstructions) {
                throw VmRuntimeException(ins.line, "Execution stopped: exceeded $maxInstructions bytecode steps (possible infinite loop)")
            }
            if ((instructionCount and 4095) == 0 && (System.nanoTime() - startNs) > 3_000_000_000L) {
                throw VmRuntimeException(ins.line, "Execution timed out after 3000 ms")
            }

            when (ins.op) {
                FsOpCode.PUSH_CONST -> push(frame.chunk.constants[ins.operand])
                FsOpCode.PUSH_NULL -> push(null)
                FsOpCode.POP -> if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
                FsOpCode.DUP -> push(stack.last())
                FsOpCode.DEFINE_VAR -> {
                    val name = frame.chunk.constants[ins.operand] as String
                    val value = pop()
                    if (frame.isGlobalFrame) globals[name] = value else frame.locals[name] = value
                }
                FsOpCode.LOAD_VAR -> {
                    val name = frame.chunk.constants[ins.operand] as String
                    val value = when {
                        frame.locals.containsKey(name) -> frame.locals[name]
                        globals.containsKey(name) -> globals[name]
                        else -> throw VmRuntimeException(ins.line, "Undefined variable '$name'")
                    }
                    push(value)
                }
                FsOpCode.STORE_VAR -> {
                    val name = frame.chunk.constants[ins.operand] as String
                    val value = stack.last()
                    when {
                        frame.locals.containsKey(name) -> frame.locals[name] = value
                        globals.containsKey(name) -> globals[name] = value
                        else -> if (frame.isGlobalFrame) globals[name] = value else frame.locals[name] = value
                    }
                }
                FsOpCode.ADD -> {
                    val b = pop()
                    val a = pop()
                    if (a is String || b is String) {
                        push(stringify(a) + stringify(b))
                    } else {
                        push(asNumber(a, ins.line) + asNumber(b, ins.line))
                    }
                }
                FsOpCode.SUB -> {
                    val b = asNumber(pop(), ins.line)
                    val a = asNumber(pop(), ins.line)
                    push(a - b)
                }
                FsOpCode.MUL -> {
                    val b = asNumber(pop(), ins.line)
                    val a = asNumber(pop(), ins.line)
                    push(a * b)
                }
                FsOpCode.DIV -> {
                    val b = asNumber(pop(), ins.line)
                    val a = asNumber(pop(), ins.line)
                    if (b == 0.0) throw VmRuntimeException(ins.line, "Division by zero")
                    push(a / b)
                }
                FsOpCode.MOD -> {
                    val b = asNumber(pop(), ins.line)
                    val a = asNumber(pop(), ins.line)
                    if (b == 0.0) throw VmRuntimeException(ins.line, "Modulo by zero")
                    push(a % b)
                }
                FsOpCode.NEG -> push(-asNumber(pop(), ins.line))
                FsOpCode.NOT -> push(!isTruthy(pop()))
                FsOpCode.EQ -> {
                    val b = pop()
                    val a = pop()
                    push(a == b)
                }
                FsOpCode.NEQ -> {
                    val b = pop()
                    val a = pop()
                    push(a != b)
                }
                FsOpCode.LT -> {
                    val b = asNumber(pop(), ins.line)
                    val a = asNumber(pop(), ins.line)
                    push(a < b)
                }
                FsOpCode.LTE -> {
                    val b = asNumber(pop(), ins.line)
                    val a = asNumber(pop(), ins.line)
                    push(a <= b)
                }
                FsOpCode.GT -> {
                    val b = asNumber(pop(), ins.line)
                    val a = asNumber(pop(), ins.line)
                    push(a > b)
                }
                FsOpCode.GTE -> {
                    val b = asNumber(pop(), ins.line)
                    val a = asNumber(pop(), ins.line)
                    push(a >= b)
                }
                FsOpCode.JUMP -> frame.ip = ins.operand
                FsOpCode.JUMP_IF_FALSE -> {
                    val cond = pop()
                    if (!isTruthy(cond)) frame.ip = ins.operand
                }
                FsOpCode.JUMP_IF_TRUE -> {
                    val cond = pop()
                    if (isTruthy(cond)) frame.ip = ins.operand
                }
                FsOpCode.MAKE_ARRAY -> {
                    val items = MutableList<Any?>(ins.operand) { null }
                    for (i in ins.operand - 1 downTo 0) items[i] = pop()
                    push(items)
                }
                FsOpCode.MAKE_MAP -> {
                    val map = linkedMapOf<String, Any?>()
                    val pairs = MutableList<Pair<String, Any?>>(ins.operand) { "" to null }
                    for (i in ins.operand - 1 downTo 0) {
                        val v = pop()
                        val k = stringify(pop())
                        pairs[i] = k to v
                    }
                    pairs.forEach { (k, v) -> map[k] = v }
                    push(map)
                }
                FsOpCode.GET_INDEX -> {
                    val idx = pop()
                    val target = pop()
                    when (target) {
                        is MutableList<*> -> {
                            val i = asNumber(idx, ins.line).toInt()
                            val actual = if (i < 0) target.size + i else i
                            if (actual !in target.indices) throw VmRuntimeException(ins.line, "Index $i out of bounds for size ${target.size}")
                            push(target[actual])
                        }
                        is String -> {
                            val i = asNumber(idx, ins.line).toInt()
                            val actual = if (i < 0) target.length + i else i
                            if (actual !in target.indices) throw VmRuntimeException(ins.line, "String index $i out of bounds")
                            push(target[actual].toString())
                        }
                        is MutableMap<*, *> -> push(target[stringify(idx)])
                        else -> throw VmRuntimeException(ins.line, "Cannot index into ${typeName(target)}")
                    }
                }
                FsOpCode.SET_INDEX -> {
                    val value = pop()
                    val idx = pop()
                    val target = pop()
                    when (target) {
                        is MutableList<*> -> {
                            @Suppress("UNCHECKED_CAST")
                            val list = target as MutableList<Any?>
                            val i = asNumber(idx, ins.line).toInt()
                            val actual = if (i < 0) list.size + i else i
                            if (actual !in list.indices) throw VmRuntimeException(ins.line, "Index $i out of bounds for size ${list.size}")
                            list[actual] = value
                            push(value)
                        }
                        is MutableMap<*, *> -> {
                            @Suppress("UNCHECKED_CAST")
                            val map = target as MutableMap<String, Any?>
                            map[stringify(idx)] = value
                            push(value)
                        }
                        else -> throw VmRuntimeException(ins.line, "Cannot set index on ${typeName(target)}")
                    }
                }
                FsOpCode.GET_PROP -> {
                    val prop = frame.chunk.constants[ins.operand] as String
                    val target = pop()
                    when {
                        target is MutableList<*> && prop == "length" -> push(target.size.toDouble())
                        target is String && prop == "length" -> push(target.length.toDouble())
                        target is MutableMap<*, *> -> push(target[prop])
                        else -> throw VmRuntimeException(ins.line, "Property '$prop' not found on ${typeName(target)}")
                    }
                }
                FsOpCode.SET_PROP -> {
                    val prop = frame.chunk.constants[ins.operand] as String
                    val value = pop()
                    val target = pop()
                    if (target is MutableMap<*, *>) {
                        @Suppress("UNCHECKED_CAST")
                        (target as MutableMap<String, Any?>)[prop] = value
                        push(value)
                    } else {
                        throw VmRuntimeException(ins.line, "Cannot set property '$prop' on ${typeName(target)}")
                    }
                }
                FsOpCode.CALL -> {
                    val fnName = frame.chunk.constants[ins.operand] as String
                    val args = MutableList<Any?>(ins.extra) { null }
                    for (i in ins.extra - 1 downTo 0) args[i] = pop()

                    val userFn = compiled.functions[fnName]
                    if (userFn != null) {
                        if (frames.size >= maxCallDepth) {
                            throw VmRuntimeException(ins.line, "Stack overflow: max recursion depth ($maxCallDepth) exceeded")
                        }
                        val locals = linkedMapOf<String, Any?>()
                        userFn.params.forEachIndexed { idx, p ->
                            locals[p] = args.getOrNull(idx)
                        }
                        frames.addLast(CallFrame(userFn, 0, locals))
                    } else {
                        push(invokeBuiltin(fnName, args, ins.line))
                    }
                }
                FsOpCode.CALL_METHOD -> {
                    val method = frame.chunk.constants[ins.operand] as String
                    val args = MutableList<Any?>(ins.extra) { null }
                    for (i in ins.extra - 1 downTo 0) args[i] = pop()
                    val receiver = pop()
                    push(invokeMethod(receiver, method, args, ins.line))
                }
                FsOpCode.RETURN -> {
                    val retVal = pop()
                    frames.removeLast()
                    if (frames.isNotEmpty()) {
                        push(retVal)
                    } else {
                        return VmRunStats(output.toString(), retVal?.let(::stringify), instructionCount, peakStackDepth)
                    }
                }
                FsOpCode.HALT -> break
            }
        }

        val lastVal = if (stack.isNotEmpty()) stringify(stack.last()) else null
        return VmRunStats(output.toString(), lastVal, instructionCount, peakStackDepth)
    }

    private fun push(value: Any?) {
        stack += value
        if (stack.size > peakStackDepth) peakStackDepth = stack.size
    }

    private fun pop(): Any? = if (stack.isEmpty()) null else stack.removeAt(stack.lastIndex)

    private fun invokeBuiltin(name: String, args: List<Any?>, line: Int): Any? {
        return when (name) {
            "print" -> {
                output.append(args.joinToString(" ") { stringify(it) })
                null
            }
            "println" -> {
                output.appendLine(args.joinToString(" ") { stringify(it) })
                null
            }
            "len" -> when (val x = args.firstOrNull()) {
                is String -> x.length.toDouble()
                is List<*> -> x.size.toDouble()
                is Map<*, *> -> x.size.toDouble()
                else -> throw VmRuntimeException(line, "len() does not support ${typeName(x)}")
            }
            "abs" -> abs(asNumber(args.firstOrNull(), line))
            "sqrt" -> sqrt(asNumber(args.firstOrNull(), line))
            "pow" -> asNumber(args.getOrNull(0), line).pow(asNumber(args.getOrNull(1), line))
            "floor" -> floor(asNumber(args.firstOrNull(), line))
            "ceil" -> ceil(asNumber(args.firstOrNull(), line))
            "round" -> round(asNumber(args.firstOrNull(), line))
            "sin" -> sin(asNumber(args.firstOrNull(), line))
            "cos" -> cos(asNumber(args.firstOrNull(), line))
            "min" -> min(asNumber(args.getOrNull(0), line), asNumber(args.getOrNull(1), line))
            "max" -> max(asNumber(args.getOrNull(0), line), asNumber(args.getOrNull(1), line))
            "random" -> Random.nextDouble()
            "str" -> stringify(args.firstOrNull())
            "num" -> {
                val raw = args.firstOrNull()
                when (raw) {
                    is Double -> raw
                    is String -> raw.trim().toDoubleOrNull()
                        ?: throw VmRuntimeException(line, "Cannot convert '$raw' to number")
                    is Boolean -> if (raw) 1.0 else 0.0
                    else -> throw VmRuntimeException(line, "Cannot convert ${typeName(raw)} to number")
                }
            }
            "int" -> asNumber(args.firstOrNull(), line).toLong().toDouble()
            "typeof" -> typeName(args.firstOrNull())
            "range" -> {
                val start = if (args.size >= 2) asNumber(args[0], line).toInt() else 0
                val end = if (args.size >= 2) asNumber(args[1], line).toInt() else asNumber(args.getOrNull(0), line).toInt()
                val step = if (args.size >= 3) asNumber(args[2], line).toInt() else 1
                if (step == 0) throw VmRuntimeException(line, "range() step cannot be 0")
                val res = mutableListOf<Any?>()
                var cur = start
                while ((step > 0 && cur < end) || (step < 0 && cur > end)) {
                    res += cur.toDouble()
                    cur += step
                    if (res.size > 100_000) throw VmRuntimeException(line, "range() exceeded 100,000 items")
                }
                res
            }
            "readLine" -> stdinLines.removeFirstOrNull() ?: ""
            "clock" -> System.currentTimeMillis().toDouble()
            else -> throw VmRuntimeException(line, "Unknown function '$name'")
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun invokeMethod(receiver: Any?, method: String, args: List<Any?>, line: Int): Any? {
        return when (receiver) {
            is MutableList<*> -> {
                val list = receiver as MutableList<Any?>
                when (method) {
                    "push" -> {
                        list += args.firstOrNull()
                        list.size.toDouble()
                    }
                    "pop" -> if (list.isEmpty()) null else list.removeAt(list.lastIndex)
                    "join" -> {
                        val sep = args.firstOrNull()?.let(::stringify) ?: ","
                        list.joinToString(sep) { stringify(it) }
                    }
                    "contains" -> list.contains(args.firstOrNull())
                    "reverse" -> {
                        list.reverse()
                        list
                    }
                    "slice" -> {
                        val start = asNumber(args.getOrNull(0) ?: 0.0, line).toInt().coerceIn(0, list.size)
                        val end = asNumber(args.getOrNull(1) ?: list.size.toDouble(), line).toInt().coerceIn(start, list.size)
                        list.subList(start, end).toMutableList()
                    }
                    else -> throw VmRuntimeException(line, "Unknown array method '.$method()'")
                }
            }
            is String -> when (method) {
                "upper" -> receiver.uppercase()
                "lower" -> receiver.lowercase()
                "trim" -> receiver.trim()
                "split" -> {
                    val sep = args.firstOrNull()?.let(::stringify) ?: " "
                    receiver.split(sep).toMutableList<Any?>()
                }
                "contains" -> receiver.contains(stringify(args.firstOrNull()))
                "replace" -> receiver.replace(stringify(args.getOrNull(0)), stringify(args.getOrNull(1)))
                else -> throw VmRuntimeException(line, "Unknown string method '.$method()'")
            }
            is MutableMap<*, *> -> {
                val map = receiver as MutableMap<String, Any?>
                when (method) {
                    "keys" -> map.keys.toMutableList<Any?>()
                    "values" -> map.values.toMutableList()
                    "has" -> map.containsKey(stringify(args.firstOrNull()))
                    "remove" -> map.remove(stringify(args.firstOrNull()))
                    else -> throw VmRuntimeException(line, "Unknown map method '.$method()'")
                }
            }
            else -> throw VmRuntimeException(line, "Cannot call method '.$method()' on ${typeName(receiver)}")
        }
    }

    private fun asNumber(value: Any?, line: Int): Double = when (value) {
        is Double -> value
        is Int -> value.toDouble()
        is Long -> value.toDouble()
        else -> throw VmRuntimeException(line, "Expected number, got ${typeName(value)}")
    }

    private fun isTruthy(value: Any?): Boolean = when (value) {
        null -> false
        is Boolean -> value
        is Double -> value != 0.0
        is String -> value.isNotEmpty()
        is List<*> -> value.isNotEmpty()
        is Map<*, *> -> value.isNotEmpty()
        else -> true
    }

    private fun typeName(value: Any?): String = when (value) {
        null -> "null"
        is Double -> "number"
        is Boolean -> "boolean"
        is String -> "string"
        is List<*> -> "array"
        is Map<*, *> -> "map"
        else -> "object"
    }

    private fun stringify(value: Any?): String = when (value) {
        null -> "null"
        is Double -> if (value % 1.0 == 0.0 && abs(value) < 1e15) value.toLong().toString() else value.toString()
        is List<*> -> "[${value.joinToString(", ") { stringify(it) }}]"
        is Map<*, *> -> "{${value.entries.joinToString(", ") { "${it.key}: ${stringify(it.value)}" }}}"
        else -> value.toString()
    }
}

object ForgeScriptEngine {
    fun execute(source: String, stdin: String): ExecutionResult {
        val compileStart = System.nanoTime()
        return try {
            val tokens = ForgeScriptLexer(source).tokenize()
            val ast = ForgeScriptParser(tokens).parse()
            val compiled = ForgeScriptBytecodeCompiler().compile(ast)
            val disassembly = ForgeScriptDisassembler.disassemble(compiled)
            val astSummary = ForgeScriptAstFormatter.summarize(ast)
            val compileMs = ((System.nanoTime() - compileStart) / 1_000_000L).coerceAtLeast(1L)

            val runStart = System.nanoTime()
            val vm = ForgeScriptVm(compiled, stdin)
            val stats = vm.run()
            val runMs = ((System.nanoTime() - runStart) / 1_000_000L).coerceAtLeast(1L)

            ExecutionResult(
                success = true,
                stdout = stats.stdout,
                stderr = "",
                returnValue = stats.returnValue,
                durationMs = runMs,
                compileDurationMs = compileMs,
                inspection = CompilerInspection(
                    tokenCount = tokens.size - 1,
                    tokensPreview = tokens.take(80).map { "${it.type}(${it.lexeme})" },
                    astSummary = astSummary,
                    bytecodeDisassembly = disassembly,
                    instructionCount = stats.instructionCount,
                    peakStackDepth = stats.peakStackDepth,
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
                    CompilerDiagnostic(
                        line = e.line,
                        column = e.column,
                        message = e.message,
                        severity = DiagnosticSeverity.ERROR,
                        stage = e.stage,
                    )
                ),
            )
        } catch (e: VmRuntimeException) {
            ExecutionResult(
                success = false,
                stdout = "",
                stderr = "RuntimeError (Line ${e.line}): ${e.message}",
                diagnostics = listOf(
                    CompilerDiagnostic(
                        line = e.line,
                        column = 1,
                        message = e.message,
                        severity = DiagnosticSeverity.ERROR,
                        stage = "VM Runtime",
                    )
                ),
            )
        }
    }
}
