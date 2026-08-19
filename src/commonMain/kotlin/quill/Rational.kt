package quill

class QuillError(message: String) : Exception(message)

/** Exact rational number: normalized num/den with den > 0. */
class Rational private constructor(val num: BInt, val den: BInt) {
    companion object {
        val ZERO = Rational(B0, B1)
        val ONE = Rational(B1, B1)

        fun of(n: BInt, d: BInt): Rational {
            if (d.isZero()) throw QuillError("division by zero")
            var nn = n
            var dd = d
            if (dd.signum() < 0) { nn = nn.neg(); dd = dd.neg() }
            if (nn.isZero()) return Rational(B0, B1)
            val g = nn.gcd(dd)
            return Rational(nn.quot(g), dd.quot(g))
        }

        fun ofInt(v: Long): Rational = Rational(bintOf(v), B1)
        fun ofBig(n: BInt): Rational = Rational(n, B1)

        /** Parse "123", "12.5", or "3/10" into an exact rational. */
        fun parse(s: String): Rational {
            val t = s.trim()
            val slash = t.indexOf('/')
            if (slash >= 0) return of(bintParse(t.substring(0, slash)), bintParse(t.substring(slash + 1)))
            val dot = t.indexOf('.')
            if (dot < 0) return ofBig(bintParse(t))
            val intPart = t.substring(0, dot).ifEmpty { "0" }
            val fracPart = t.substring(dot + 1)
            val scale = bintPowNonNeg(bintOf(10), fracPart.length.toLong())
            val neg = intPart.startsWith("-")
            val whole = bintParse(intPart).let { if (neg) it.neg() else it }
            val combined = whole.mul(scale).add(bintParse(fracPart.ifEmpty { "0" }))
            return of(if (neg) combined.neg() else combined, scale)
        }
    }

    val isInteger: Boolean get() = den == B1

    operator fun plus(o: Rational) = of(num.mul(o.den).add(o.num.mul(den)), den.mul(o.den))
    operator fun minus(o: Rational) = of(num.mul(o.den).sub(o.num.mul(den)), den.mul(o.den))
    operator fun times(o: Rational) = of(num.mul(o.num), den.mul(o.den))
    operator fun div(o: Rational): Rational {
        if (o.num.isZero()) throw QuillError("division by zero")
        return of(num.mul(o.den), den.mul(o.num))
    }
    operator fun unaryMinus() = Rational(num.neg(), den)

    fun pow(e: Rational): Rational {
        if (!e.isInteger) throw QuillError("exponent must be an integer, got ${e.show()}")
        val es = e.num.toString()
        val k = es.toLongOrNull() ?: throw QuillError("exponent too large: $es")
        if (k > 100000 || k < -100000) throw QuillError("exponent too large: $es")
        return if (k >= 0) {
            Rational(bintPowNonNeg(num, k), bintPowNonNeg(den, k))
        } else {
            if (num.isZero()) throw QuillError("division by zero")
            of(bintPowNonNeg(den, -k), bintPowNonNeg(num, -k))
        }
    }

    /** Floor as a big integer. */
    fun floorBig(): BInt = if (isInteger) num else bintFloorDiv(num, den)

    fun signum(): Int = num.signum()

    operator fun compareTo(o: Rational): Int = num.mul(o.den).compareTo(o.num.mul(den))

    fun show(): String = if (isInteger) num.toString() else "$num/$den"

    override fun toString() = show()
    override fun equals(other: Any?) = other is Rational && num == other.num && den == other.den
    override fun hashCode() = num.hashCode() * 31 + den.hashCode()
}

/** Runtime helpers shared by the interpreter and generated Kotlin code. */
object Q {
    private var depth = 0
    const val MAX_DEPTH = 10000

    fun resetDepth() { depth = 0 }

    /** Depth guard used by transpiled Kotlin functions. */
    inline fun <T> depth(body: () -> T): T {
        enter()
        try { return body() } finally { exit() }
    }

    fun enter() {
        if (++depth > MAX_DEPTH) { depth = 0; throw QuillError("recursion depth limit ($MAX_DEPTH) exceeded") }
    }
    fun exit() { depth-- }

    fun i(v: Long): Rational = Rational.ofInt(v)
    fun r(n: String, d: String): Rational = Rational.of(bintParse(n), bintParse(d))
    fun truthy(v: Rational): Boolean = v.signum() != 0
    fun bool(b: Boolean): Rational = if (b) Rational.ONE else Rational.ZERO

    fun lt(a: Rational, b: Rational) = bool(a < b)
    fun le(a: Rational, b: Rational) = bool(a <= b)
    fun gt(a: Rational, b: Rational) = bool(a > b)
    fun ge(a: Rational, b: Rational) = bool(a >= b)
    fun eq(a: Rational, b: Rational) = bool(a == b)
    fun ne(a: Rational, b: Rational) = bool(a != b)

    fun pow(a: Rational, b: Rational) = a.pow(b)
    fun floor(a: Rational): Rational = Rational.ofBig(a.floorBig())
    fun mod(a: Rational, b: Rational): Rational {
        if (b.signum() == 0) throw QuillError("division by zero")
        return a - b * floor(a / b)
    }
    fun divInt(a: Rational, b: Rational): Rational = floor(a / b)
    fun sqrt(a: Rational): Rational {
        val f = a.floorBig()
        if (f.signum() < 0) throw QuillError("sqrt of negative number")
        return Rational.ofBig(f.isqrt())
    }
    fun max(a: Rational, b: Rational): Rational = if (a >= b) a else b
    fun show(a: Rational): String = a.show()
}
