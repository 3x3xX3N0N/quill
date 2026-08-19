package quill

/** JS actual backed by native BigInt (held as dynamic). */
actual class BInt(val v: dynamic) : Comparable<BInt> {
    actual fun add(o: BInt): BInt { val a = v; val b = o.v; return BInt(js("a + b")) }
    actual fun sub(o: BInt): BInt { val a = v; val b = o.v; return BInt(js("a - b")) }
    actual fun mul(o: BInt): BInt { val a = v; val b = o.v; return BInt(js("a * b")) }
    actual fun quot(o: BInt): BInt { val a = v; val b = o.v; return BInt(js("a / b")) }
    actual fun rem(o: BInt): BInt { val a = v; val b = o.v; return BInt(js("a % b")) }
    actual fun neg(): BInt { val a = v; return BInt(js("-a")) }

    actual fun gcd(o: BInt): BInt {
        var a = abs()
        var b = o.abs()
        while (b.signum() != 0) {
            val t = b
            b = a.rem(b)
            a = t
        }
        return a
    }

    private fun abs(): BInt = if (signum() < 0) neg() else this

    actual fun isqrt(): BInt {
        if (signum() < 0) throw QuillError("isqrt of negative")
        if (signum() == 0) return this
        var x: BInt = this
        var y: BInt = x.add(bintOf(1)).quot(bintOf(2))
        while (y < x) {
            x = y
            y = x.add(quot(x)).quot(bintOf(2))
        }
        return x
    }

    actual fun signum(): Int {
        val a = v
        val zero = js("BigInt(0)")
        return when {
            js("a < zero") as Boolean -> -1
            js("a > zero") as Boolean -> 1
            else -> 0
        }
    }

    actual override fun compareTo(other: BInt): Int {
        val a = v
        val b = other.v
        return when {
            js("a < b") as Boolean -> -1
            js("a > b") as Boolean -> 1
            else -> 0
        }
    }

    actual override fun toString(): String { val a = v; return js("a.toString()") as String }
    actual override fun equals(other: Any?): Boolean {
        if (other !is BInt) return false
        val a = v
        val b = other.v
        return js("a === b") as Boolean
    }
    actual override fun hashCode(): Int = toString().hashCode()
}

actual fun bintOf(v: Long): BInt { val s = v.toString(); return BInt(js("BigInt(s)")) }
actual fun bintParse(s: String): BInt = BInt(js("BigInt(s)"))
