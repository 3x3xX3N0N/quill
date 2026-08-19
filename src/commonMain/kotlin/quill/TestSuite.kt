package quill

/** Built-in self-test suite (`quill test`). */
object TestSuite {

    private data class Check(val name: String, val src: String, val expected: String)

    private val checks = listOf(
        Check("decimal-exactness", "print 0.1 + 0.2", "3/10"),
        Check("compound-interest", "print 1000 * (1 + 5/100)^3", "9261/8"),
        Check("integer-print", "print 4/2", "2"),
        Check("precedence-mul-add", "print 2 + 3 * 4", "14"),
        Check("precedence-pow", "print 2 * 3 ^ 2", "18"),
        Check("pow-right-assoc", "print 2 ^ 3 ^ 2", "512"),
        Check("unary-minus-pow", "print -2 ^ 2", "-4"),
        Check("negative-exponent", "print 2 ^ -3", "1/8"),
        Check("division-exact", "print 1 / 3 + 1 / 6", "1/2"),
        Check("comparison-true", "print 1/3 < 1/2", "1"),
        Check("comparison-false", "print 2 >= 3", "0"),
        Check("equality", "print 2/4 == 1/2", "1"),
        Check("if-else", "print if 1 < 2 then 10 else 20", "10"),
        Check("let-binding", "let x = 3/4\nprint x * 4", "3"),
        Check("fun-def", "fun sq(x) = x * x\nprint sq(7)", "49"),
        Check("recursion-fact", "fun fact(n) = if n <= 1 then 1 else n * fact(n - 1)\nprint fact(20)", "2432902008176640000"),
        Check("fibonacci", "fun fib(n) = if n < 2 then n else fib(n-1) + fib(n-2)\nprint fib(15)", "610"),
        Check("lambda", "let sq = \\x -> x * x\nprint sq(9)", "81"),
        Check("higher-order", "fun twice(f, x) = f(f(x))\nprint twice(\\x -> x + 1, 5)", "7"),
        Check("pipeline", "print 16 |> sqrt", "4"),
        Check("pipeline-lambda", "print 5 |> \\x -> x * x |> \\x -> x + 1", "26"),
        Check("closure-capture", "fun adder(n) = \\x -> x + n\nlet add5 = adder(5)\nprint add5(10)", "15"),
        Check("builtin-mod", "print mod(17, 5)", "2"),
        Check("builtin-div", "print div(17, 5)", "3"),
        Check("builtin-floor", "print floor(7/2)", "3"),
        Check("builtin-floor-neg", "print floor(-7/2)", "-4"),
        Check("builtin-sqrt", "print sqrt(99)", "9"),
        Check("builtin-max", "print max(2/3, 3/4)", "3/4"),
        Check("comment", "# a comment\nprint 1 # trailing\n# end", "1"),
        Check("big-numbers", "fun fact(n) = if n <= 1 then 1 else n * fact(n - 1)\nprint fact(50)",
            "30414093201713378043612608166064768844377641568960512000000000000"),
    )

    /** Returns (passed, failed, report). */
    fun run(): Triple<Int, Int, String> {
        var pass = 0
        var fail = 0
        val sb = StringBuilder()
        for (c in checks) {
            val got = try { runToString(c.src) } catch (e: Exception) { "error: ${e.message}" }
            if (got == c.expected) {
                pass++
                sb.append("  ok   ${c.name}\n")
            } else {
                fail++
                sb.append("  FAIL ${c.name}: expected '${c.expected}', got '$got'\n")
            }
        }
        // Depth-guard check: expects a clean QuillError, not a stack overflow.
        val guardName = "recursion-depth-guard"
        val guardGot = try {
            runToString("fun loop(n) = loop(n + 1)\nprint loop(0)")
        } catch (e: QuillError) { "guarded: ${e.message}" } catch (e: Exception) { "unguarded: $e" }
        if (guardGot == "guarded: recursion depth limit (10000) exceeded") {
            pass++
            sb.append("  ok   $guardName\n")
        } else {
            fail++
            sb.append("  FAIL $guardName: got '$guardGot'\n")
        }
        sb.append("\n$pass passed, $fail failed\n")
        return Triple(pass, fail, sb.toString())
    }
}

/** Random program generator for differential testing across backends. */
class Fuzzer(seed: Long) {
    private var state = seed

    private fun nextInt(bound: Int): Int {
        state = state * 6364136223846793005L + 1442695040888963407L
        val v = ((state ushr 33) % bound).toInt()
        return if (v < 0) v + bound else v
    }

    private fun smallNum(): String = when (nextInt(4)) {
        0 -> "${nextInt(50)}"
        1 -> "${nextInt(20)}.${nextInt(100)}"
        2 -> "${nextInt(9) + 1}"
        else -> "${nextInt(200)}"
    }

    /** Expression over the given variable names; division is kept nonzero by construction. */
    private fun expr(vars: List<String>, depth: Int): String {
        if (depth <= 0) return if (vars.isNotEmpty() && nextInt(3) > 0) vars[nextInt(vars.size)] else smallNum()
        return when (nextInt(8)) {
            0 -> "(${expr(vars, depth - 1)} + ${expr(vars, depth - 1)})"
            1 -> "(${expr(vars, depth - 1)} - ${expr(vars, depth - 1)})"
            2 -> "(${expr(vars, depth - 1)} * ${expr(vars, depth - 1)})"
            3 -> "(${expr(vars, depth - 1)} / ((${expr(vars, depth - 1)})^2 + 1))"
            4 -> "(${expr(vars, depth - 1)} ^ ${nextInt(5)})"
            5 -> "(if ${expr(vars, depth - 1)} < ${expr(vars, depth - 1)} then ${expr(vars, depth - 1)} else ${expr(vars, depth - 1)})"
            6 -> when (nextInt(4)) {
                0 -> "mod(${expr(vars, depth - 1)}, ((${expr(vars, depth - 1)})^2 + 1))"
                1 -> "max(${expr(vars, depth - 1)}, ${expr(vars, depth - 1)})"
                2 -> "floor(${expr(vars, depth - 1)})"
                else -> "sqrt((${expr(vars, depth - 1)})^2)"
            }
            else -> "(${expr(vars, depth - 1)})"
        }
    }

    fun program(): String {
        val sb = StringBuilder()
        sb.append("# fuzz program\n")
        val vars = mutableListOf<String>()
        repeat(nextInt(3) + 1) { i ->
            sb.append("let v$i = ${expr(vars, 2)}\n")
            vars.add("v$i")
        }
        sb.append("fun f0(x) = ${expr(listOf("x") + vars, 2)}\n")
        sb.append("fun rec0(n, acc) = if n <= 0 then acc else rec0(n - 1, acc + f0(n))\n")
        sb.append("print rec0(${nextInt(15) + 1}, 0)\n")
        sb.append("print ${expr(vars, 3)}\n")
        sb.append("print (${expr(vars, 2)}) |> \\x -> ${expr(listOf("x"), 2)}\n")
        sb.append("print f0(${expr(vars, 1)})\n")
        val hof = nextInt(2) == 0
        if (hof) {
            sb.append("fun apply2(g, x) = g(g(x))\n")
            sb.append("print apply2(\\y -> ${expr(listOf("y"), 1)}, ${expr(vars, 1)})\n")
        }
        return sb.toString()
    }
}
