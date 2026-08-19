package quill

/** Tiny parser-combinator library over a String input. */
sealed class PRes<out T> {
    data class Ok<T>(val value: T, val pos: Int) : PRes<T>()
    data class Err(val pos: Int, val expected: String) : PRes<Nothing>()
}

class P<out T>(val run: (String, Int) -> PRes<T>)

fun <T, R> P<T>.map(f: (T) -> R): P<R> = P { s, i ->
    when (val r = run(s, i)) {
        is PRes.Ok -> PRes.Ok(f(r.value), r.pos)
        is PRes.Err -> r
    }
}

fun <T, R> P<T>.then(f: (T) -> P<R>): P<R> = P { s, i ->
    when (val r = run(s, i)) {
        is PRes.Ok -> f(r.value).run(s, r.pos)
        is PRes.Err -> r
    }
}

fun <T> P<T>.or(other: P<T>): P<T> = P { s, i ->
    when (val r = run(s, i)) {
        is PRes.Ok -> r
        is PRes.Err -> when (val r2 = other.run(s, i)) {
            is PRes.Ok -> r2
            is PRes.Err -> if (r.pos >= r2.pos) r else r2
        }
    }
}

fun <T> P<T>.many(): P<List<T>> = P { s, i ->
    val acc = mutableListOf<T>()
    var pos = i
    var done = false
    while (!done) {
        when (val r = run(s, pos)) {
            is PRes.Ok -> { acc.add(r.value); pos = r.pos }
            is PRes.Err -> done = true
        }
    }
    PRes.Ok(acc, pos)
}

fun <T> P<T>.many1(): P<List<T>> = then { first -> many().map { listOf(first) + it } }

fun <T> lazyP(f: () -> P<T>): P<T> = P { s, i -> f().run(s, i) }

object QuillParser {
    private val KEYWORDS = setOf("let", "fun", "print", "if", "then", "else")

    private fun skipWs(s: String, start: Int): Int {
        var i = start
        while (i < s.length) {
            val c = s[i]
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') i++
            else if (c == '#') { while (i < s.length && s[i] != '\n') i++ }
            else break
        }
        return i
    }

    private fun sym(t: String): P<String> = P { s, i ->
        val p = skipWs(s, i)
        if (s.startsWith(t, p)) PRes.Ok(t, p + t.length) else PRes.Err(p, "'$t'")
    }

    /** Symbol that must not be followed by any of the given chars (e.g. "<" not "<="). */
    private fun symNot(t: String, notFollowedBy: String): P<String> = P { s, i ->
        val p = skipWs(s, i)
        if (s.startsWith(t, p) && (p + t.length >= s.length || s[p + t.length] !in notFollowedBy))
            PRes.Ok(t, p + t.length)
        else PRes.Err(p, "'$t'")
    }

    private fun keyword(k: String): P<String> = P { s, i ->
        val p = skipWs(s, i)
        val end = p + k.length
        if (s.startsWith(k, p) && (end >= s.length || !(s[end].isLetterOrDigit() || s[end] == '_')))
            PRes.Ok(k, end)
        else PRes.Err(p, "keyword '$k'")
    }

    private val ident: P<String> = P { s, i ->
        val p = skipWs(s, i)
        if (p >= s.length || !(s[p].isLetter() || s[p] == '_')) return@P PRes.Err(p, "identifier")
        var e = p + 1
        while (e < s.length && (s[e].isLetterOrDigit() || s[e] == '_')) e++
        val name = s.substring(p, e)
        if (name in KEYWORDS) PRes.Err(p, "identifier") else PRes.Ok(name, e)
    }

    private val number: P<Expr> = P { s, i ->
        val p = skipWs(s, i)
        if (p >= s.length || !s[p].isDigit()) return@P PRes.Err(p, "number")
        var e = p
        while (e < s.length && s[e].isDigit()) e++
        if (e < s.length && s[e] == '.' && e + 1 < s.length && s[e + 1].isDigit()) {
            e++
            while (e < s.length && s[e].isDigit()) e++
        }
        PRes.Ok(Expr.Num(Rational.parse(s.substring(p, e))), e)
    }

    private val expr: P<Expr> = lazyP { exprImpl }

    private val atom: P<Expr> =
        number
            .or(ident.map { Expr.Var(it) as Expr })
            .or(sym("(").then { expr }.then { e -> sym(")").map { e } })

    private val callArgs: P<List<Expr>> =
        sym("(").then {
            sym(")").map { emptyList<Expr>() }
                .or(expr.then { first ->
                    (sym(",").then { expr }).many().then { rest ->
                        sym(")").map { listOf(first) + rest }
                    }
                })
        }

    private val postfix: P<Expr> = atom.then { base ->
        callArgs.many().map { argLists -> argLists.fold(base) { f, args -> Expr.Call(f, args) } }
    }

    private val powE: P<Expr> = lazyP {
        postfix.then { base ->
            (sym("^").then { unaryE }.map { e -> Expr.Bin("^", base, e) as Expr })
                .or(P { _, i -> PRes.Ok(base, i) })
        }
    }

    private val unaryE: P<Expr> = lazyP {
        (sym("-").then { unaryE }.map { Expr.Neg(it) as Expr }).or(powE)
    }

    private fun binChain(sub: P<Expr>, ops: List<Pair<P<String>, String>>): P<Expr> =
        sub.then { first ->
            (opsAlt(ops).then { op -> sub.map { rhs -> op to rhs } }).many()
                .map { rest -> rest.fold(first) { l, (op, r) -> Expr.Bin(op, l, r) } }
        }

    private fun opsAlt(ops: List<Pair<P<String>, String>>): P<String> =
        ops.map { (p, name) -> p.map { name } }.reduce { a, b -> a.or(b) }

    private val mulE = binChain(unaryE, listOf(sym("*") to "*", symNot("/", "=") to "/"))
    private val addE = binChain(mulE, listOf(sym("+") to "+", symNot("-", ">") to "-"))
    private val cmpE = binChain(
        addE,
        listOf(
            sym("<=") to "<=", sym(">=") to ">=", sym("==") to "==", sym("!=") to "!=",
            symNot("<", "=") to "<", symNot(">", "=") to ">",
        )
    )
    private val pipeE: P<Expr> = cmpE.then { first ->
        (sym("|>").then { lazyP { lambdaE }.or(cmpE) }).many().map { fns ->
            fns.fold(first) { acc, fn -> Expr.Call(fn, listOf(acc)) }
        }
    }

    private val lambdaE: P<Expr> = sym("\\").then {
        ident.many1().then { params -> sym("->").then { expr }.map { body -> Expr.Lambda(params, body) as Expr } }
    }

    private val ifE: P<Expr> = keyword("if").then {
        expr.then { c ->
            keyword("then").then { expr }.then { t ->
                keyword("else").then { expr }.map { e -> Expr.If(c, t, e) as Expr }
            }
        }
    }

    private val exprImpl: P<Expr> = lambdaE.or(ifE).or(pipeE)

    private val paramList: P<List<String>> = sym("(").then {
        sym(")").map { emptyList<String>() }
            .or(ident.then { first ->
                (sym(",").then { ident }).many().then { rest -> sym(")").map { listOf(first) + rest } }
            })
    }

    private val stmt: P<Stmt> =
        keyword("let").then { ident }.then { name -> sym("=").then { expr }.map { Stmt.Let(name, it) as Stmt } }
            .or(keyword("fun").then { ident }.then { name ->
                paramList.then { params -> sym("=").then { expr }.map { Stmt.FunDef(name, params, it) as Stmt } }
            })
            .or(keyword("print").then { expr }.map { Stmt.Print(it) as Stmt })

    private val eof: P<Unit> = P { s, i ->
        val p = skipWs(s, i)
        if (p >= s.length) PRes.Ok(Unit, p) else PRes.Err(p, "end of input")
    }

    fun parseProgram(src: String): Program {
        val p = stmt.many().then { stmts -> eof.map { Program(stmts) } }
        return when (val r = p.run(src, 0)) {
            is PRes.Ok -> r.value
            is PRes.Err -> throw QuillError(errMsg(src, r))
        }
    }

    /** Parse a single expression (REPL). */
    fun parseExpr(src: String): Expr =
        when (val r = expr.then { e -> eof.map { e } }.run(src, 0)) {
            is PRes.Ok -> r.value
            is PRes.Err -> throw QuillError(errMsg(src, r))
        }

    /** Parse a single statement or bare expression (REPL). */
    fun parseReplLine(src: String): Any =
        when (val r = stmt.then { st -> eof.map { st as Any } }.run(src, 0)) {
            is PRes.Ok -> r.value
            is PRes.Err -> parseExpr(src)
        }

    private fun errMsg(src: String, e: PRes.Err): String {
        var line = 1
        var col = 1
        for (k in 0 until minOf(e.pos, src.length)) {
            if (src[k] == '\n') { line++; col = 1 } else col++
        }
        return "parse error at line $line, col $col: expected ${e.expected}"
    }
}
