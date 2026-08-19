package quill

/**
 * Transpiles a Quill program to Excel Name Manager LAMBDA definitions.
 * Rationals are HSTACK(numerator, denominator) pairs; each `fun`/`let` becomes a
 * defined name; each `print` becomes a worksheet formula.
 */
object XlGen {

    private val RUNTIME = linkedMapOf(
        "Q.NORM" to "=LAMBDA(n,d, LET(g,GCD(ABS(n),ABS(d)), s,SIGN(d), HSTACK(s*n/g, s*d/g)))",
        "Q.ADD" to "=LAMBDA(a,b, Q.NORM(INDEX(a,1)*INDEX(b,2)+INDEX(b,1)*INDEX(a,2), INDEX(a,2)*INDEX(b,2)))",
        "Q.SUB" to "=LAMBDA(a,b, Q.NORM(INDEX(a,1)*INDEX(b,2)-INDEX(b,1)*INDEX(a,2), INDEX(a,2)*INDEX(b,2)))",
        "Q.MUL" to "=LAMBDA(a,b, Q.NORM(INDEX(a,1)*INDEX(b,1), INDEX(a,2)*INDEX(b,2)))",
        "Q.DIVQ" to "=LAMBDA(a,b, Q.NORM(INDEX(a,1)*INDEX(b,2), INDEX(a,2)*INDEX(b,1)))",
        "Q.NEG" to "=LAMBDA(a, HSTACK(-INDEX(a,1), INDEX(a,2)))",
        "Q.POW" to "=LAMBDA(a,b, LET(k,INDEX(b,1), IF(k>=0, Q.NORM(INDEX(a,1)^k, INDEX(a,2)^k), Q.NORM(INDEX(a,2)^(-k), INDEX(a,1)^(-k)))))",
        "Q.INT" to "=LAMBDA(n, HSTACK(n,1))",
        "Q.VAL" to "=LAMBDA(a, INDEX(a,1)/INDEX(a,2))",
        "Q.BOOL" to "=LAMBDA(b, IF(b, HSTACK(1,1), HSTACK(0,1)))",
        "Q.TRUTHY" to "=LAMBDA(a, INDEX(a,1)<>0)",
        "Q.CMPLT" to "=LAMBDA(a,b, Q.BOOL(INDEX(a,1)*INDEX(b,2) < INDEX(b,1)*INDEX(a,2)))",
        "Q.CMPLE" to "=LAMBDA(a,b, Q.BOOL(INDEX(a,1)*INDEX(b,2) <= INDEX(b,1)*INDEX(a,2)))",
        "Q.CMPGT" to "=LAMBDA(a,b, Q.BOOL(INDEX(a,1)*INDEX(b,2) > INDEX(b,1)*INDEX(a,2)))",
        "Q.CMPGE" to "=LAMBDA(a,b, Q.BOOL(INDEX(a,1)*INDEX(b,2) >= INDEX(b,1)*INDEX(a,2)))",
        "Q.CMPEQ" to "=LAMBDA(a,b, Q.BOOL(AND(INDEX(a,1)=INDEX(b,1), INDEX(a,2)=INDEX(b,2))))",
        "Q.CMPNE" to "=LAMBDA(a,b, Q.BOOL(OR(INDEX(a,1)<>INDEX(b,1), INDEX(a,2)<>INDEX(b,2))))",
        "Q.FLOORQ" to "=LAMBDA(a, HSTACK(FLOOR.MATH(INDEX(a,1)/INDEX(a,2)), 1))",
        "Q.MODQ" to "=LAMBDA(a,b, Q.SUB(a, Q.MUL(b, Q.FLOORQ(Q.DIVQ(a,b)))))",
        "Q.DIVI" to "=LAMBDA(a,b, Q.FLOORQ(Q.DIVQ(a,b)))",
        "Q.SQRTQ" to "=LAMBDA(a, HSTACK(FLOOR.MATH(SQRT(FLOOR.MATH(INDEX(a,1)/INDEX(a,2)))), 1))",
        "Q.MAXQ" to "=LAMBDA(a,b, IF(Q.TRUTHY(Q.CMPGE(a,b)), a, b))",
        "Q.SHOW" to "=LAMBDA(a, IF(INDEX(a,2)=1, TEXT(INDEX(a,1),\"0\"), TEXT(INDEX(a,1),\"0\")&\"/\"&TEXT(INDEX(a,2),\"0\")))",
    )

    private var topNames: Set<String> = emptySet()

    fun transpile(p: Program): String {
        topNames = p.stmts.mapNotNull {
            when (it) { is Stmt.Let -> it.name; is Stmt.FunDef -> it.name; else -> null }
        }.toSet()
        val sb = StringBuilder()
        sb.append("Quill -> Excel LAMBDA export\n")
        sb.append("============================\n\n")
        sb.append("Add each name below in Formulas > Name Manager (name, then \"Refers to\" formula).\n")
        sb.append("Rationals are HSTACK(numerator, denominator) pairs. Note: Excel numbers are IEEE\n")
        sb.append("doubles, so exactness holds only while numerators/denominators stay within 2^53.\n\n")
        sb.append("-- Runtime names --------------------------------------------------------------\n\n")
        for ((name, def) in RUNTIME) sb.append("$name\n    $def\n\n")
        sb.append("-- Program names --------------------------------------------------------------\n\n")
        val cells = mutableListOf<String>()
        for (st in p.stmts) {
            when (st) {
                is Stmt.Let -> sb.append("Q_${st.name.uppercase()}\n    =${gen(st.e, emptySet())}\n\n")
                is Stmt.FunDef ->
                    sb.append("Q_${st.name.uppercase()}\n    =LAMBDA(${st.params.joinToString(",") { "p_$it" }}, ${gen(st.body, st.params.toSet())})\n\n")
                is Stmt.Print -> cells.add("=Q.SHOW(${gen(st.e, emptySet())})")
            }
        }
        sb.append("-- Worksheet cells (one per print) --------------------------------------------\n\n")
        for ((i, c) in cells.withIndex()) sb.append("A${i + 1}: $c\n")
        return sb.toString()
    }

    private fun gen(e: Expr, bound: Set<String>): String = when (e) {
        is Expr.Num ->
            if (e.value.isInteger) "Q.INT(${e.value.num})" else "Q.NORM(${e.value.num}, ${e.value.den})"
        is Expr.Var -> xlName(e.name, bound)
        is Expr.Neg -> "Q.NEG(${gen(e.e, bound)})"
        is Expr.Bin -> {
            val f = when (e.op) {
                "+" -> "Q.ADD"; "-" -> "Q.SUB"; "*" -> "Q.MUL"; "/" -> "Q.DIVQ"; "^" -> "Q.POW"
                "<" -> "Q.CMPLT"; "<=" -> "Q.CMPLE"; ">" -> "Q.CMPGT"; ">=" -> "Q.CMPGE"
                "==" -> "Q.CMPEQ"; "!=" -> "Q.CMPNE"
                else -> throw QuillError("unknown operator ${e.op}")
            }
            "$f(${gen(e.l, bound)}, ${gen(e.r, bound)})"
        }
        is Expr.If -> "IF(Q.TRUTHY(${gen(e.cond, bound)}), ${gen(e.thenE, bound)}, ${gen(e.elseE, bound)})"
        is Expr.Lambda -> "LAMBDA(${e.params.joinToString(",") { "p_$it" }}, ${gen(e.body, bound + e.params)})"
        is Expr.Call -> "${gen(e.fn, bound)}(${e.args.joinToString(", ") { gen(it, bound) }})"
    }

    private fun xlName(name: String, bound: Set<String>) = when {
        name in bound -> "p_$name"
        name == "mod" -> "Q.MODQ"; name == "div" -> "Q.DIVI"; name == "floor" -> "Q.FLOORQ"
        name == "sqrt" -> "Q.SQRTQ"; name == "max" -> "Q.MAXQ"
        name in topNames -> "Q_${name.uppercase()}"
        else -> "p_$name"
    }
}
