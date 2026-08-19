package quill

/** Minimal arbitrary-precision integer, backed by java.math.BigInteger on JVM and BigInt on JS. */
expect class BInt : Comparable<BInt> {
    fun add(o: BInt): BInt
    fun sub(o: BInt): BInt
    fun mul(o: BInt): BInt
    /** Quotient truncated toward zero. */
    fun quot(o: BInt): BInt
    /** Remainder of truncated division. */
    fun rem(o: BInt): BInt
    fun neg(): BInt
    fun gcd(o: BInt): BInt
    /** Integer square root; requires a non-negative receiver. */
    fun isqrt(): BInt
    fun signum(): Int
    override fun compareTo(other: BInt): Int
    override fun toString(): String
    override fun equals(other: Any?): Boolean
    override fun hashCode(): Int
}

expect fun bintOf(v: Long): BInt
expect fun bintParse(s: String): BInt

val B0 = bintOf(0)
val B1 = bintOf(1)

fun BInt.isZero(): Boolean = signum() == 0

/** Floor division. */
fun bintFloorDiv(a: BInt, b: BInt): BInt {
    val q = a.quot(b)
    val r = a.rem(b)
    return if (!r.isZero() && (a.signum() < 0) != (b.signum() < 0)) q.sub(B1) else q
}

fun bintPowNonNeg(base: BInt, e: Long): BInt {
    var result = B1
    var b = base
    var n = e
    while (n > 0) {
        if (n and 1L == 1L) result = result.mul(b)
        n = n shr 1
        if (n > 0) b = b.mul(b)
    }
    return result
}
