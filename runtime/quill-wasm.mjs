// Quill wasm runtime: BigInt-rational host for modules emitted by `quill wasm`.
// Usage: node quill-wasm.mjs <file.wat | file.wasm>
// .wat input needs the `wabt` npm package installed next to this file.

export function makeHost() {
  const H = []; // handle table: {n, d} rationals or {idx, env} closures
  const out = [];
  let consts = [];

  const put = (v) => (H.push(v), H.length - 1);
  const rat = (h) => {
    const v = H[h];
    if (v.n === undefined) throw new Error("expected a number");
    return v;
  };

  function norm(n, d) {
    if (d === 0n) throw new Error("division by zero");
    if (d < 0n) { n = -n; d = -d; }
    let a = n < 0n ? -n : n, b = d;
    while (b) { [a, b] = [b, a % b]; }
    if (a === 0n) return { n: 0n, d: 1n };
    return { n: n / a, d: d / a };
  }

  const mk = (n, d) => put(norm(n, d));
  const boolh = (b) => mk(b ? 1n : 0n, 1n);
  const cmp = (a, b) => { const x = rat(a), y = rat(b); const l = x.n * y.d, r = y.n * x.d; return l < r ? -1 : l > r ? 1 : 0; };

  function floorBig(x) {
    let q = x.n / x.d;
    if (x.n % x.d !== 0n && x.n < 0n) q -= 1n;
    return q;
  }

  function isqrt(v) {
    if (v < 0n) throw new Error("sqrt of negative number");
    if (v < 2n) return v;
    let x = v, y = (x + 1n) / 2n;
    while (y < x) { x = y; y = (x + v / x) / 2n; }
    return x;
  }

  function ipow(base, e) {
    let r = 1n, b = base, n = e;
    while (n > 0n) { if (n & 1n) r *= b; n >>= 1n; if (n > 0n) b *= b; }
    return r;
  }

  const env = {
    lit: (i) => { const [n, d] = consts[i]; return mk(BigInt(n), BigInt(d)); },
    add: (a, b) => { const x = rat(a), y = rat(b); return mk(x.n * y.d + y.n * x.d, x.d * y.d); },
    sub: (a, b) => { const x = rat(a), y = rat(b); return mk(x.n * y.d - y.n * x.d, x.d * y.d); },
    mul: (a, b) => { const x = rat(a), y = rat(b); return mk(x.n * y.n, x.d * y.d); },
    div: (a, b) => { const x = rat(a), y = rat(b); return mk(x.n * y.d, x.d * y.n); },
    neg: (a) => { const x = rat(a); return mk(-x.n, x.d); },
    pow: (a, b) => {
      const x = rat(a), y = rat(b);
      if (y.d !== 1n) throw new Error("exponent must be an integer");
      if (y.n >= 0n) return mk(ipow(x.n, y.n), ipow(x.d, y.n));
      if (x.n === 0n) throw new Error("division by zero");
      return mk(ipow(x.d, -y.n), ipow(x.n, -y.n));
    },
    lt: (a, b) => boolh(cmp(a, b) < 0),
    le: (a, b) => boolh(cmp(a, b) <= 0),
    gt: (a, b) => boolh(cmp(a, b) > 0),
    ge: (a, b) => boolh(cmp(a, b) >= 0),
    eq: (a, b) => boolh(cmp(a, b) === 0),
    ne: (a, b) => boolh(cmp(a, b) !== 0),
    truthy: (a) => (rat(a).n === 0n ? 0 : 1),
    b_floor: (a) => mk(floorBig(rat(a)), 1n),
    b_mod: (a, b) => {
      const x = rat(a), y = rat(b);
      if (y.n === 0n) throw new Error("division by zero");
      const q = floorBig(norm(x.n * y.d, x.d * y.n));
      return mk(x.n * y.d - q * y.n * x.d, x.d * y.d);
    },
    b_div: (a, b) => {
      const x = rat(a), y = rat(b);
      if (y.n === 0n) throw new Error("division by zero");
      return mk(floorBig(norm(x.n * y.d, x.d * y.n)), 1n);
    },
    b_sqrt: (a) => mk(isqrt(floorBig(rat(a))), 1n),
    b_max: (a, b) => (cmp(a, b) >= 0 ? a : b),
    print: (a) => {
      const x = rat(a);
      out.push(x.d === 1n ? x.n.toString() : `${x.n}/${x.d}`);
    },
    depth_trap: () => { throw new Error("recursion depth limit (10000) exceeded"); },
    clo_new: (idx, n) => put({ idx, env: new Array(n).fill(0) }),
    clo_set: (c, i, v) => { H[c].env[i] = v; },
    clo_get: (c, i) => H[c].env[i],
    clo_idx: (c) => H[c].idx,
  };

  return {
    env,
    out,
    setConsts: (c) => { consts = c; },
  };
}

/** Instantiate a compiled wasm binary and run main; returns output lines. */
export async function runWasm(bytes) {
  const host = makeHost();
  const { instance } = await WebAssembly.instantiate(bytes, { env: host.env });
  const mem = new Uint8Array(instance.exports.memory.buffer);
  const len = instance.exports.const_len.value;
  const json = new TextDecoder().decode(mem.slice(0, len));
  host.setConsts(JSON.parse(json));
  instance.exports.main();
  return host.out;
}

export async function watToWasm(watSource) {
  const wabt = await (await import("wabt")).default();
  const mod = wabt.parseWat("module.wat", watSource);
  const { buffer } = mod.toBinary({});
  return buffer;
}

// CLI entry point (Node only; the browser imports makeHost/runWasm instead).
const isMain = typeof process !== "undefined" && process.argv?.[1] &&
  import.meta.url === (await import("node:url")).pathToFileURL(process.argv[1]).href;
if (isMain) {
  const fs = await import("node:fs");
  const file = process.argv[2];
  if (!file) {
    console.error("usage: node quill-wasm.mjs <file.wat|file.wasm>");
    process.exit(2);
  }
  try {
    const bytes = file.endsWith(".wat")
      ? await watToWasm(fs.readFileSync(file, "utf8"))
      : fs.readFileSync(file);
    const lines = await runWasm(bytes);
    for (const l of lines) console.log(l);
  } catch (e) {
    console.error("error: " + e.message);
    process.exit(1);
  }
}
