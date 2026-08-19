package quill

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

private const val USAGE = """quill — exact-arithmetic pipeline language

usage:
  quill run <file.ql>          run with the tree-walking interpreter
  quill py <file.ql> [out]     transpile to Python (fractions.Fraction)
  quill kt <file.ql> [out]     transpile to Kotlin (compiles against quill.jar)
  quill wasm <file.ql> [out]   transpile to WebAssembly text (.wat)
  quill xl <file.ql> [out]     transpile to Excel LAMBDA definitions
  quill js <file.ql> [out]     transpile to JavaScript (Node, BigInt)
  quill rb <file.ql> [out]     transpile to Ruby (native Rational)
  quill jl <file.ql> [out]     transpile to Julia (Rational{BigInt})
  quill scm <file.ql> [out]    transpile to Scheme (R7RS exact rationals)
  quill lisp <file.ql> [out]   transpile to Common Lisp (native rationals)
  quill hs <file.ql> [out]     transpile to Haskell (Data.Ratio)
  quill java <file.ql> [out]   transpile to Java (save as QuillMain.java)
  quill go <file.ql> [out]     transpile to Go (math/big.Rat)
  quill rs <file.ql> [out]     transpile to Rust (num-rational)
  quill cs <file.ql> [out]     transpile to C# (System.Numerics)
  quill asm <file.ql> [out]    transpile to x86-64 assembly (link with runtime/quill-rt.c)
  quill fb <file.ql> [out]     transpile to FreeBASIC (string bignums)
  quill gwbas <file.ql> [out]  transpile to line-numbered GW-BASIC
  quill clj/raku/ps1/pl/tcl    transpile to Clojure/Raku/PowerShell/Perl/Tcl
  quill lua/php/awk/groovy     transpile to Lua/PHP/GNU AWK/Groovy
  quill c <file.ql> [out]      transpile to C99 (link with runtime/quill-rt.c)
  quill cpp <file.ql> [out]    transpile to self-contained C++17
  quill serve [port]           web playground + HTTP API (default port 8080)
  quill test                   run the built-in self-test suite
  quill repl                   interactive REPL
  quill fuzz [n]               differential-test n random programs (interpreter/Python/wasm)
"""

fun main(args: Array<String>) {
    // Deep (but guarded) Quill recursion needs more JVM stack than the default.
    var exit = 0
    val t = Thread(null, { exit = realMain(args) }, "quill-main", 512L * 1024 * 1024)
    t.start()
    t.join()
    if (exit != 0) exitProcess(exit)
}

private fun realMain(args: Array<String>): Int {
    try {
        when (args.getOrNull(0)) {
            "run" -> cmdRun(argFile(args))
            "py" -> emit(args, "py") { PyGen.transpile(it) }
            "kt" -> emit(args, "kt") { KtGen.transpile(it) }
            "wasm" -> emit(args, "wat") { WatGen.transpile(it) }
            "xl" -> emit(args, "xl.txt") { XlGen.transpile(it) }
            "js" -> emit(args, "mjs") { JsGen.transpile(it) }
            "rb" -> emit(args, "rb") { RbGen.transpile(it) }
            "jl" -> emit(args, "jl") { JlGen.transpile(it) }
            "scm" -> emit(args, "scm") { ScmGen.transpile(it) }
            "lisp" -> emit(args, "lisp") { ClGen.transpile(it) }
            "hs" -> emit(args, "hs") { HsGen.transpile(it) }
            "java" -> emit(args, "java") { JavaGen.transpile(it) }
            "go" -> emit(args, "go") { GoGen.transpile(it) }
            "rs" -> emit(args, "rs") { RsGen.transpile(it) }
            "cs" -> emit(args, "cs") { CsGen.transpile(it) }
            "asm" -> emit(args, "s") { AsmGen.transpile(it) }
            "fb" -> emit(args, "bas") { FbGen.transpile(it) }
            "gwbas" -> emit(args, "bas") { GwGen.transpile(it) }
            "clj" -> emit(args, "clj") { CljGen.transpile(it) }
            "raku" -> emit(args, "raku") { RakuGen.transpile(it) }
            "ps1" -> emit(args, "ps1") { PsGen.transpile(it) }
            "pl" -> emit(args, "pl") { PlGen.transpile(it) }
            "tcl" -> emit(args, "tcl") { TclGen.transpile(it) }
            "lua" -> emit(args, "lua") { LuaGen.transpile(it) }
            "php" -> emit(args, "php") { PhpGen.transpile(it) }
            "awk" -> emit(args, "awk") { AwkGen.transpile(it) }
            "groovy" -> emit(args, "groovy") { GroovyGen.transpile(it) }
            "c" -> emit(args, "c") { CGen.transpile(it) }
            "cpp" -> emit(args, "cpp") { CppGen.transpile(it) }
            "ll" -> emit(args, "ll") { LlvmGen.transpile(it) }
            "d" -> emit(args, "d") { DGen.transpile(it) }
            "dart" -> emit(args, "dart") { DartGen.transpile(it) }
            "scala" -> emit(args, "scala") { ScalaGen.transpile(it) }
            "fs" -> emit(args, "fsx") { FsGen.transpile(it) }
            "zig" -> emit(args, "zig") { ZigGen.transpile(it) }
            "nim" -> emit(args, "nim") { NimGen.transpile(it) }
            "el" -> emit(args, "el") { ElispGen.transpile(it) }
            "cr" -> emit(args, "cr") { CrystalGen.transpile(it) }
            "ml" -> emit(args, "ml") { OcamlGen.transpile(it) }
            "erl" -> emit(args, "erl") { ErlGen.transpile(it) }
            "swift" -> emit(args, "swift") { SwiftGen.transpile(it) }
            "cob" -> emit(args, "cob") { CobolGen.transpile(it) }
            "f90" -> emit(args, "f90") { FortranGen.transpile(it) }
            "pas" -> emit(args, "pas") { PascalGen.transpile(it) }
            "ada" -> emit(args, "adb") { AdaGen.transpile(it) }
            "st" -> emit(args, "st") { StGen.transpile(it) }
            "serve" -> cmdServe(args.getOrNull(1)?.toIntOrNull() ?: 8080)
            "test" -> cmdTest()
            "repl" -> cmdRepl()
            "fuzz" -> cmdFuzz(args.getOrNull(1)?.toIntOrNull() ?: 25)
            else -> { println(USAGE); return if (args.isEmpty()) 0 else 2 }
        }
    } catch (e: QuillError) {
        System.err.println("error: ${e.message}")
        return 1
    }
    return 0
}

private fun argFile(args: Array<String>): File {
    val path = args.getOrNull(1) ?: throw QuillError("missing input file\n\n$USAGE")
    val f = File(path)
    if (!f.isFile) throw QuillError("no such file: $path")
    return f
}

private fun parseFile(f: File): Program = QuillParser.parseProgram(f.readText())

private fun cmdRun(f: File) {
    Interpreter { println(it) }.run(parseFile(f))
}

private fun emit(args: Array<String>, ext: String, gen: (Program) -> String) {
    val f = argFile(args)
    val out = gen(parseFile(f))
    val target = args.getOrNull(2)
    if (target == null || target == "-") print(out)
    else {
        File(target).writeText(out)
        println("wrote $target")
    }
}

private fun cmdTest() {
    val (_, failed, report) = TestSuite.run()
    print(report)
    if (failed > 0) exitProcess(1)
}

private fun cmdRepl() {
    println("Quill REPL — exact rationals. Statements, or bare expressions to evaluate. Ctrl-D to exit.")
    val interp = Interpreter { println(it) }
    while (true) {
        print("quill> ")
        System.out.flush()
        val line = readLine() ?: break
        if (line.isBlank()) continue
        try {
            when (val parsed = QuillParser.parseReplLine(line)) {
                is Stmt -> interp.exec(parsed, interp.globals)
                is Expr -> println(interp.show(interp.eval(parsed, interp.globals)))
            }
        } catch (e: QuillError) {
            println("error: ${e.message}")
        }
    }
}

private val TARGETS: Map<String, (Program) -> String> = linkedMapOf(
    "py" to PyGen::transpile, "kt" to KtGen::transpile, "wasm" to WatGen::transpile,
    "xl" to XlGen::transpile, "js" to JsGen::transpile, "rb" to RbGen::transpile,
    "jl" to JlGen::transpile, "scm" to ScmGen::transpile, "lisp" to ClGen::transpile,
    "hs" to HsGen::transpile, "java" to JavaGen::transpile, "go" to GoGen::transpile,
    "rs" to RsGen::transpile, "cs" to CsGen::transpile, "asm" to AsmGen::transpile, "fb" to FbGen::transpile, "gwbas" to GwGen::transpile, "clj" to CljGen::transpile, "raku" to RakuGen::transpile, "ps1" to PsGen::transpile, "pl" to PlGen::transpile, "tcl" to TclGen::transpile, "lua" to LuaGen::transpile, "php" to PhpGen::transpile, "awk" to AwkGen::transpile, "groovy" to GroovyGen::transpile, "c" to CGen::transpile, "cpp" to CppGen::transpile, "ll" to LlvmGen::transpile, "d" to DGen::transpile, "dart" to DartGen::transpile, "scala" to ScalaGen::transpile, "fs" to FsGen::transpile, "zig" to ZigGen::transpile, "nim" to NimGen::transpile, "el" to ElispGen::transpile, "cr" to CrystalGen::transpile, "ml" to OcamlGen::transpile, "erl" to ErlGen::transpile, "swift" to SwiftGen::transpile, "cob" to CobolGen::transpile, "f90" to FortranGen::transpile, "pas" to PascalGen::transpile, "ada" to AdaGen::transpile, "st" to StGen::transpile,
)

private val PLAYGROUND_HTML = """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<title>Quill playground</title>
<style>
  :root { color-scheme: light dark; }
  body { font-family: system-ui, sans-serif; max-width: 68rem; margin: 1.5rem auto; padding: 0 1rem; }
  h1 { font-size: 1.3rem; } h1 small { font-weight: normal; opacity: .7; }
  textarea, pre { width: 100%; box-sizing: border-box; font-family: ui-monospace, Consolas, monospace; font-size: 13px; }
  textarea { height: 16rem; }
  pre { background: rgba(127,127,127,.12); padding: 1rem; min-height: 4rem; white-space: pre-wrap; overflow-x: auto; }
  .bar { display: flex; gap: .6rem; align-items: center; margin: .6rem 0; flex-wrap: wrap; }
  button { padding: .4rem 1.4rem; font-size: 1rem; }
  select { padding: .3rem; font-size: .95rem; }
</style>
</head>
<body>
<h1>Quill <small>— exact-arithmetic pipeline language</small></h1>
<textarea id="src" spellcheck="false"># every number is an exact rational
print 0.1 + 0.2
fun compound(p, r, n) = p * (1 + r)^n
print compound(1000, 5/100, 3)
fun fact(n) = if n <= 1 then 1 else n * fact(n - 1)
print fact(30)
print 5 |> \x -> x * x |> \x -> x + 1
</textarea>
<div class="bar">
  <button id="go">Run</button>
  <select id="target">
    <option value="eval">interpret (run)</option>
    <option value="py">Python</option><option value="kt">Kotlin</option>
    <option value="wasm">WebAssembly (.wat)</option><option value="xl">Excel LAMBDA</option>
    <option value="js">JavaScript</option><option value="rb">Ruby</option>
    <option value="jl">Julia</option><option value="scm">Scheme</option>
    <option value="lisp">Common Lisp</option><option value="hs">Haskell</option>
    <option value="java">Java</option><option value="go">Go</option>
    <option value="rs">Rust</option><option value="cs">C#</option><option value="asm">x86-64 asm</option>
  </select>
  <span id="status"></span>
</div>
<pre id="out"></pre>
<script>
  const go = document.getElementById("go");
  const run = async () => {
    const t = document.getElementById("target").value;
    const out = document.getElementById("out");
    document.getElementById("status").textContent = "…";
    try {
      const r = await fetch("/" + t, { method: "POST", body: document.getElementById("src").value });
      out.textContent = await r.text();
    } catch (e) {
      out.textContent = "request failed: " + e;
    }
    document.getElementById("status").textContent = "";
  };
  go.onclick = run;
  document.addEventListener("keydown", (e) => {
    if ((e.ctrlKey || e.metaKey) && e.key === "Enter") run();
  });
</script>
</body>
</html>
"""

private fun cmdServe(port: Int) {
    val server = HttpServer.create(InetSocketAddress(port), 0)
    fun handle(path: String, f: (String) -> String) {
        server.createContext(path) { ex ->
            val response = try {
                if (ex.requestMethod != "POST") "error: POST a Quill program body\n"
                else f(ex.requestBody.readBytes().decodeToString())
            } catch (e: Exception) {
                "error: ${e.message}\n"
            }
            val bytes = response.toByteArray()
            ex.responseHeaders.add("Content-Type", "text/plain; charset=utf-8")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
    }
    handle("/eval") { src -> runToString(src) + "\n" }
    for ((path, gen) in TARGETS) {
        handle("/$path") { src -> gen(QuillParser.parseProgram(src)) }
    }
    // Playground UI.
    server.createContext("/") { ex ->
        val bytes = if (ex.requestURI.path == "/") PLAYGROUND_HTML.toByteArray()
        else "not found\n".toByteArray()
        ex.responseHeaders.add("Content-Type", if (ex.requestURI.path == "/") "text/html; charset=utf-8" else "text/plain")
        ex.sendResponseHeaders(if (ex.requestURI.path == "/") 200 else 404, bytes.size.toLong())
        ex.responseBody.use { it.write(bytes) }
    }
    server.start()
    println("quill serve listening on http://localhost:$port")
    println("  playground:  http://localhost:$port/")
    println("  api:         POST /eval, /${TARGETS.keys.joinToString(", /")}")
}

// ---------------------------------------------------------------------------
// Differential fuzzing: interpreter vs Python vs wasm.

private fun which(cmd: String): Boolean = try {
    ProcessBuilder(if (System.getProperty("os.name").lowercase().contains("win")) listOf("where", cmd) else listOf("which", cmd))
        .redirectErrorStream(true).start().let { it.waitFor(5, TimeUnit.SECONDS) && it.exitValue() == 0 }
} catch (e: Exception) { false }

private fun runProc(cmd: List<String>, dir: File): Pair<Int, String> {
    val p = ProcessBuilder(cmd).directory(dir).redirectErrorStream(false).start()
    val out = p.inputStream.bufferedReader().readText()
    val err = p.errorStream.bufferedReader().readText()
    if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); return -1 to "timeout" }
    return p.exitValue() to if (p.exitValue() == 0) out.trimEnd('\n', '\r') else "exit ${p.exitValue()}: $err"
}

private fun cmdFuzz(n: Int) {
    val tmp = File(System.getProperty("java.io.tmpdir"), "quill-fuzz").apply { mkdirs() }
    val havePython = which("python")
    val nodeRuntime = File("runtime/quill-wasm.mjs")
    var haveWasm = which("node") && nodeRuntime.isFile
    if (haveWasm) {
        // wabt (wat parser) must be installed next to the runtime
        haveWasm = File("runtime/node_modules/wabt").isDirectory
        if (!haveWasm) println("note: wasm backend skipped (run `npm install wabt` inside runtime/)")
    }
    if (!havePython) println("note: python not found; Python backend skipped")
    var fails = 0
    for (i in 0 until n) {
        val src = Fuzzer(1000L + i).program()
        val expected = try { runToString(src) } catch (e: Exception) { "interp error: ${e.message}" }
        var verdict = "ok"
        if (havePython && verdict == "ok") {
            val py = File(tmp, "fuzz$i.py").apply { writeText(PyGen.transpile(QuillParser.parseProgram(src))) }
            val (code, out) = runProc(listOf("python", py.absolutePath), tmp)
            val norm = out.replace("\r\n", "\n")
            if (code != 0 || norm != expected) verdict = "PY MISMATCH\n--- interp ---\n$expected\n--- python ---\n$norm"
        }
        if (which("node") && verdict == "ok") {
            val js = File(tmp, "fuzz$i.mjs").apply { writeText(JsGen.transpile(QuillParser.parseProgram(src))) }
            val (code, out) = runProc(listOf("node", js.absolutePath), tmp)
            val norm = out.replace("\r\n", "\n")
            if (code != 0 || norm != expected) verdict = "JS MISMATCH\n--- interp ---\n$expected\n--- js ---\n$norm"
        }
        if (haveWasm && verdict == "ok") {
            val wat = File(tmp, "fuzz$i.wat").apply { writeText(WatGen.transpile(QuillParser.parseProgram(src))) }
            val (code, out) = runProc(listOf("node", nodeRuntime.absolutePath, wat.absolutePath), File("runtime"))
            val norm = out.replace("\r\n", "\n")
            if (code != 0 || norm != expected) verdict = "WASM MISMATCH\n--- interp ---\n$expected\n--- wasm ---\n$norm"
        }
        if (verdict == "ok") println("fuzz $i: ok") else {
            fails++
            println("fuzz $i: $verdict\n--- program ---\n$src")
        }
    }
    println(if (fails == 0) "differential test: all $n programs agree" else "differential test: $fails/$n mismatches")
    if (fails > 0) exitProcess(1)
}
