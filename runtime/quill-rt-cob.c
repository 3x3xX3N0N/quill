/* 32-bit handle shim over quill-rt.c for GnuCOBOL's C interop (32-bit MinGW).
 * The runtime's handles are 64-bit (tagged small rationals use the high bits),
 * so this shim maps them through a table and hands COBOL small indices.
 *
 * Build: cobc -x prog.cob quill-rt.c quill-rt-cob.c
 */
#include <stdlib.h>
#include <stdio.h>

typedef long long i64;
extern i64 qrt_lit(const char *, const char *);
extern i64 qrt_add(i64, i64), qrt_sub(i64, i64), qrt_mul(i64, i64), qrt_div(i64, i64);
extern i64 qrt_pow(i64, i64), qrt_neg(i64);
extern i64 qrt_lt(i64, i64), qrt_le(i64, i64), qrt_gt(i64, i64), qrt_ge(i64, i64);
extern i64 qrt_eq(i64, i64), qrt_ne(i64, i64), qrt_truthy(i64);
extern i64 qrt_bmod(i64, i64), qrt_bdiv(i64, i64), qrt_floor(i64), qrt_bsqrt(i64), qrt_bmax(i64, i64);
extern void qrt_print(i64);
extern i64 qrt_clo_new(void *, i64);
extern void qrt_clo_set(i64, i64, i64);
extern i64 qrt_clo_get(i64, i64);
extern void *qrt_clo_fn(i64);
extern void qrt_enter(void), qrt_exit(void);

static i64 *qtab = 0;
static int qcap = 0, qlen = 0;

static int put(i64 h) {
    if (qlen >= qcap) {
        qcap = qcap ? qcap * 2 : 4096;
        qtab = (i64 *)realloc(qtab, (size_t)qcap * sizeof(i64));
        if (!qtab) { fprintf(stderr, "error: out of memory\n"); exit(1); }
    }
    qtab[qlen] = h;
    return qlen++;
}
static i64 get(int i) { return qtab[i]; }

int qc_lit(const char *n, const char *d) { return put(qrt_lit(n, d)); }
int qc_add(int a, int b) { return put(qrt_add(get(a), get(b))); }
int qc_sub(int a, int b) { return put(qrt_sub(get(a), get(b))); }
int qc_mul(int a, int b) { return put(qrt_mul(get(a), get(b))); }
int qc_div(int a, int b) { return put(qrt_div(get(a), get(b))); }
int qc_pow(int a, int b) { return put(qrt_pow(get(a), get(b))); }
int qc_neg(int a) { return put(qrt_neg(get(a))); }
int qc_lt(int a, int b) { return put(qrt_lt(get(a), get(b))); }
int qc_le(int a, int b) { return put(qrt_le(get(a), get(b))); }
int qc_gt(int a, int b) { return put(qrt_gt(get(a), get(b))); }
int qc_ge(int a, int b) { return put(qrt_ge(get(a), get(b))); }
int qc_eq(int a, int b) { return put(qrt_eq(get(a), get(b))); }
int qc_ne(int a, int b) { return put(qrt_ne(get(a), get(b))); }
int qc_truthy(int a) { return (int)qrt_truthy(get(a)); }
int qc_bmod(int a, int b) { return put(qrt_bmod(get(a), get(b))); }
int qc_bdiv(int a, int b) { return put(qrt_bdiv(get(a), get(b))); }
int qc_floor(int a) { return put(qrt_floor(get(a))); }
int qc_bsqrt(int a) { return put(qrt_bsqrt(get(a))); }
int qc_bmax(int a, int b) { return put(qrt_bmax(get(a), get(b))); }
int qc_print(int a) { qrt_print(get(a)); return 0; }
/* closures hold a small dispatch id rather than a function pointer */
int qc_clo_new(int id, int n) { return put(qrt_clo_new((void *)(long)id, n)); }
int qc_clo_set(int c, int i, int v) { qrt_clo_set(get(c), i, get(v)); return 0; }
int qc_clo_get(int c, int i) { return put(qrt_clo_get(get(c), i)); }
int qc_clo_id(int c) { return (int)(long)qrt_clo_fn(get(c)); }
int qc_enter(void) { qrt_enter(); return 0; }
int qc_exit(void) { qrt_exit(); return 0; }
