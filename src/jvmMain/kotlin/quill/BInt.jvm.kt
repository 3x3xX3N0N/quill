package quill

import java.math.BigInteger

actual class BInt(val v: BigInteger) : Comparable<BInt> {
    actual fun add(o: BInt) = BInt(v.add(o.v))
    actual fun sub(o: BInt) = BInt(v.subtract(o.v))
    actual fun mul(o: BInt) = BInt(v.multiply(o.v))
    actual fun quot(o: BInt) = BInt(v.divide(o.v))
    actual fun rem(o: BInt) = BInt(v.remainder(o.v))
    actual fun neg() = BInt(v.negate())
    actual fun gcd(o: BInt) = BInt(v.gcd(o.v))
    actual fun isqrt() = BInt(v.sqrt())
    actual fun signum(): Int = v.signum()
    actual override fun compareTo(other: BInt): Int = v.compareTo(other.v)
    actual override fun toString(): String = v.toString()
    actual override fun equals(other: Any?): Boolean = other is BInt && v == other.v
    actual override fun hashCode(): Int = v.hashCode()
}

actual fun bintOf(v: Long): BInt = BInt(BigInteger.valueOf(v))
actual fun bintParse(s: String): BInt = BInt(BigInteger(s))
