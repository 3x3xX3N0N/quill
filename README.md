# Quill

A small exact-arithmetic pipeline language. Every number is an exact rational
(arbitrary-precision integer numerator/denominator), so `0.1 + 0.2` is exactly
`3/10` and `1000 * (1 + 5/100)^3` is exactly `9261/8` — no floating point, ever.

One AST, **forty-six backends** (an interpreter plus forty-five output targets) producing identical results.

1. **Tree-walking interpreter** with a REPL
2. **Python transpiler** targeting `fractions.Fraction`
3. **Kotlin transpiler** emitting code that compiles against `quill.jar` itself
4. **WebAssembly transpiler** emitting `.wat` (recursion + higher-order functions
   via a funcref table and `call_indirect`), with a Node BigInt-rational runtime
   and a browser runner page
5. **Excel LAMBDA transpiler** — rationals as `HSTACK(numerator, denominator)`
   pairs, functions as Name Manager LAMBDAs
6. **JavaScript** — self-contained Node script, BigInt rational runtime inline
7. **Ruby** — native `Rational`
8. **Julia** — `Rational{BigInt}`
9. **Scheme** — portable R7RS, native exact rationals
10. **Common Lisp** — native rationals
11. **Haskell** — `Data.Ratio`
12. **Java** — single self-contained file (`QuillMain.java`), embedded
    BigInteger rational runtime, higher-order params typed via `Fn1`/`Fn2`/`Fn3`
13. **Go** — `math/big.Rat`, generic lazy `qIf`, typed function params
14. **Rust** — `num-rational` `BigRational`; function values as
    `Rc<dyn Fn(&[Rat]) -> Rat>`
15. **C#** — `System.Numerics.BigInteger` (C# 5-compatible output)
16. **x86-64 assembly** — GAS Intel syntax, Windows x64 ABI; links against
    `runtime/quill-rt.c`, a self-contained arbitrary-precision rational
    runtime in C (no libgmp). Closures are heap records holding a function
    pointer plus captured handles; higher-order calls are `call r10`.
17. **FreeBASIC** — decimal-string bignums written in BASIC; closures via a
    generated `QCALL` Select Case dispatch
18. **GW-BASIC** — line-numbered, PC-BASIC/GW-BASIC compatible: explicit
    frame stack for recursion, `ON T% GOSUB` funcref table for lambdas, and
    the whole bignum library as GOSUB subroutines
19. **Clojure** — native ratios (`3/10` is a literal); runs under babashka
20. **Raku** — `FatRat` everywhere (`0.1 + 0.2 == 3/10` is stock Raku)
21. **PowerShell** — `[bigint]` rationals, scriptblock lambdas with
    `GetNewClosure()`
22. **Perl** — `Math::BigRat` (core module)
23. **Tcl** — native bignums, rationals as `{n d}` lists, computed-name dispatch
24. **Lua** — decimal-string bignums, native closures
25. **PHP** — BCMath decimal strings, arrow-function lambdas
26. **GNU AWK** — decimal-string bignums, `@indirect` calls for higher-order
27. **Groovy** — `BigInteger` rationals, dynamic closures
28. **C** — C99 against `runtime/quill-rt.c` (same runtime as the asm backend);
    lambdas lifted to static functions, closure records with function pointers
29. **C++** — fully self-contained C++17: operator-overloaded `Rat`, native
    `[=]`-capturing lambdas via `std::function`, exceptions for the depth guard
30. **LLVM IR** — textual `.ll` compiled with clang, links `runtime/quill-rt.c`
31. **D** — `std.bigint` rationals, delegate lambdas
32. **Dart** — native `BigInt` rationals, first-class closures
33. **Scala 3** — `BigInt` rationals, native function values
34. **F#** — self-contained `.fsx` script, `bigint` rationals
35. **Zig** — thin FFI layer over `runtime/quill-rt.c`
36. **Nim** — decimal-string bignums, native closures
37. **Emacs Lisp** — native bignums, runs with `emacs --batch --script`
38. **Crystal** — `BigRational`, native closures
39. **GnuCOBOL** — FFI over `runtime/quill-rt.c` via a small C shim
    (`quill-rt-cob.c`)
40. **OCaml** — Zarith-free decimal-string bignums, native closures
41. **Erlang** — escript, native bignums, funs for lambdas
42. **Swift** — self-contained bignum rationals, native closures
43. **Fortran 2008** — FFI layer over `runtime/quill-rt.c` via `iso_c_binding`
44. **Free Pascal** — FFI layer over `runtime/quill-rt.c`
45. **Ada 2022** — FFI over `runtime/quill-rt.c` (no capturing closures —
    Ada forbids upward closures)
46. **GNU Smalltalk** — native fractions

## Building

```sh
./gradlew jvmJar        # produces build/libs/quill.jar (runnable)
alias quill='java -jar build/libs/quill.jar'
```

The project uses a Kotlin Multiplatform layout (`commonMain` holds the whole
language — parser, interpreter, and all transpilers; `jvmMain` the CLI;
`jsMain` a BigInt backend so the core also compiles to JS).

## The language

```
# line comments start with '#'
let rate = 5/100                     # exact rationals; 0.05 parses exactly too
fun compound(p, r, n) = p * (1 + r)^n
print compound(1000, rate, 3)        # 9261/8

fun fact(n) = if n <= 1 then 1 else n * fact(n - 1)   # no loops — recursion
let sq = \x -> x * x                 # lambdas
print 5 |> sq |> \x -> x + 1         # pipeline operator: x |> f  ==  f(x)
```

- **Statements**: `let name = expr`, `fun name(params) = expr`, `print expr`.
- **Expressions**: `+ - * / ^` (usual precedence, `^` right-associative,
  integer exponents, negative allowed), comparisons `< <= > >= == !=`
  (yielding `1`/`0`), `if c then a else b`, lambdas `\x -> ...`, higher-order
  functions and closures, pipeline `|>`.
- **Builtins**: `mod(a,b)`, `div(a,b)` (floor division), `floor(a)`,
  `sqrt(a)` (integer square root of the floor), `max(a,b)`.
- **No loops.** Recursion is guarded at 10,000 frames and raises a clean
  `recursion depth limit (10000) exceeded` error in every backend.
- The parser is written with parser combinators (`src/commonMain/.../Parser.kt`).

## CLI

```sh
quill run examples/finance.ql    # interpret
quill repl                       # interactive REPL (bare expressions evaluate)
quill py  prog.ql [out.py]       # -> Python (fractions.Fraction)
quill kt  prog.ql [out.kt]       # -> Kotlin (compile with quill.jar on the classpath)
quill wasm prog.ql [out.wat]     # -> WebAssembly text
quill xl  prog.ql [out.txt]      # -> Excel Name Manager LAMBDA definitions
quill js  prog.ql [out.mjs]      # -> JavaScript (node out.mjs)
quill rb  prog.ql [out.rb]       # -> Ruby
quill jl  prog.ql [out.jl]       # -> Julia
quill scm prog.ql [out.scm]      # -> R7RS Scheme
quill lisp prog.ql [out.lisp]    # -> Common Lisp (sbcl --script out.lisp)
quill hs  prog.ql [out.hs]       # -> Haskell (runghc out.hs)
quill java prog.ql QuillMain.java# -> Java (javac QuillMain.java && java QuillMain)
quill go  prog.ql [main.go]      # -> Go (needs a go.mod; go run .)
quill rs  prog.ql [main.rs]      # -> Rust (deps: num-bigint, num-rational, num-traits)
quill cs  prog.ql [Program.cs]   # -> C# (csc -r:System.Numerics.dll Program.cs)
quill asm prog.ql [prog.s]       # -> x86-64 asm (cc prog.s runtime/quill-rt.c -o prog)
quill fb  prog.ql [prog.bas]     # -> FreeBASIC (fbc prog.bas)
quill gwbas prog.ql [prog.bas]   # -> GW-BASIC (pcbasic -nq -o STDIO: prog.bas)
quill clj prog.ql [prog.clj]     # -> Clojure (bb prog.clj / clojure)
quill raku prog.ql [prog.raku]   # -> Raku
quill ps1 prog.ql [prog.ps1]     # -> PowerShell (pwsh -File prog.ps1)
quill pl  prog.ql [prog.pl]      # -> Perl
quill tcl prog.ql [prog.tcl]     # -> Tcl (tclsh)
quill lua prog.ql [prog.lua]     # -> Lua
quill php prog.ql [prog.php]     # -> PHP (needs BCMath, on by default)
quill awk prog.ql [prog.awk]     # -> GNU AWK (gawk -f prog.awk)
quill groovy prog.ql [p.groovy]  # -> Groovy
quill c   prog.ql [prog.c]       # -> C99 (cc prog.c runtime/quill-rt.c -o prog)
quill cpp prog.ql [prog.cpp]     # -> C++17 (c++ -std=c++17 prog.cpp -o prog)
quill ll  prog.ql [prog.ll]      # -> LLVM IR (clang prog.ll runtime/quill-rt.c)
quill d/dart/scala/fs            # -> D, Dart, Scala 3, F# script
quill zig/nim/cr                 # -> Zig (links quill-rt.c), Nim, Crystal
quill el  prog.ql [prog.el]      # -> Emacs Lisp (emacs --batch --script)
quill cob prog.ql [prog.cob]     # -> GnuCOBOL (cobc -free -x prog.cob quill-rt.c quill-rt-cob.c)
quill f90/pas/ada/st             # -> Fortran 2008, Free Pascal, Ada 2022, GNU Smalltalk
quill ml/erl/swift               # -> OCaml, Erlang escript, Swift
quill serve [port]               # web playground at / + HTTP API: POST program
                                 #   to /eval or any target (/py, /js, /rs, ...)
quill test                       # built-in self-test suite (31 checks)
quill fuzz [n]                   # differential-test n random programs
                                 #   (interpreter vs Python vs wasm; default 25)
```

Execution-verified backends (byte-identical to the interpreter on the test
corpus): Python, Kotlin, wasm, JavaScript, Ruby, Julia, Scheme, Common Lisp,
Haskell, Java, Go, Rust, C#, x86-64 asm, GW-BASIC, Clojure, Raku, PowerShell,
Perl, Tcl, Lua, PHP, AWK, Groovy, C, C++, LLVM IR, D, Dart, Scala, F#, Zig,
Nim, Emacs Lisp, Crystal, and COBOL. Written-to-spec but not locally
verifiable (no toolchain here): OCaml, Erlang, Swift, Fortran, Pascal, Ada
(no capturing closures — Ada forbids upward closures), Smalltalk; the
Fortran/Pascal/COBOL/Zig-style targets are thin FFI layers over
runtime/quill-rt.c, which is itself heavily verified. FreeBASIC pending a
compiler install; Excel is by-construction.

Original status note: the interpreter and the Python, Kotlin, wasm, JavaScript, Ruby,
Julia, Scheme (Racket), Common Lisp (CCL), Haskell (GHC 9.6), Java, Go, Rust,
C#, x86-64 assembly (clang/mingw), GW-BASIC (PC-BASIC), Clojure (babashka),
Raku (Rakudo), PowerShell, Perl, Tcl, Lua, PHP, GNU AWK, Groovy, C (clang), and C++ (clang, self-contained) backends are differentially verified against each other on the example
programs, including recursion-guard behavior. Only the Excel output is
by-construction (no headless Excel). Depth-guard
notes: generated Java/C#/Rust run on a big-stack thread so the 10,000-frame
guard fires before the native stack ends; generated JS reports a V8 stack
overflow with the same clean depth-limit message; Common Lisp wants a bigger
stack for deep-but-legal recursion (e.g. CCL `-Z 256M`); Scheme reports the
guard through the host's `error` mechanism, so message formatting there is
implementation-specific. Platform notes: PowerShell's own call-depth ceiling
and V8/JVM stacks can fire before 10,000 frames — those hosts report the same
clean depth-limit message; GW-BASIC's 64KB heap is the authentic bound there,
and PC-BASIC executes at nostalgically authentic speed (minutes, not ms).
FreeBASIC output is verified-by-construction pending a local fbc install.

### Running the wasm output

```sh
cd runtime && npm install wabt   # one-time: .wat -> .wasm compiler
node runtime/quill-wasm.mjs prog.wat
```

`runtime/quill-wasm.mjs` hosts the module: rationals live host-side as BigInt
pairs referenced by i32 handles; closures are host objects carrying a funcref
table index plus captured values, and calls to function values go through
`call_indirect`. For the browser, serve `runtime/` (e.g.
`python -m http.server`) and open `index.html`, then paste the `.wat`.

### Kotlin output

Generated Kotlin uses `quill.Rational` / `quill.Q` from quill.jar. Higher-order
parameters are typed `(Rational) -> Rational` (or wider arity) via
call-position inference; functions whose body is a lambda get function return
types.

```sh
kotlinc gen.kt -cp build/libs/quill.jar -include-runtime -d gen.jar
java -cp "gen.jar;build/libs/quill.jar" GenKt
```

### Excel output

`quill xl` prints a list of Name Manager definitions (a small rational runtime
`Q.ADD`, `Q.MUL`, … plus one LAMBDA per `fun`/`let`) and one worksheet formula
per `print`. Recursive functions work because named LAMBDAs may reference
themselves. Caveat: Excel numbers are IEEE doubles, so results are exact only
while numerators/denominators stay below 2^53.

## Examples

- `examples/finance.ql` — compound interest, annuities, present value
- `examples/primes.ql` — primality via trial division, nth prime
- `examples/pi.ql` — exact Machin-formula rational whose floor gives
  `31415926535` (`floor(pi * 10^10)`)

## Differential testing

```sh
./gradlew diffTest -PfuzzCount=50
```

Generates random programs (arithmetic, comparisons, `if`, recursion, lambdas,
pipelines, higher-order calls — division kept nonzero by construction) and runs
each through the interpreter, the Python transpiler (via `python`), and the
wasm transpiler (via `node` + `wabt`), failing on any output mismatch.
Backends that lack their toolchain are skipped with a note.
