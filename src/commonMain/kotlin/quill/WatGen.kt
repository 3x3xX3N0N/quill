package quill

/**
 * Transpiles a Quill program to WebAssembly text (.wat).
 *
 * Every value is an i32 handle into a host-side table (see runtime/quill-wasm.mjs):
 * rationals are BigInt pairs on the host; function values are host closure objects
 * carrying a funcref-table index plus captured handles. Recursion is plain wasm
 * calls with a depth-guard global; higher-order calls go through `call_indirect`
 * over the funcref table. Numeric literals are shipped in a data segment (JSON)
 * that the runtime decodes at instantiation.
 */
object WatGen {

    private class Lifted(val watName: String, val params: List<String>, val captured: List<String>, val body: Expr)

    private class Ctx {
        val consts = mutableListOf<Pair<String, String>>()
        val constIdx = mutableMapOf<String, Int>()
        val topFuns = mutableMapOf<String, Int>()
        val topLets = mutableListOf<String>()
        val table = mutableListOf<String>()
        val lifted = mutableListOf<Lifted>()
        val wrappers = mutableMapOf<String, Int>()
        val wrapperDefs = StringBuilder()
        val arities = mutableSetOf<Int>()
        var lamCount = 0

        fun constHandle(r: Rational): Int {
            val key = "${r.num}/${r.den}"
            return constIdx.getOrPut(key) { consts.add(r.num.toString() to r.den.toString()); consts.size - 1 }
        }
    }

    /** Per-wasm-function state: scratch local allocation. */
    private class FnCtx {
        val extraLocals = mutableListOf<String>()
        fun fresh(): String {
            val n = "\$t${extraLocals.size}"
            extraLocals.add(n)
            return n
        }
    }

    private sealed class Binding {
        data class Local(val watName: String) : Binding()
        data class Captured(val index: Int) : Binding()
    }

    fun transpile(p: Program): String {
        val ctx = Ctx()
        for (st in p.stmts) {
            if (st is Stmt.FunDef) ctx.topFuns[st.name] = st.params.size
            if (st is Stmt.Let) ctx.topLets.add(st.name)
        }

        val funBodies = StringBuilder()
        for (st in p.stmts.filterIsInstance<Stmt.FunDef>()) {
            val fnc = FnCtx()
            val scope = st.params.associateWith { Binding.Local("\$p_$it") as Binding }
            val body = genExpr(ctx, fnc, st.body, scope, null)
            funBodies.append(emitFunc(ctx, "\$f_${st.name}", null, st.params, fnc, body, guarded = true))
        }

        val mainFnc = FnCtx()
        val mainBody = StringBuilder()
        for (st in p.stmts) {
            when (st) {
                is Stmt.Let -> {
                    mainBody.append(genExpr(ctx, mainFnc, st.e, emptyMap(), null))
                    mainBody.append("    global.set \$g_${st.name}\n")
                }
                is Stmt.FunDef -> {}
                is Stmt.Print -> {
                    mainBody.append(genExpr(ctx, mainFnc, st.e, emptyMap(), null))
                    mainBody.append("    call \$print\n")
                }
            }
        }

        val liftedBodies = StringBuilder()
        var i = 0
        while (i < ctx.lifted.size) {
            val l = ctx.lifted[i]
            val fnc = FnCtx()
            val scope = mutableMapOf<String, Binding>()
            l.captured.forEachIndexed { k, name -> scope[name] = Binding.Captured(k) }
            for (prm in l.params) scope[prm] = Binding.Local("\$p_$prm")
            val body = genExpr(ctx, fnc, l.body, scope, "\$clo")
            liftedBodies.append(emitFunc(ctx, "\$${l.watName}", "\$clo", l.params, fnc, body, guarded = true))
            i++
        }

        val sb = StringBuilder()
        sb.append("(module\n")
        for (imp in listOf(
            "lit (param i32) (result i32)", "add (param i32 i32) (result i32)", "sub (param i32 i32) (result i32)",
            "mul (param i32 i32) (result i32)", "div (param i32 i32) (result i32)", "pow (param i32 i32) (result i32)",
            "neg (param i32) (result i32)",
            "lt (param i32 i32) (result i32)", "le (param i32 i32) (result i32)", "gt (param i32 i32) (result i32)",
            "ge (param i32 i32) (result i32)", "eq (param i32 i32) (result i32)", "ne (param i32 i32) (result i32)",
            "truthy (param i32) (result i32)",
            "b_mod (param i32 i32) (result i32)", "b_div (param i32 i32) (result i32)", "b_floor (param i32) (result i32)",
            "b_sqrt (param i32) (result i32)", "b_max (param i32 i32) (result i32)",
            "print (param i32)", "depth_trap",
            "clo_new (param i32 i32) (result i32)", "clo_set (param i32 i32 i32)",
            "clo_get (param i32 i32) (result i32)", "clo_idx (param i32) (result i32)",
        )) {
            val name = imp.substringBefore(' ')
            val rest = if (' ' in imp) " " + imp.substringAfter(' ') else ""
            sb.append("  (import \"env\" \"$name\" (func \$$name$rest))\n")
        }
        val constsJson = ctx.consts.joinToString(",", "[", "]") { (n, d) -> "[\"$n\",\"$d\"]" }
        sb.append("  (memory (export \"memory\") 1)\n")
        sb.append("  (data (i32.const 0) \"${escapeWat(constsJson)}\")\n")
        sb.append("  (global (export \"const_len\") i32 (i32.const ${constsJson.encodeToByteArray().size}))\n")
        sb.append("  (global \$depth (mut i32) (i32.const 0))\n")
        for (name in ctx.topLets) sb.append("  (global \$g_$name (mut i32) (i32.const 0))\n")
        for (a in ctx.arities.sorted()) {
            sb.append("  (type \$fn$a (func (param i32${" i32".repeat(a)}) (result i32)))\n")
        }
        if (ctx.table.isNotEmpty()) {
            sb.append("  (table ${ctx.table.size} funcref)\n")
            sb.append("  (elem (i32.const 0) ${ctx.table.joinToString(" ") { "\$$it" }})\n")
        }
        sb.append(funBodies)
        sb.append(liftedBodies)
        sb.append(ctx.wrapperDefs)
        sb.append("  (func \$main (export \"main\")")
        if (mainFnc.extraLocals.isNotEmpty()) {
            sb.append("\n    ${mainFnc.extraLocals.joinToString(" ") { "(local $it i32)" }}")
        }
        sb.append("\n")
        sb.append(mainBody)
        sb.append("  )\n)\n")
        return sb.toString()
    }

    private fun emitFunc(
        ctx: Ctx, watName: String, cloParam: String?, params: List<String>,
        fnc: FnCtx, body: String, guarded: Boolean,
    ): String {
        val sb = StringBuilder()
        sb.append("  (func $watName")
        if (cloParam != null) sb.append(" (param $cloParam i32)")
        for (prm in params) sb.append(" (param \$p_$prm i32)")
        sb.append(" (result i32)\n")
        val locals = listOf("\$ret") + fnc.extraLocals
        sb.append("    ${locals.joinToString(" ") { "(local $it i32)" }}\n")
        if (guarded) {
            sb.append("    global.get \$depth\n    i32.const ${Q.MAX_DEPTH}\n    i32.ge_s\n")
            sb.append("    if\n      call \$depth_trap\n    end\n")
            sb.append("    global.get \$depth\n    i32.const 1\n    i32.add\n    global.set \$depth\n")
        }
        sb.append(body)
        if (guarded) {
            sb.append("    local.set \$ret\n")
            sb.append("    global.get \$depth\n    i32.const 1\n    i32.sub\n    global.set \$depth\n")
            sb.append("    local.get \$ret\n")
        }
        sb.append("  )\n")
        return sb.toString()
    }

    private fun builtinImport(name: String) = when (name) {
        "mod" -> "b_mod"; "div" -> "b_div"; "floor" -> "b_floor"; "sqrt" -> "b_sqrt"; "max" -> "b_max"
        else -> throw QuillError("unknown builtin $name")
    }

    private fun wrapperFor(ctx: Ctx, name: String): Int = ctx.wrappers.getOrPut(name) {
        val arity = ctx.topFuns[name] ?: if (name in setOf("sqrt", "floor")) 1 else 2
        ctx.arities.add(arity)
        val watName = "w_$name"
        ctx.table.add(watName)
        val idx = ctx.table.size - 1
        val params = (0 until arity).joinToString(" ") { "(param \$a$it i32)" }
        val loads = (0 until arity).joinToString("") { "    local.get \$a$it\n" }
        val target = if (name in ctx.topFuns) "\$f_$name" else "\$${builtinImport(name)}"
        ctx.wrapperDefs.append("  (func \$$watName (param \$clo i32) $params (result i32)\n$loads    call $target\n  )\n")
        idx
    }

    private fun genExpr(ctx: Ctx, fnc: FnCtx, e: Expr, scope: Map<String, Binding>, cloParam: String?): String = when (e) {
        is Expr.Num -> "    i32.const ${ctx.constHandle(e.value)}\n    call \$lit\n"
        is Expr.Var -> genVarLoad(ctx, e.name, scope, cloParam)
        is Expr.Neg -> genExpr(ctx, fnc, e.e, scope, cloParam) + "    call \$neg\n"
        is Expr.Bin -> {
            val op = when (e.op) {
                "+" -> "add"; "-" -> "sub"; "*" -> "mul"; "/" -> "div"; "^" -> "pow"
                "<" -> "lt"; "<=" -> "le"; ">" -> "gt"; ">=" -> "ge"; "==" -> "eq"; "!=" -> "ne"
                else -> throw QuillError("unknown operator ${e.op}")
            }
            genExpr(ctx, fnc, e.l, scope, cloParam) + genExpr(ctx, fnc, e.r, scope, cloParam) + "    call \$$op\n"
        }
        is Expr.If ->
            genExpr(ctx, fnc, e.cond, scope, cloParam) + "    call \$truthy\n    if (result i32)\n" +
                genExpr(ctx, fnc, e.thenE, scope, cloParam) + "    else\n" +
                genExpr(ctx, fnc, e.elseE, scope, cloParam) + "    end\n"
        is Expr.Lambda -> genLambdaValue(ctx, fnc, e, scope, cloParam)
        is Expr.Call -> genCall(ctx, fnc, e, scope, cloParam)
    }

    private fun genVarLoad(ctx: Ctx, name: String, scope: Map<String, Binding>, cloParam: String?): String {
        val b = scope[name]
        return when {
            b is Binding.Local -> "    local.get ${b.watName}\n"
            b is Binding.Captured -> "    local.get $cloParam\n    i32.const ${b.index}\n    call \$clo_get\n"
            name in ctx.topLets -> "    global.get \$g_$name\n"
            name in ctx.topFuns || name in BUILTINS -> {
                val idx = wrapperFor(ctx, name)
                "    i32.const $idx\n    i32.const 0\n    call \$clo_new\n"
            }
            else -> throw QuillError("undefined name: $name")
        }
    }

    private fun genLambdaValue(ctx: Ctx, fnc: FnCtx, lam: Expr.Lambda, scope: Map<String, Binding>, cloParam: String?): String {
        val captured = freeVars(lam).filter { it in scope }.sorted()
        val watName = "lam${ctx.lamCount++}"
        ctx.table.add(watName)
        val idx = ctx.table.size - 1
        ctx.arities.add(lam.params.size)
        ctx.lifted.add(Lifted(watName, lam.params, captured, lam.body))
        val tmp = fnc.fresh()
        val sb = StringBuilder()
        sb.append("    i32.const $idx\n    i32.const ${captured.size}\n    call \$clo_new\n")
        sb.append("    local.set $tmp\n")
        captured.forEachIndexed { i, name ->
            sb.append("    local.get $tmp\n    i32.const $i\n")
            sb.append(genVarLoad(ctx, name, scope, cloParam))
            sb.append("    call \$clo_set\n")
        }
        sb.append("    local.get $tmp\n")
        return sb.toString()
    }

    private fun genCall(ctx: Ctx, fnc: FnCtx, e: Expr.Call, scope: Map<String, Binding>, cloParam: String?): String {
        val fn = e.fn
        val args = e.args.joinToString("") { genExpr(ctx, fnc, it, scope, cloParam) }
        if (fn is Expr.Var && fn.name !in scope) {
            val topArity = ctx.topFuns[fn.name]
            if (topArity != null && topArity == e.args.size) return args + "    call \$f_${fn.name}\n"
            if (topArity == null && fn.name in BUILTINS) return args + "    call \$${builtinImport(fn.name)}\n"
        }
        ctx.arities.add(e.args.size)
        val tmp = fnc.fresh()
        val sb = StringBuilder()
        sb.append(genExpr(ctx, fnc, fn, scope, cloParam))
        sb.append("    local.set $tmp\n")
        sb.append("    local.get $tmp\n")
        sb.append(args)
        sb.append("    local.get $tmp\n    call \$clo_idx\n")
        sb.append("    call_indirect (type \$fn${e.args.size})\n")
        return sb.toString()
    }

    private fun escapeWat(s: String): String {
        val sb = StringBuilder()
        for (b in s.encodeToByteArray()) {
            val c = b.toInt() and 0xff
            when {
                c == '"'.code || c == '\\'.code -> sb.append('\\').append(c.toChar())
                c in 32..126 -> sb.append(c.toChar())
                else -> sb.append('\\').append((c shr 4).toString(16)).append((c and 15).toString(16))
            }
        }
        return sb.toString()
    }
}
