/* Quill native runtime: arbitrary-precision rationals for the asm/C/Zig/LLVM/
 * COBOL backends. Self-contained (no libgmp). Values are opaque i64 handles.
 *
 * Two representations behind one handle type:
 *  - even handle: pointer to a heap Rat (arbitrary precision)
 *  - odd handle:  packed small rational — numerator in the high 32 bits
 *    (signed), denominator in bits 1..31 (unsigned, >= 1). Small-small
 *    arithmetic runs entirely in 64-bit registers: no allocation, no bignum
 *    division. malloc'd pointers are always even, so the tag bit is free.
 *
 * Memory is never freed (programs are short-lived batch computations).
 *
 * Build: cc prog.c quill-rt.c -o prog
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>

typedef long long i64;

static void qrt_fail(const char *msg) {
    fprintf(stderr, "error: %s\n", msg);
    exit(1);
}

/* ---- naturals: little-endian limbs, base 1e9 ---------------------------- */
#define BASE 1000000000u
typedef struct { uint32_t *d; int n; } Nat; /* n==0 => zero */

static Nat nat_make(int n) {
    Nat a;
    a.d = (uint32_t *)calloc(n > 0 ? n : 1, sizeof(uint32_t));
    a.n = n;
    return a;
}
static void nat_trim(Nat *a) { while (a->n > 0 && a->d[a->n - 1] == 0) a->n--; }
static Nat nat_from_u64(unsigned long long v) {
    Nat a = nat_make(3);
    a.d[0] = (uint32_t)(v % BASE);
    a.d[1] = (uint32_t)((v / BASE) % BASE);
    a.d[2] = (uint32_t)(v / BASE / BASE);
    a.n = 3; nat_trim(&a);
    return a;
}
static int nat_cmp(Nat a, Nat b) {
    if (a.n != b.n) return a.n < b.n ? -1 : 1;
    for (int i = a.n - 1; i >= 0; i--)
        if (a.d[i] != b.d[i]) return a.d[i] < b.d[i] ? -1 : 1;
    return 0;
}
static Nat nat_add(Nat a, Nat b) {
    int n = (a.n > b.n ? a.n : b.n) + 1;
    Nat r = nat_make(n);
    uint32_t carry = 0;
    for (int i = 0; i < n; i++) {
        uint32_t s = carry;
        if (i < a.n) s += a.d[i];
        if (i < b.n) s += b.d[i];
        r.d[i] = s % BASE; carry = s / BASE;
    }
    r.n = n; nat_trim(&r);
    return r;
}
static Nat nat_sub(Nat a, Nat b) { /* requires a >= b */
    Nat r = nat_make(a.n);
    int64_t borrow = 0;
    for (int i = 0; i < a.n; i++) {
        int64_t s = (int64_t)a.d[i] - borrow - (i < b.n ? b.d[i] : 0);
        if (s < 0) { s += BASE; borrow = 1; } else borrow = 0;
        r.d[i] = (uint32_t)s;
    }
    r.n = a.n; nat_trim(&r);
    return r;
}
static Nat nat_mul(Nat a, Nat b) {
    if (a.n == 0 || b.n == 0) return nat_make(0);
    Nat r = nat_make(a.n + b.n);
    for (int i = 0; i < a.n; i++) {
        uint64_t carry = 0;
        for (int j = 0; j < b.n; j++) {
            uint64_t cur = (uint64_t)r.d[i + j] + (uint64_t)a.d[i] * b.d[j] + carry;
            r.d[i + j] = (uint32_t)(cur % BASE);
            carry = cur / BASE;
        }
        int k = i + b.n;
        while (carry) { uint64_t cur = r.d[k] + carry; r.d[k] = (uint32_t)(cur % BASE); carry = cur / BASE; k++; }
    }
    r.n = a.n + b.n; nat_trim(&r);
    return r;
}
static Nat nat_mul_u32_add(Nat a, uint32_t m, uint32_t add) {
    Nat r = nat_make(a.n + 2);
    uint64_t carry = add;
    for (int i = 0; i < a.n; i++) {
        uint64_t cur = (uint64_t)a.d[i] * m + carry;
        r.d[i] = (uint32_t)(cur % BASE);
        carry = cur / BASE;
    }
    int k = a.n;
    while (carry) { r.d[k++] = (uint32_t)(carry % BASE); carry /= BASE; }
    r.n = a.n + 2; nat_trim(&r);
    return r;
}
static void nat_divmod(Nat a, Nat b, Nat *q, Nat *rem) {
    if (b.n == 0) qrt_fail("division by zero");
    Nat r = nat_make(0);
    Nat qq = nat_make(a.n);
    qq.n = a.n;
    for (int i = a.n - 1; i >= 0; i--) {
        r = nat_mul_u32_add(r, BASE, a.d[i]);
        uint32_t lo = 0, hi = BASE - 1, dig = 0;
        while (lo <= hi) {
            uint32_t mid = lo + (hi - lo) / 2;
            Nat t = nat_mul_u32_add(b, mid, 0);
            if (nat_cmp(t, r) <= 0) { dig = mid; lo = mid + 1; } else { if (mid == 0) break; hi = mid - 1; }
        }
        qq.d[i] = dig;
        r = nat_sub(r, nat_mul_u32_add(b, dig, 0));
    }
    nat_trim(&qq);
    *q = qq; *rem = r;
}
static Nat nat_gcd(Nat a, Nat b) {
    while (b.n != 0) { Nat q, r; nat_divmod(a, b, &q, &r); a = b; b = r; }
    return a;
}
static Nat nat_parse(const char *s) {
    Nat r = nat_make(0);
    for (const char *p = s; *p; p++) {
        if (*p < '0' || *p > '9') qrt_fail("bad number literal");
        r = nat_mul_u32_add(r, 10, (uint32_t)(*p - '0'));
    }
    return r;
}
static char *nat_str(Nat a) {
    if (a.n == 0) { char *s = (char *)malloc(2); strcpy(s, "0"); return s; }
    char *s = (char *)malloc((size_t)a.n * 9 + 2);
    char *p = s;
    p += sprintf(p, "%u", a.d[a.n - 1]);
    for (int i = a.n - 2; i >= 0; i--) p += sprintf(p, "%09u", a.d[i]);
    return s;
}
/* fits in unsigned 64-bit? (limbs <= 2 always fits; BASE^2 < 2^63) */
static int nat_fits_u64(Nat a) { return a.n <= 2; }
static unsigned long long nat_to_u64(Nat a) {
    unsigned long long v = 0;
    for (int i = a.n - 1; i >= 0; i--) v = v * BASE + a.d[i];
    return v;
}

/* ---- big rationals: sign + normalized nat pair -------------------------- */
typedef struct { int sign; Nat num, den; } Rat; /* sign in {-1,0,1}; den >= 1 */

static Nat NAT1;
static int nat1_init = 0;
static Nat nat_one(void) {
    if (!nat1_init) { NAT1 = nat_mul_u32_add(nat_make(0), 10, 1); nat1_init = 1; }
    return NAT1;
}

static Rat *rat_new(int sign, Nat num, Nat den) {
    if (den.n == 0) qrt_fail("division by zero");
    Rat *r = (Rat *)malloc(sizeof(Rat));
    if (num.n == 0) { r->sign = 0; r->num = nat_make(0); r->den = nat_one(); return r; }
    Nat g = nat_gcd(num, den);
    Nat q1, q2, rr;
    nat_divmod(num, g, &q1, &rr);
    nat_divmod(den, g, &q2, &rr);
    r->sign = sign; r->num = q1; r->den = q2;
    return r;
}

/* ---- tagged small fast path --------------------------------------------- */
#define QS_TAG(h)  ((h) & 1)
#define QS_NMAX    ((i64)1 << 31)

static i64 qs_pack(i64 n, i64 d) {
    return (i64)(((unsigned long long)(n) << 32) | ((unsigned long long)d << 1) | 1ULL);
}
static i64 qs_num(i64 h) { return h >> 32; }
static i64 qs_den(i64 h) { return (i64)(((unsigned long long)h >> 1) & 0x7FFFFFFFULL); }

static i64 qs_gcd64(i64 a, i64 b) {
    while (b) { i64 t = b; b = a % b; a = t; }
    return a;
}

static Rat *rat_from_i64_pair(i64 n, i64 d) {
    int sign = 1;
    if (n < 0) { sign = -1; n = -n; }
    if (n == 0) sign = 0;
    return rat_new(sign, nat_from_u64((unsigned long long)n), nat_from_u64((unsigned long long)d));
}

/* normalize a 64-bit rational (|n|,|d| < 2^63); pack when small enough */
static i64 qs_norm(i64 n, i64 d) {
    if (d == 0) qrt_fail("division by zero");
    if (d < 0) { n = -n; d = -d; }
    if (n == 0) return qs_pack(0, 1);
    i64 g = qs_gcd64(n < 0 ? -n : n, d);
    n /= g; d /= g;
    if (n >= -QS_NMAX && n < QS_NMAX && d < QS_NMAX) return qs_pack(n, d);
    return (i64)rat_from_i64_pair(n, d);
}

/* demote a heap Rat to a packed handle when it fits (used on big-path results) */
static i64 rat_out(Rat *r) {
    if (nat_fits_u64(r->num) && nat_fits_u64(r->den)) {
        unsigned long long n = nat_to_u64(r->num), d = nat_to_u64(r->den);
        if (n < (unsigned long long)QS_NMAX && d < (unsigned long long)QS_NMAX) {
            i64 sn = (i64)n;
            if (r->sign < 0) sn = -sn;
            return qs_pack(sn, (i64)d);
        }
    }
    return (i64)r;
}

/* promote a packed handle to a heap Rat for the big path */
static Rat *RB(i64 h) { return QS_TAG(h) ? rat_from_i64_pair(qs_num(h), qs_den(h)) : (Rat *)h; }

/* ---- public API ---------------------------------------------------------- */

i64 qrt_lit(const char *num, const char *den) {
    int sign = 1;
    if (*num == '-') { sign = -1; num++; }
    if (strlen(num) <= 18 && strlen(den) <= 18) {
        i64 n = 0, d = 0;
        for (const char *p = num; *p; p++) n = n * 10 + (*p - '0');
        for (const char *p = den; *p; p++) d = d * 10 + (*p - '0');
        return qs_norm(sign < 0 ? -n : n, d);
    }
    Nat n = nat_parse(num), d = nat_parse(den);
    if (n.n == 0) sign = 0;
    return rat_out(rat_new(sign, n, d));
}

/* signed add: a + b with explicit signs (big path) */
static Rat *rat_add_signed(Rat *a, Rat *b, int bsign) {
    int sa = a->sign, sb = b->sign * bsign;
    Nat an = nat_mul(a->num, b->den), bn = nat_mul(b->num, a->den);
    Nat d = nat_mul(a->den, b->den);
    if (sa == 0) return rat_new(sb, bn, d);
    if (sb == 0) return rat_new(sa, an, d);
    if (sa == sb) return rat_new(sa, nat_add(an, bn), d);
    int c = nat_cmp(an, bn);
    if (c == 0) return rat_new(0, nat_make(0), nat_one());
    return c > 0 ? rat_new(sa, nat_sub(an, bn), d) : rat_new(sb, nat_sub(bn, an), d);
}

/* overflow-checked small ops: products of (n<2^31, d<2^31) stay < 2^62 */
i64 qrt_add(i64 a, i64 b) {
    if (QS_TAG(a) && QS_TAG(b)) {
        i64 n = qs_num(a) * qs_den(b) + qs_num(b) * qs_den(a);
        return qs_norm(n, qs_den(a) * qs_den(b));
    }
    return rat_out(rat_add_signed(RB(a), RB(b), 1));
}
i64 qrt_sub(i64 a, i64 b) {
    if (QS_TAG(a) && QS_TAG(b)) {
        i64 n = qs_num(a) * qs_den(b) - qs_num(b) * qs_den(a);
        return qs_norm(n, qs_den(a) * qs_den(b));
    }
    return rat_out(rat_add_signed(RB(a), RB(b), -1));
}
i64 qrt_mul(i64 a, i64 b) {
    if (QS_TAG(a) && QS_TAG(b))
        return qs_norm(qs_num(a) * qs_num(b), qs_den(a) * qs_den(b));
    Rat *x = RB(a), *y = RB(b);
    if (x->sign == 0 || y->sign == 0) return qs_pack(0, 1);
    return rat_out(rat_new(x->sign * y->sign, nat_mul(x->num, y->num), nat_mul(x->den, y->den)));
}
i64 qrt_div(i64 a, i64 b) {
    if (QS_TAG(a) && QS_TAG(b)) {
        if (qs_num(b) == 0) qrt_fail("division by zero");
        return qs_norm(qs_num(a) * qs_den(b), qs_den(a) * qs_num(b));
    }
    Rat *x = RB(a), *y = RB(b);
    if (y->sign == 0) qrt_fail("division by zero");
    if (x->sign == 0) return qs_pack(0, 1);
    return rat_out(rat_new(x->sign * y->sign, nat_mul(x->num, y->den), nat_mul(x->den, y->num)));
}
i64 qrt_neg(i64 a) {
    if (QS_TAG(a)) return qs_pack(-qs_num(a), qs_den(a));
    Rat *x = (Rat *)a;
    Rat *r = (Rat *)malloc(sizeof(Rat));
    r->sign = -x->sign; r->num = x->num; r->den = x->den;
    return (i64)r;
}

static int rat_cmp_big(Rat *x, Rat *y) {
    if (x->sign != y->sign) return x->sign < y->sign ? -1 : 1;
    if (x->sign == 0) return 0;
    int c = nat_cmp(nat_mul(x->num, y->den), nat_mul(y->num, x->den));
    return x->sign > 0 ? c : -c;
}
static int rat_cmp_h(i64 a, i64 b) {
    if (QS_TAG(a) && QS_TAG(b)) {
        i64 l = qs_num(a) * qs_den(b), r = qs_num(b) * qs_den(a);
        return l < r ? -1 : l > r ? 1 : 0;
    }
    return rat_cmp_big(RB(a), RB(b));
}
static i64 qb(int b) { return qs_pack(b ? 1 : 0, 1); }
i64 qrt_lt(i64 a, i64 b) { return qb(rat_cmp_h(a, b) < 0); }
i64 qrt_le(i64 a, i64 b) { return qb(rat_cmp_h(a, b) <= 0); }
i64 qrt_gt(i64 a, i64 b) { return qb(rat_cmp_h(a, b) > 0); }
i64 qrt_ge(i64 a, i64 b) { return qb(rat_cmp_h(a, b) >= 0); }
i64 qrt_eq(i64 a, i64 b) { return qb(rat_cmp_h(a, b) == 0); }
i64 qrt_ne(i64 a, i64 b) { return qb(rat_cmp_h(a, b) != 0); }
i64 qrt_truthy(i64 a) {
    if (QS_TAG(a)) return qs_num(a) != 0;
    return ((Rat *)a)->sign != 0;
}

static Nat nat_pow(Nat b, long e) {
    Nat r = nat_one();
    while (e > 0) {
        if (e & 1) r = nat_mul(r, b);
        e >>= 1;
        if (e > 0) b = nat_mul(b, b);
    }
    return r;
}
i64 qrt_pow(i64 a, i64 b) {
    Rat *y = RB(b);
    Nat one = nat_one();
    if (nat_cmp(y->den, one) != 0) qrt_fail("exponent must be an integer");
    char *es = nat_str(y->num);
    if (strlen(es) > 6) qrt_fail("exponent too large");
    long k = strtol(es, NULL, 10);
    if (y->sign < 0) k = -k;
    Rat *x = RB(a);
    if (k >= 0) {
        int s = x->sign == 0 ? (k == 0 ? 1 : 0) : (x->sign < 0 && (k & 1)) ? -1 : 1;
        if (x->sign == 0 && k > 0) return qs_pack(0, 1);
        return rat_out(rat_new(s, nat_pow(x->num, k), nat_pow(x->den, k)));
    }
    if (x->sign == 0) qrt_fail("division by zero");
    int s = (x->sign < 0 && ((-k) & 1)) ? -1 : 1;
    return rat_out(rat_new(s, nat_pow(x->den, -k), nat_pow(x->num, -k)));
}

/* floor as a rational integer */
i64 qrt_floor(i64 a) {
    if (QS_TAG(a)) {
        i64 n = qs_num(a), d = qs_den(a);
        i64 q = n / d;
        if (n % d != 0 && n < 0) q -= 1;
        return qs_norm(q, 1);
    }
    Rat *x = (Rat *)a;
    Nat q, r;
    nat_divmod(x->num, x->den, &q, &r);
    if (x->sign >= 0) return rat_out(rat_new(q.n == 0 ? 0 : 1, q, nat_one()));
    if (r.n != 0) q = nat_add(q, nat_one());
    return rat_out(rat_new(q.n == 0 ? 0 : -1, q, nat_one()));
}
i64 qrt_bdiv(i64 a, i64 b) { return qrt_floor(qrt_div(a, b)); }
i64 qrt_bmod(i64 a, i64 b) { return qrt_sub(a, qrt_mul(b, qrt_bdiv(a, b))); }
i64 qrt_bsqrt(i64 a) {
    i64 f = qrt_floor(a);
    if (QS_TAG(f)) {
        i64 v = qs_num(f);
        if (v < 0) qrt_fail("sqrt of negative number");
        if (v < 2) return qs_pack(v, 1);
        i64 x = v, y = (x + 1) / 2;
        while (y < x) { x = y; y = (x + v / x) / 2; }
        return qs_pack(x, 1);
    }
    Rat *ff = (Rat *)f;
    if (ff->sign < 0) qrt_fail("sqrt of negative number");
    if (ff->sign == 0) return qs_pack(0, 1);
    Nat x = ff->num, one = nat_one(), two = nat_mul_u32_add(nat_make(0), 10, 2);
    Nat y, r, t;
    nat_divmod(nat_add(x, one), two, &y, &r);
    while (nat_cmp(y, x) < 0) {
        x = y;
        nat_divmod(ff->num, x, &t, &r);
        nat_divmod(nat_add(x, t), two, &y, &r);
    }
    return rat_out(rat_new(1, x, nat_one()));
}
i64 qrt_bmax(i64 a, i64 b) { return rat_cmp_h(a, b) >= 0 ? a : b; }

void qrt_print(i64 a) {
    if (QS_TAG(a)) {
        i64 n = qs_num(a), d = qs_den(a);
        if (d == 1) printf("%lld\n", n);
        else printf("%lld/%lld\n", n, d);
        return;
    }
    Rat *x = (Rat *)a;
    char *n = nat_str(x->num);
    const char *s = x->sign < 0 ? "-" : "";
    if (nat_cmp(x->den, nat_one()) == 0) printf("%s%s\n", s, n);
    else printf("%s%s/%s\n", s, n, nat_str(x->den));
}

/* ---- closures + depth guard --------------------------------------------- */
typedef struct { void *fn; i64 *env; } Clo;

i64 qrt_clo_new(void *fn, i64 ncaps) {
    Clo *c = (Clo *)malloc(sizeof(Clo));
    c->fn = fn;
    c->env = (i64 *)calloc(ncaps > 0 ? (size_t)ncaps : 1, sizeof(i64));
    return (i64)c;
}
void qrt_clo_set(i64 c, i64 i, i64 v) { ((Clo *)c)->env[i] = v; }
i64 qrt_clo_get(i64 c, i64 i) { return ((Clo *)c)->env[i]; }
void *qrt_clo_fn(i64 c) { return ((Clo *)c)->fn; }

static int qrt_depth = 0;
void qrt_enter(void) {
    if (++qrt_depth > 10000) qrt_fail("recursion depth limit (10000) exceeded");
}
void qrt_exit(void) { qrt_depth--; }
