// The changes nx2android makes in the translator's SPIR-V before a shader goes into shaders.dmsv, ported from its Python tools (nxnative, MIT licence):
// spv_intlocals.py (ours), spv_half.py, spv_precise.py. The new ids are handed out in the same order as there, so the result is the same byte for byte:
// the recipe's SHA-256 of every shader proves it.
using System;
using System.Collections.Generic;
using System.Linq;
using System.Runtime.InteropServices;

static class Passes
{
    static int Op(uint[] i) => (int)(i[0] & 0xffff);
    static uint[] Ins(int op, params uint[] a) { var r = new uint[a.Length + 1]; r[0] = (uint)(a.Length + 1) << 16 | (uint)op; a.CopyTo(r, 1); return r; }
    static uint[] InsTail(int op, uint[] from, int start, params uint[] first) => Ins(op, first.Concat(from.Skip(start)).ToArray());

    static List<uint[]> Decode(uint[] w)
    {
        if (w.Length < 5 || w[0] != 0x07230203) throw new InvalidOperationException("not a SPIR-V module");
        var code = new List<uint[]>(w.Length / 4);
        for (int at = 5; at < w.Length;) { int n = (int)(w[at] >> 16); if (n == 0 || at + n > w.Length) throw new InvalidOperationException("bad SPIR-V instruction"); code.Add(w.AsSpan(at, n).ToArray()); at += n; }
        return code;
    }
    static bool IsGlsl(uint[] i) => MemoryMarshal.AsBytes(i.AsSpan(2)).StartsWith("GLSL.std.450\0"u8);

    sealed class Module
    {
        public readonly uint[] Header; public readonly List<uint[]> Code; public uint Next; public readonly List<uint[]> Declarations = new();
        readonly List<uint> _order = new(); public readonly Dictionary<uint, uint[]> Types = new(); readonly Dictionary<(uint, uint), uint> _consts = new();
        public readonly uint Uint, Bool;
        public Module(uint[] w, List<uint[]> code)
        {
            Header = w.AsSpan(0, 5).ToArray(); Code = code; Next = Header[3];
            foreach (var i in code)
            {
                int op = Op(i);
                if (op >= 19 && op <= 39) { if (Types.TryAdd(i[1], i)) _order.Add(i[1]); else Types[i[1]] = i; }
                else if (op == 43 && i.Length == 4) _consts.TryAdd((i[1], i[3]), i[2]);
            }
            Uint = Ty(21, 32, 0); Bool = Ty(20);
        }
        public uint Ident() => Next++;
        public uint Ty(int op, params uint[] a)
        {
            foreach (uint k in _order) { var v = Types[k]; if (Op(v) == op && v.AsSpan(2).SequenceEqual(a)) return k; }
            uint key = Ident(); var n = InsTail(op, a, 0, key); Types[key] = n; _order.Add(key); Declarations.Add(n); return key;
        }
        public uint Const(uint value)
        {
            if (_consts.TryGetValue((Uint, value), out uint k)) return k;
            k = Ident(); Declarations.Add(Ins(43, Uint, k, value)); _consts[(Uint, value)] = k; return k;
        }
        public uint Value(List<uint[]> body, int op, uint ty, params uint[] a) { uint k = Ident(); body.Add(InsTail(op, a, 0, ty, k)); return k; }
        // the module's words: the declarations in front of the first function, then what follows
        public uint[] Words(IEnumerable<uint[]> body, IEnumerable<uint[]> after = null)
        {
            var l = new List<uint>(1 << 14); l.AddRange(Header); l[3] = Next; bool declared = false;
            foreach (var i in body) { if (!declared && Op(i) == 54) { foreach (var d in Declarations) l.AddRange(d); declared = true; } l.AddRange(i); }
            if (after != null) foreach (var i in after) l.AddRange(i);
            return l.ToArray();
        }
    }

    // The operands that can carry a whole pointer (spv_module.py pointer_operands)
    static IEnumerable<uint> Pointers(uint[] x)
    {
        int op = Op(x);
        IEnumerable<uint> S(int a, int b) => x.Skip(a).Take(b - a);
        return op switch
        {
            61 or 83 or 124 or 65 or 66 or 67 or 70 => S(3, 4), 62 or 63 or 64 => S(1, 3), 401 or 402 or 403 => S(3, 5), 57 => S(4, int.MaxValue), 59 => S(4, 5), 169 => S(4, 6),
            245 => x.Skip(3).Where((_, n) => n % 2 == 0), 254 => S(1, 2), 12 => S(5, int.MaxValue), _ => Array.Empty<uint>(),
        };
    }

    static uint[] IntLocals(uint[] w)
    {
        const int Variable = 59, Load = 61, Store = 62, Bitcast = 124;
        var m = new Module(w, Decode(w)); var code = m.Code;
        HashSet<uint> T(Func<uint[], bool> f) => m.Types.Where(t => f(t.Value)).Select(t => t.Key).ToHashSet();
        var floats = T(t => Op(t) == 22 && t[2] == 32); var ints = T(t => Op(t) == 21 && t[2] == 32); var localFloats = T(t => Op(t) == 32 && t[2] == 7 && floats.Contains(t[3]));
        var type = new Dictionary<uint, uint>(); var variables = new HashSet<uint>();
        foreach (var i in code) { int op = Op(i); if (op == Load || op == Bitcast || op >= 126 && op <= 205) type[i[2]] = i[1]; else if (op == Variable && localFloats.Contains(i[1]) && i.Length == 4) variables.Add(i[2]); }
        var casts = new Dictionary<uint, uint>(); var loads = new Dictionary<uint, uint>();
        foreach (var i in code)
        {
            if (Op(i) == Bitcast && floats.Contains(i[1]) && type.TryGetValue(i[3], out uint t) && ints.Contains(t)) casts[i[2]] = i[3];
            else if (Op(i) == Load && variables.Contains(i[3])) loads[i[2]] = i[3];
        }
        var chosen = new HashSet<uint>(); var toInt = new HashSet<uint>();
        foreach (var i in code)
        {
            if (Op(i) == Store && variables.Contains(i[1]) && casts.ContainsKey(i[2])) chosen.Add(i[1]);
            else if (Op(i) == Bitcast && ints.Contains(i[1]) && loads.TryGetValue(i[3], out uint v)) toInt.Add(v);
        }
        chosen.IntersectWith(toInt);
        foreach (var i in code) if (Op(i) is not (Load or Store or Variable)) chosen.ExceptWith(Pointers(i));
        if (chosen.Count == 0) return w;
        uint u = m.Uint, pointer = m.Ty(32, 7, u); var body = new List<uint[]>(code.Count + 64); var raw = new Dictionary<uint, uint>();
        foreach (var i in code)
        {
            int op = Op(i);
            if (op == Variable && chosen.Contains(i[2])) body.Add(InsTail(Variable, i, 2, pointer));
            else if (op == Store && chosen.Contains(i[1]))
            {
                uint source = casts.TryGetValue(i[2], out uint c) ? c : i[2];
                if (!type.TryGetValue(source, out uint st) || st != u) source = m.Value(body, Bitcast, u, source);
                body.Add(InsTail(Store, i, 3, i[1], source));
            }
            else if (op == Load && chosen.Contains(i[3])) { uint r = raw[i[2]] = m.Ident(); body.Add(InsTail(Load, i, 3, u, r)); body.Add(Ins(Bitcast, i[1], i[2], r)); }
            else if (op == Bitcast && raw.TryGetValue(i[3], out uint r)) body.Add(Ins(i[1] == u ? 83 : Bitcast, i[1], i[2], r));
            else body.Add(i);
        }
        return m.Words(body);
    }

    static uint[] Half(uint[] w)
    {
        var code = Decode(w); var glsl = code.Where(x => Op(x) == 11 && IsGlsl(x)).Select(x => x[1]).ToHashSet();
        var packs = code.Where(x => Op(x) == 12 && glsl.Contains(x[3]) && x[4] == 58).Select(x => x[2]).ToHashSet(); if (packs.Count == 0) return w;
        var m = new Module(w, code); uint fp32 = m.Ty(22, 32), pair = m.Ty(23, fp32, 2), fn = m.Ident(), signature = m.Ty(33, m.Uint, pair);
        var body = new List<uint[]> { Ins(54, m.Uint, fn, 0, signature) }; uint arg = m.Value(body, 55, pair); body.Add(Ins(248, m.Ident()));
        uint O(int k, params uint[] a) => m.Value(body, k, m.Uint, a);
        uint C(uint v) => m.Const(v);
        uint Less(uint a, uint b) { uint c = C(b); return m.Value(body, 176, m.Bool, a, c); }
        uint Choose(uint c, uint a, uint b) => O(169, c, a, b);
        uint Component(uint n)
        {
            uint value = m.Value(body, 81, fp32, arg, n), bits = O(124, value), sign = O(199, O(194, bits, C(16)), C(0x8000)), magnitude = O(199, bits, C(0x7fffffff));
            uint exponent = O(194, magnitude, C(23)), mantissa = O(199, magnitude, C(0x7fffff)), odd = O(199, O(194, magnitude, C(13)), C(1)), rounded = O(128, magnitude, O(128, C(0xfff), odd));
            uint normal = O(130, O(194, rounded, C(13)), C(112 << 10)), small = Less(magnitude, 0x38800000);
            uint bounded = Choose(Less(exponent, 102), C(102), exponent); bounded = Choose(small, bounded, C(112));
            uint shift = O(130, C(126), bounded), significand = O(197, mantissa, C(0x800000)); odd = O(199, O(194, significand, shift), C(1));
            uint midpoint = O(196, C(1), O(130, shift, C(1))), bias = O(128, O(130, midpoint, C(1)), odd), subnormal = O(194, O(128, significand, bias), shift);
            subnormal = Choose(Less(magnitude, 0x33000000), C(0), subnormal); uint result = Choose(small, subnormal, normal);
            result = Choose(Less(magnitude, 0x477ff000), result, C(0x7c00)); uint inf = C(0x7f800000), nan = m.Value(body, 172, m.Bool, magnitude, inf);
            return Choose(nan, C(0x7e00), O(197, result, sign));
        }
        uint lo = Component(0), hi = Component(1), packed = O(197, lo, O(196, hi, C(16))); body.Add(Ins(254, packed)); body.Add(Ins(56));
        return m.Words(code.Select(x => Op(x) == 12 && packs.Contains(x[2]) ? Ins(57, x[1], x[2], fn, x[5]) : x), body);
    }

    static uint[] Precise(uint[] w)
    {
        var code = Decode(w); var glsl = code.Where(x => Op(x) == 11 && IsGlsl(x)).Select(x => x[1]).ToHashSet();
        bool Affected(uint[] i) => Op(i) == 12 && glsl.Contains(i[3]) && i[4] is 37 or 40 or 43 && Op(i) == 12 && glsl.Contains(i[3]);
        if (!code.Any(Affected)) return w;
        var m = new Module(w, code); var numbers = new HashSet<uint>();
        foreach (var i in code)
        {
            int op = Op(i);
            if (op == 46 || op == 44 && i.Skip(3).All(numbers.Contains)) numbers.Add(i[2]);
            else if (op == 43 && Op(m.Types[i[1]]) == 22)
            {
                bool nan = m.Types[i[1]][2] switch { 16 => Half16NaN(i[3]), 32 => float.IsNaN(BitConverter.UInt32BitsToSingle(i[3])), 64 => double.IsNaN(BitConverter.UInt64BitsToDouble(i[3] | (ulong)i[4] << 32)), _ => throw new InvalidOperationException("float width") };
                if (!nan) numbers.Add(i[2]);
            }
        }
        var body = new List<uint[]>(code.Count + 256);
        foreach (var i in code)
        {
            if (!Affected(i)) { body.Add(i); continue; }
            uint ty = i[1], result = i[2], lib = i[3], operation = i[4], a = i[5], b = i[6]; var shape = m.Types[ty]; uint condition = Op(shape) == 23 ? m.Ty(23, m.Bool, shape[3]) : m.Bool;
            uint OrNumeric(uint value, uint fallback) { if (numbers.Contains(value)) return value; uint nan = m.Value(body, 156, condition, value); return m.Value(body, 169, ty, nan, fallback, value); }
            void Numeric(uint op, uint dst, uint l, uint r) { uint x = OrNumeric(l, r), y = OrNumeric(r, l); body.Add(Ins(12, ty, dst, lib, op, x, y)); }
            if (operation == 43 && numbers.Contains(b) && numbers.Contains(i[7])) body.Add(Ins(12, ty, result, lib, 81, OrNumeric(a, b), b, i[7]));
            else if (operation == 43) { uint bounded = m.Ident(); Numeric(80, bounded, a, b); Numeric(79, result, bounded, i[7]); }
            else Numeric(operation == 37 ? 79u : 80u, result, a, b);
        }
        return m.Words(body);
    }
    static bool Half16NaN(uint v) => (v & 0x7c00) == 0x7c00 && (v & 0x3ff) != 0;

    static void NoSampleOffsets(uint[] w)   // spv_texture_offsets.py: no shader of this game needs it, so it is not ported. The recipe's hash would catch one anyway
    {
        for (int i = 5; i < w.Length; i += (int)(w[i] >> 16))
        {
            int op = (int)(w[i] & 0xffff), at = op is 89 or 90 or 93 or 94 ? 6 : 5;
            if (op >= 87 && op <= 94 && w[i] >> 16 > at && (w[i + at] & 0x10) != 0) throw new InvalidOperationException("a sample offset pass is needed");
        }
    }

    public static byte[] Run(byte[] spv, bool vertex)
    {
        uint[] w = MemoryMarshal.Cast<byte, uint>(spv).ToArray(); if (vertex) w = IntLocals(w);
        NoSampleOffsets(w); return MemoryMarshal.AsBytes(Precise(Half(w)).AsSpan()).ToArray();
    }
}
