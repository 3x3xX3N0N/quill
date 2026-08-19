package quill

sealed class Expr {
    data class Num(val value: Rational) : Expr()
    data class Var(val name: String) : Expr()
    data class Neg(val e: Expr) : Expr()
    /** op is one of + - * / ^ < <= > >= == != */
    data class Bin(val op: String, val l: Expr, val r: Expr) : Expr()
    data class If(val cond: Expr, val thenE: Expr, val elseE: Expr) : Expr()
    data class Lambda(val params: List<String>, val body: Expr) : Expr()
    data class Call(val fn: Expr, val args: List<Expr>) : Expr()
}

sealed class Stmt {
    data class Let(val name: String, val e: Expr) : Stmt()
    data class FunDef(val name: String, val params: List<String>, val body: Expr) : Stmt()
    data class Print(val e: Expr) : Stmt()
}

data class Program(val stmts: List<Stmt>)

val BUILTINS = setOf("mod", "div", "floor", "sqrt", "max")

/** Map of param name -> call arity, for params used in call position in `e` (typed-backend inference). */
fun inferCallArities(e: Expr, params: Set<String>, acc: MutableMap<String, Int> = mutableMapOf()): Map<String, Int> {
    when (e) {
        is Expr.Call -> {
            val fn = e.fn
            if (fn is Expr.Var && fn.name in params) acc[fn.name] = e.args.size
            inferCallArities(fn, params, acc)
            e.args.forEach { inferCallArities(it, params, acc) }
        }
        is Expr.Neg -> inferCallArities(e.e, params, acc)
        is Expr.Bin -> { inferCallArities(e.l, params, acc); inferCallArities(e.r, params, acc) }
        is Expr.If -> { inferCallArities(e.cond, params, acc); inferCallArities(e.thenE, params, acc); inferCallArities(e.elseE, params, acc) }
        is Expr.Lambda -> inferCallArities(e.body, params - e.params.toSet(), acc)
        is Expr.Num, is Expr.Var -> {}
    }
    return acc
}

/** Free variables of an expression (used by the wasm backend for lambda lifting). */
fun freeVars(e: Expr, bound: Set<String> = emptySet()): Set<String> = when (e) {
    is Expr.Num -> emptySet()
    is Expr.Var -> if (e.name in bound) emptySet() else setOf(e.name)
    is Expr.Neg -> freeVars(e.e, bound)
    is Expr.Bin -> freeVars(e.l, bound) + freeVars(e.r, bound)
    is Expr.If -> freeVars(e.cond, bound) + freeVars(e.thenE, bound) + freeVars(e.elseE, bound)
    is Expr.Lambda -> freeVars(e.body, bound + e.params)
    is Expr.Call -> freeVars(e.fn, bound) + e.args.flatMap { freeVars(it, bound) }
}
