package quill

sealed class Value {
    data class VNum(val r: Rational) : Value()
    class VFun(val name: String?, val params: List<String>, val body: Expr, val env: Env) : Value()
    class VBuiltin(val name: String, val arity: Int, val f: (List<Rational>) -> Rational) : Value()
}

class Env(private val parent: Env?) {
    private val vars = mutableMapOf<String, Value>()
    fun define(name: String, v: Value) { vars[name] = v }
    fun lookup(name: String): Value =
        vars[name] ?: parent?.lookup(name) ?: throw QuillError("undefined name: $name")
}

class Interpreter(private val out: (String) -> Unit) {
    private var depth = 0
    val globals = Env(null)

    init {
        builtin("mod", 2) { (a, b) -> Q.mod(a, b) }
        builtin("div", 2) { (a, b) -> Q.divInt(a, b) }
        builtin("floor", 1) { (a) -> Q.floor(a) }
        builtin("sqrt", 1) { (a) -> Q.sqrt(a) }
        builtin("max", 2) { (a, b) -> Q.max(a, b) }
    }

    private fun builtin(name: String, arity: Int, f: (List<Rational>) -> Rational) {
        globals.define(name, Value.VBuiltin(name, arity, f))
    }

    fun run(program: Program) {
        depth = 0
        for (st in program.stmts) exec(st, globals)
    }

    fun exec(st: Stmt, env: Env) {
        when (st) {
            is Stmt.Let -> env.define(st.name, eval(st.e, env))
            is Stmt.FunDef -> env.define(st.name, Value.VFun(st.name, st.params, st.body, env))
            is Stmt.Print -> out(show(eval(st.e, env)))
        }
    }

    fun show(v: Value): String = when (v) {
        is Value.VNum -> v.r.show()
        is Value.VFun -> "<fun ${v.name ?: "lambda"}(${v.params.joinToString(", ")})>"
        is Value.VBuiltin -> "<builtin ${v.name}>"
    }

    private fun num(v: Value, ctx: String): Rational =
        (v as? Value.VNum)?.r ?: throw QuillError("expected a number in $ctx")

    fun eval(e: Expr, env: Env): Value = when (e) {
        is Expr.Num -> Value.VNum(e.value)
        is Expr.Var -> env.lookup(e.name)
        is Expr.Neg -> Value.VNum(-num(eval(e.e, env), "negation"))
        is Expr.Bin -> {
            val a = num(eval(e.l, env), "'${e.op}'")
            val b = num(eval(e.r, env), "'${e.op}'")
            Value.VNum(
                when (e.op) {
                    "+" -> a + b; "-" -> a - b; "*" -> a * b; "/" -> a / b
                    "^" -> a.pow(b)
                    "<" -> Q.lt(a, b); "<=" -> Q.le(a, b); ">" -> Q.gt(a, b); ">=" -> Q.ge(a, b)
                    "==" -> Q.eq(a, b); "!=" -> Q.ne(a, b)
                    else -> throw QuillError("unknown operator ${e.op}")
                }
            )
        }
        is Expr.If ->
            if (Q.truthy(num(eval(e.cond, env), "if condition"))) eval(e.thenE, env) else eval(e.elseE, env)
        is Expr.Lambda -> Value.VFun(null, e.params, e.body, env)
        is Expr.Call -> apply(eval(e.fn, env), e.args.map { eval(it, env) })
    }

    fun apply(fn: Value, args: List<Value>): Value = when (fn) {
        is Value.VNum -> throw QuillError("cannot call a number")
        is Value.VBuiltin -> {
            if (args.size != fn.arity) throw QuillError("${fn.name} expects ${fn.arity} argument(s), got ${args.size}")
            Value.VNum(fn.f(args.map { num(it, fn.name) }))
        }
        is Value.VFun -> {
            if (args.size != fn.params.size)
                throw QuillError("${fn.name ?: "lambda"} expects ${fn.params.size} argument(s), got ${args.size}")
            if (++depth > Q.MAX_DEPTH) {
                depth = 0
                throw QuillError("recursion depth limit (${Q.MAX_DEPTH}) exceeded")
            }
            try {
                val local = Env(fn.env)
                for ((p, a) in fn.params.zip(args)) local.define(p, a)
                eval(fn.body, local)
            } finally {
                depth--
            }
        }
    }
}

/** Run source, returning captured output lines joined by '\n'. */
fun runToString(src: String): String {
    val sb = StringBuilder()
    val interp = Interpreter { sb.append(it).append('\n') }
    interp.run(QuillParser.parseProgram(src))
    return sb.toString().trimEnd('\n')
}
