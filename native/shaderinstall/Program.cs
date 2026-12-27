// Builds shaders.dmsv on the phone from the player's own game files and the recipe tools/make_recipes.py made:
//   shaderinstall <shaders.rcp> <game folder> <out file> [threads]
// Prints "progress <done> <total>" lines, then "done", or "error <reason>" and exit code 1.
// Every shader is checked against the one that was tested on the PC. From latsoP Redux (4wu4), changed for Unity's shader files.
using System;
using System.Collections.Generic;
using System.IO;
using System.IO.Compression;
using System.Text;
using System.Text.Json.Nodes;
using System.Threading;
using Ryujinx.Graphics.Shader.Translation;

static partial class SwshXlate
{
    public static byte[] Translate(JsonObject job, byte[] code)   // as dmsh_xlate's Main does for one job
    {
        var acc = new Accessor(code, job);
        var flags = (string)job["stage"] == "cs" ? TranslationFlags.Compute : 0;
        if (job["constant_buffer_address"] is JsonNode ca && (bool)ca) flags |= TranslationFlags.OptimizeConstantBufferAddress;
        Ryujinx.Graphics.Shader.ShaderProgram Go(Accessor a) => Translator.CreateContext(0, a, new TranslationOptions(TargetLanguage.Spirv, TargetApi.Vulkan, flags)).Translate(false);
        var p = Go(acc); Dictionary<int, Ryujinx.Graphics.Shader.SamplerType> types = null;
        if (acc.ImageQueryGuessed && (types = Accessor.ImageTypesOf(p)).Count > 0) p = Go(new Accessor(code, job, types));
        if (UsesFloat64(p.BinaryCode)) { job["softfloat64"] = true; p = Go(new Accessor(code, job, types)); }
        return p.BinaryCode;
    }
}

static class Installer
{
    sealed class Item { public ulong Key; public byte Stage; public int Src, Ctl, CtlLen, Code, CodeLen, Opt, Head, Size, Consts; public byte[] Sha; public uint SpvAt, ReflAt, ReflLen; }
    sealed class Source { public int File, Stored, Raw, Kind, Left; public long At; public byte[] Data; }

    static int Main(string[] a)
    {
        try { Run(a[0], a[1], a[2], a.Length > 3 ? int.Parse(a[3]) : Math.Max(2, Environment.ProcessorCount - 1)); Console.WriteLine("done"); return 0; }
        catch (Exception e) { Console.WriteLine("error " + e.Message.Split('\n')[0]); return 1; }
    }

    static void Run(string recipe, string game, string output, int threads)
    {
        var ms = new MemoryStream(); using (var z = new GZipStream(File.OpenRead(recipe), CompressionMode.Decompress)) z.CopyTo(ms);
        var r = new BinaryReader(new MemoryStream(ms.GetBuffer(), 0, (int)ms.Length)); byte[] Blob() => r.ReadBytes(r.ReadInt32());
        if (Encoding.ASCII.GetString(r.ReadBytes(4)) != "SGR1") throw new Exception("unknown shader recipe");
        var files = new Microsoft.Win32.SafeHandles.SafeFileHandle[r.ReadInt32()]; var src = new Source[r.ReadInt32()]; var opts = new byte[r.ReadInt32()][]; var heads = new byte[r.ReadInt32()][]; var items = new Item[r.ReadInt32()];
        for (int i = 0; i < files.Length; i++) files[i] = File.OpenHandle(Path.Combine(game, Encoding.UTF8.GetString(Blob())));
        for (int i = 0; i < src.Length; i++) src[i] = new Source { File = r.ReadInt32(), At = r.ReadInt64(), Stored = r.ReadInt32(), Raw = r.ReadInt32(), Kind = r.ReadInt32() };
        for (int i = 0; i < opts.Length; i++) opts[i] = Blob();
        for (int i = 0; i < heads.Length; i++) heads[i] = Blob();
        for (int i = 0; i < items.Length; i++)
        {
            var t = items[i] = new Item { Key = r.ReadUInt64(), Stage = r.ReadByte(), Src = r.ReadInt32(), Ctl = r.ReadInt32(), CtlLen = r.ReadInt32(), Code = r.ReadInt32(), CodeLen = r.ReadInt32(), Opt = r.ReadUInt16(), Head = r.ReadInt32(), Size = r.ReadInt32(), Consts = r.ReadInt32(), Sha = r.ReadBytes(16) };
            src[t.Src].Left++;
        }
        var work = (Item[])items.Clone(); Array.Sort(work, (x, y) => x.Src != y.Src ? x.Src.CompareTo(y.Src) : x.Ctl.CompareTo(y.Ctl));   // one piece of the game files after the other
        using var o = new FileStream(output, FileMode.Create, FileAccess.Write, FileShare.None, 1 << 20);
        o.Write(new byte[12 + 32 * items.Length]); int next = -1, done = 0; Exception failed = null; var gate = new object(); long told = 0;
        void Work()
        {
            while (failed == null)
            {
                int n = Interlocked.Increment(ref next); if (n >= work.Length) return; var t = work[n];
                try
                {
                    var s = src[t.Src]; byte[] data; lock (s) data = s.Data ??= Load(files[s.File], s);
                    byte[] refl, spv = Build(t, data, opts[t.Opt], heads[t.Head], out refl); lock (s) if (--s.Left == 0) s.Data = null;
                    lock (gate)
                    {
                        t.SpvAt = checked((uint)o.Position); o.Write(spv); t.ReflAt = checked((uint)o.Position); t.ReflLen = (uint)refl.Length; o.Write(refl); done++;
                        long now = Environment.TickCount64; if (now - told > 300 || done == items.Length) { told = now; Console.WriteLine($"progress {done} {items.Length}"); Console.Out.Flush(); }
                    }
                }
                catch (Exception e) { lock (gate) failed ??= new Exception($"shader {t.Key:x16}: {e.Message}"); }
            }
        }
        var pool = new Thread[threads]; for (int i = 0; i < threads; i++) { pool[i] = new Thread(Work, 32 << 20); pool[i].Start(); }   // deep recursion in the translator: big stacks
        foreach (var t in pool) t.Join(); foreach (var f in files) f.Dispose(); if (failed != null) throw failed;
        // the table, sorted by key (dm/android/tools/dmsv.py version 1: SPIR-V stored as it is)
        Array.Sort(items, (x, y) => x.Key.CompareTo(y.Key)); o.Position = 0; var w = new BinaryWriter(o); w.Write("DMSV"u8); w.Write(1); w.Write(items.Length);
        foreach (var t in items) { w.Write(t.Key); w.Write((uint)t.Stage); w.Write(t.SpvAt); w.Write(t.Size); w.Write(t.ReflAt); w.Write(t.ReflLen); w.Write(0); }
        w.Flush(); o.Flush(true);
    }

    static byte[] Load(Microsoft.Win32.SafeHandles.SafeFileHandle f, Source s)
    {
        if (s.At < 0 || s.Stored <= 0 || s.Raw <= 0 || s.Raw > 1 << 30) throw new Exception("damaged recipe");
        var b = new byte[s.Stored]; for (int g = 0; g < b.Length;) { int x = RandomAccess.Read(f, b.AsSpan(g), s.At + g); if (x <= 0) throw new Exception("a game file is too short"); g += x; }
        return s.Kind == 2 ? Lz4(b, s.Raw) : s.Kind == 0 ? b : throw new Exception("unknown packing");
    }

    static byte[] Build(Item t, byte[] data, byte[] opt, byte[] head, out byte[] refl)
    {
        var ctl = data.AsSpan(t.Ctl, t.CtlLen); var all = data.AsSpan(t.Code, t.CodeLen);
        int from = BitConverter.ToInt32(ctl[0x700..]), to = BitConverter.ToInt32(ctl[0x704..]); byte[] c1 = all[from..to].ToArray(); if (c1.Length != t.Consts) throw new Exception("another version of the shader");
        int skip = t.Stage != 5 ? 0x30 : BitConverter.ToUInt32(all) == 0x12345679 ? 0x100 : 0;
        var job = JsonNode.Parse(opt).AsObject(); job["c1"] = Convert.ToHexString(c1);
        byte[] spv = Passes.Run(SwshXlate.Translate(job, all[skip..].ToArray()), false);   // false: the integer input pass is not in the engine these shaders were tested with
        if (spv.Length != t.Size || !Sha256.Hash(spv).AsSpan(0, 16).SequenceEqual(t.Sha)) throw new Exception("came out different from the tested one");
        refl = new byte[head.Length + c1.Length]; head.CopyTo(refl, 0); c1.CopyTo(refl, head.Length); return spv;
    }

    static byte[] Lz4(ReadOnlySpan<byte> s, int size)
    {
        var o = new byte[size]; int i = 0, d = 0;
        while (i < s.Length)
        {
            int token = s[i++], n = token >> 4; if (n == 15) for (int x = 255; x == 255;) n += x = s[i++];
            s.Slice(i, n).CopyTo(o.AsSpan(d)); i += n; d += n; if (i >= s.Length) break;
            int back = s[i] | s[i + 1] << 8; i += 2; n = token & 15; if (n == 15) for (int x = 255; x == 255;) n += x = s[i++];
            n += 4; if (back == 0 || back > d || d + n > size) throw new Exception("damaged shader data"); for (int e = d + n; d < e; d++) o[d] = o[d - back];
        }
        return d == size ? o : throw new Exception("damaged shader data");
    }
}
