package xyz.signalis.meow;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.security.GeneralSecurityException;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;

/** Reads the program of a base NSP and its update with the player's own keys. From latsoP Redux and DivaMix+ (4wu4). Nothing is kept but what the callers write. */
final class Nca {
    static final class BadGame extends IOException { BadGame(String why) { super(why); } }
    static final class Entry { final long at, size; Entry(long at, long size) { this.at = at; this.size = size; } }

    private static void need(boolean ok) throws IOException { if (!ok) throw new BadGame("These NSP files could not be read. Check that they are complete and that prod.keys fits them."); }
    static ByteBuffer little(byte[] b) { return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN); }
    static byte[] read(FileChannel f, long at, int n) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(n);
        while (b.hasRemaining()) if (f.read(b, at + b.position()) <= 0) throw new BadGame("An NSP file ends too early. Copy it to the phone again.");
        return b.array();
    }
    private static byte[] unhex(String s) {
        byte[] r = new byte[s.length() / 2];
        for (int i = 0; i < r.length; i++) r[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return r;
    }
    static String hex(byte[] b, int at, int n) {
        StringBuilder s = new StringBuilder();
        for (int i = at; i < at + n; i++) s.append(Character.forDigit(b[i] >> 4 & 15, 16)).append(Character.forDigit(b[i] & 15, 16));
        return s.toString();
    }
    private static byte[] key(Properties keys, String name, int n) throws IOException {
        String s = keys.getProperty(name, "").trim();
        if (!s.matches("[0-9a-fA-F]{" + 2 * n + "}")) throw new BadGame("prod.keys has no " + name + ". Make a new prod.keys file from your Switch.");
        return unhex(s);
    }
    static Properties keys(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[8192];
        for (int n; (n = in.read(b)) != -1;) { if (o.size() > 2 << 20) throw new BadGame("That file is too big to be prod.keys."); o.write(b, 0, n); }
        Properties p = new Properties();
        try { p.load(new ByteArrayInputStream(o.toByteArray())); } catch (IllegalArgumentException e) { throw new BadGame("That file is not a prod.keys file."); }
        return p;
    }
    private static Cipher ecb(byte[] key, int mode) throws GeneralSecurityException { Cipher c = Cipher.getInstance("AES/ECB/NoPadding"); c.init(mode, new SecretKeySpec(key, "AES")); return c; }

    /** A PFS0 file list: name to place, counted from the start of the list. */
    static Map<String, Entry> list(byte[] b, long whole) throws IOException {
        ByteBuffer d = little(b); int count = d.getInt(4), names = d.getInt(8), table = 16 + 24 * count, base = table + names;
        Map<String, Entry> r = new LinkedHashMap<>();
        for (int i = 0; i < count; i++) {
            long at = d.getLong(16 + 24 * i), size = d.getLong(24 + 24 * i); int s = table + d.getInt(32 + 24 * i), e = s;
            need(at >= 0 && size >= 0 && at <= whole - base - size && s >= table && s < base);
            while (e < base && b[e] != 0) e++;
            r.put(new String(b, s, e - s, "US-ASCII"), new Entry(base + at, size));
        }
        return r;
    }
    static int listSize(byte[] b) throws IOException {
        ByteBuffer d = little(b); need(d.getInt(0) == 0x30534650);
        int count = d.getInt(4), names = d.getInt(8); need(count > 0 && count <= 4096 && names > 0 && names <= 1 << 20); return 16 + 24 * count + names;
    }

    private static byte[] header(byte[] in, byte[] key) throws GeneralSecurityException {   // AES-XTS, 512-byte sectors, the sector number big-endian
        Cipher block = ecb(Arrays.copyOfRange(key, 0, 16), Cipher.DECRYPT_MODE), tweaks = ecb(Arrays.copyOfRange(key, 16, 32), Cipher.ENCRYPT_MODE); byte[] out = new byte[in.length];
        for (int s = 0; s < in.length / 512; s++) {
            byte[] t = tweaks.doFinal(ByteBuffer.allocate(16).putLong(8, s).array());
            for (int p = 512 * s; p < 512 * (s + 1); p += 16) {
                byte[] x = new byte[16];
                for (int i = 0; i < 16; i++) x[i] = (byte) (in[p + i] ^ t[i]);
                x = block.doFinal(x); int carry = 0;
                for (int i = 0; i < 16; i++) { out[p + i] = (byte) (x[i] ^ t[i]); int n = (t[i] & 255) * 2 + carry; t[i] = (byte) n; carry = n >>> 8; }
                if (carry != 0) t[0] ^= (byte) 0x87;
            }
        }
        return out;
    }

    /** One section of the program NCA in an NSP. */
    static final class Section {
        final FileChannel file; final long nca, at, size, counter; final byte[] key; final ByteBuffer head; final int fs;
        Section(FileChannel file, long nca, byte[] key, ByteBuffer head, int i) throws IOException {
            this.file = file; this.nca = nca; this.key = key; this.head = head; fs = 0x400 + 512 * i;
            at = (head.getInt(0x240 + 16 * i) & 0xffffffffL) * 512; size = (head.getInt(0x244 + 16 * i) & 0xffffffffL) * 512 - at; counter = head.getLong(fs + 0x140); need(at >= 0xc00 && size > 0);
        }
        int kind() { return head.get(fs + 3); }        // 2: ExeFS, 3: RomFS
        int coding() { return head.get(fs + 4); }      // 3: AES-CTR, 4: AES-CTR with a table of counters (an update)
        void copy(long pos, long n, long ctr, OutputStream out) throws IOException, GeneralSecurityException {
            need(pos >= 0 && n >= 0 && pos <= size - n); if (n == 0) return;
            long p = at + pos; int skip = (int) (p % 16); p -= skip; long left = n + skip;
            Cipher c = Cipher.getInstance("AES/CTR/NoPadding"); c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(ByteBuffer.allocate(16).putLong(ctr).putLong(p / 16).array()));
            while (left > 0) {
                int k = (int) Math.min(1 << 18, left); byte[] d = c.update(read(file, nca + p, k)); if (d == null || d.length != k) { byte[] e = c.doFinal(); d = join(d, e); }
                need(d.length == k); out.write(d, skip, k - skip); skip = 0; p += k; left -= k;
            }
        }
        private static byte[] join(byte[] a, byte[] b) { if (a == null) return b; byte[] r = Arrays.copyOf(a, a.length + b.length); System.arraycopy(b, 0, r, a.length, b.length); return r; }
        byte[] bytes(long pos, long n) throws IOException, GeneralSecurityException { need(n >= 0 && n <= 64 << 20); ByteArrayOutputStream o = new ByteArrayOutputStream((int) n); copy(pos, n, counter, o); return o.toByteArray(); }
    }

    static final String UPDATE_TITLE = "0100307018934800";
    private static final byte[] HEAD = {'H','E','A','D'};
    /** What a picked NSP holds: the base game, the update or both. Says why if it cannot be used. The keys may be null. */
    static Set<String> identify(FileChannel f, Properties keys) throws IOException, GeneralSecurityException {
        long whole = f.size(); if (whole < 0x200) throw new BadGame("That file is empty or not an NSP file.");
        byte[] first = read(f, 0, 0x200); String start = new String(first, 0, 4, "ISO-8859-1");
        if (Arrays.equals(Arrays.copyOfRange(first, 0x100, 0x104), HEAD)) throw new BadGame("That is an XCI cartridge dump. Signalles needs NSP files.");
        if (start.startsWith("PK")) throw new BadGame("That is a ZIP. If your NSP files are inside it, unzip it first and choose them one by one.");
        if (start.equals("Rar!") || start.startsWith("7z")) throw new BadGame("That is a packed archive. Unpack it first and choose the NSP files inside.");
        if (!start.equals("PFS0")) throw new BadGame("That is not an NSP file.");
        byte[] names = read(f, 0, listSize(first)); ByteBuffer d = little(names); long end = names.length;
        for (int i = 0; i < d.getInt(4); i++) { long at = d.getLong(16 + 24 * i), size = d.getLong(24 + 24 * i); need(at >= 0 && size >= 0 && at < 1L << 45 && size < 1L << 45); end = Math.max(end, names.length + at + size); }
        // Some dumps have extra bytes at the end. Only missing ones are a problem.
        if (end > whole) throw new BadGame("That NSP is not complete. It has " + (whole >> 20) + " MB of " + (end >> 20) + " MB. Copy it to the phone again.");
        Map<String, Entry> files = list(names, whole); Set<String> found = new LinkedHashSet<>(); String other = null;
        for (String n : files.keySet()) {
            String low = n.toLowerCase(Locale.ROOT);
            if (low.endsWith(".ncz")) throw new BadGame("That is a compressed NSZ. Convert it to a normal NSP first.");
            if (!low.endsWith(".tik") || low.length() < 20) continue;
            String title = low.substring(0, 16);
            if (title.equals(Pack.TITLE)) found.add(Pack.BASE); else if (title.equals(UPDATE_TITLE)) found.add(Pack.UPDATE); else other = title;
        }
        if (!found.isEmpty()) return found;
        if (other != null) throw new BadGame("That NSP is not the SIGNALIS base game or update. Its title is " + other.toUpperCase(Locale.ROOT) + ".");
        if (keys == null) throw new BadGame("That NSP has no ticket inside, so prod.keys is needed to recognise it. Choose prod.keys first, then this file again.");
        return contents(f, files, keys);
    }
    /** The same from the headers of the program files, for an NSP without a ticket. */
    static Set<String> contents(FileChannel f, Map<String, Entry> files, Properties keys) throws IOException, GeneralSecurityException {
        byte[] headerKey = key(keys, "header_key", 32); Set<String> found = new LinkedHashSet<>(); boolean any = false, foreign = false;
        for (Map.Entry<String, Entry> x : files.entrySet()) {
            byte[] raw = opened(f, x, headerKey); if (raw == null) continue;
            any = true; if (raw[0x205] != 0) continue;
            if (!ours(raw)) foreign = true; else found.add(patch(raw) ? Pack.UPDATE : Pack.BASE);
        }
        if (found.isEmpty()) throw new BadGame(foreign ? "That NSP is a different game." : any ? "That NSP has no game program inside. It may be a DLC." : "prod.keys does not fit that NSP.");
        return found;
    }
    private static byte[] opened(FileChannel f, Map.Entry<String, Entry> x, byte[] headerKey) throws IOException, GeneralSecurityException {   // the header of an NCA, or null
        if (!x.getKey().endsWith(".nca") || x.getValue().size < 0xc00) return null;
        byte[] raw = header(read(f, x.getValue().at, 0xc00), headerKey); return little(raw).getInt(0x200) == 0x3341434e ? raw : null;
    }
    private static boolean ours(byte[] raw) { long id = little(raw).getLong(0x210); return id == 0x0100307018934000L || id == 0x0100307018934800L; }
    private static boolean patch(byte[] raw) { for (int i = 0; i < 4; i++) if (little(raw).getInt(0x244 + 16 * i) != 0 && raw[0x400 + 512 * i + 4] == 4) return true; return false; }

    /** The sections of the program inside an NSP. One file may hold both the base game and the update. */
    static List<Section> program(FileChannel f, Properties keys, String what) throws IOException, GeneralSecurityException {
        byte[] first = read(f, 0, 16); if (little(first).getInt(0) != 0x30534650) throw new BadGame("The " + what + " is not an NSP file.");
        Map<String, Entry> files = list(read(f, 0, listSize(first)), f.size()); byte[] headerKey = key(keys, "header_key", 32); boolean any = false, foreign = false, wrong = false;
        for (Map.Entry<String, Entry> x : files.entrySet()) {
            byte[] raw = opened(f, x, headerKey); if (raw == null) continue;
            any = true; if (raw[0x205] != 0) continue;   // 0: the program
            if (!ours(raw)) { foreign = true; continue; }
            if (patch(raw) != what.equals("update")) { wrong = true; continue; }
            ByteBuffer h = little(raw);
            String rights = hex(raw, 0x230, 16), gen = String.format(Locale.ROOT, "_%02x", Math.max(0, Math.max(raw[0x206] & 255, raw[0x220] & 255) - 1)); byte[] key;
            if (rights.matches("0+")) key = ecb(key(keys, "key_area_key_" + new String[]{"application", "ocean", "system"}[Math.min(2, raw[0x207] & 255)] + gen, 16), Cipher.DECRYPT_MODE).doFinal(raw, 0x320, 16);
            else {
                Entry t = files.get(rights + ".tik"); if (t == null || t.size < 0x2b0) throw new BadGame("The " + what + " has no ticket inside. Dump it again with its ticket.");
                byte[] b = read(f, t.at, 0x2b0); if (b[0x281] != 0) throw new BadGame("The " + what + " has a personalised ticket. Dump it again with a common ticket.");
                key = ecb(key(keys, "titlekek" + gen, 16), Cipher.DECRYPT_MODE).doFinal(b, 0x180, 16);
            }
            List<Section> r = new ArrayList<>();
            for (int i = 0; i < 4; i++) if (h.getInt(0x244 + 16 * i) != 0) r.add(new Section(f, x.getValue().at, key, h, i));
            return r;
        }
        if (wrong) throw new BadGame(what.equals("update") ? "The file linked as the update is the base game." : "The file linked as the base game is an update.");
        if (foreign) throw new BadGame("The " + what + " is a different game.");
        throw new BadGame(any ? "The " + what + " has no program inside." : "prod.keys does not fit the " + what + ".");
    }

    /** The files of the ExeFS (the update's: it is complete), as places inside the section. */
    static Section exefs(List<Section> all, Map<String, Entry> files) throws IOException, GeneralSecurityException {
        for (Section s : all) {
            if (s.kind() != 2 || s.coding() != 3) continue;
            long rel = s.head.getLong(s.fs + 0x40), size = s.head.getLong(s.fs + 0x48); byte[] first = s.bytes(rel, 16); if (little(first).getInt(0) != 0x30534650) continue;
            Map<String, Entry> l = list(s.bytes(rel, listSize(first)), size); if (!l.containsKey("main.npdm")) continue;
            for (Map.Entry<String, Entry> x : l.entrySet()) files.put(x.getKey(), new Entry(rel + x.getValue().at, x.getValue().size));
            return s;
        }
        throw new BadGame("The update has no game code inside.");
    }

    /** The RomFS of the base game with the update laid over it. */
    static final class Rom {
        private final Section base, patch; private final TreeMap<Long, long[]> parts = new TreeMap<>(); private final TreeMap<Long, Long> counters = new TreeMap<>(); private final long start, stored; private long size;
        private final TreeMap<Long, long[]> packed = new TreeMap<>(); private long blockAt = -1; private byte[] block;   // the compressed layout newer games use (SIGNALIS does)
        final Map<String, Entry> files = new TreeMap<>();
        private static Section find(List<Section> l, int coding, String what) throws IOException { for (Section s : l) if (s.kind() == 3 && s.coding() == coding) return s; throw new BadGame("The " + what + " has no game data inside."); }
        Rom(List<Section> b, List<Section> u) throws IOException, GeneralSecurityException {
            base = find(b, 3, "base game"); patch = find(u, 4, "update"); start = patch.head.getLong(patch.fs + 0x90); stored = patch.head.getLong(patch.fs + 0x98); need(start >= 0 && stored >= 80); size = stored;
            for (ByteBuffer e : table(0x100, 20, patch::bytes)) { long v = e.getLong(), p = e.getLong(); int src = e.getInt(); need(v >= 0 && p >= 0 && (src == 0 || src == 1)); parts.put(v, new long[]{p, src}); }
            for (ByteBuffer e : table(0x120, 16, patch::bytes)) { long p = e.getLong(); e.getInt(); counters.put(p, patch.counter & 0xffffffff00000000L | e.getInt() & 0xffffffffL); }
            need(!parts.isEmpty() && parts.firstKey() == 0 && !counters.isEmpty() && counters.firstKey() == 0);
            if (patch.head.getInt(patch.fs + 0x188) == 0x52544b42) {   // blocks: where they are in the game data, where they are stored, how
                for (ByteBuffer e : table(0x178, 24, (at, n) -> { ByteArrayOutputStream o = new ByteArrayOutputStream((int) n); raw(at, n, o); return o.toByteArray(); })) { long v = e.getLong(), p = e.getLong(); int kind = e.get(); e.position(e.position() + 3); int n = e.getInt(); need(v >= 0 && p >= 0 && (kind == 0 || kind == 1 || kind == 3 && n > 0)); packed.put(v, new long[]{p, kind, n}); }
                need(!packed.isEmpty() && packed.firstKey() == 0 && packed.lastKey() < size);
            }
            ByteBuffer h = little(bytes(0, 80)); need(h.getLong(0) == 80); byte[] dirs = bytes(h.getLong(24), h.getLong(32)), names = bytes(h.getLong(56), h.getLong(64));
            walk(little(dirs), little(names), 0, "", 0, h.getLong(72));
        }
        private interface Source { byte[] bytes(long at, long n) throws IOException, GeneralSecurityException; }
        private List<ByteBuffer> table(int at, int stride, Source from) throws IOException, GeneralSecurityException {   // a BKTR tree: a 16 KB list of its nodes, then nodes of 16 KB with the entries
            long pos = patch.head.getLong(patch.fs + at), len = patch.head.getLong(patch.fs + at + 8); need(patch.head.getInt(patch.fs + at + 16) == 0x52544b42 && len >= 0x8000 && len <= 32 << 20);
            byte[] all = from.bytes(pos, len); ByteBuffer b = little(all); int nodes = b.getInt(4); need(nodes > 0 && 0x4000L * (nodes + 1) <= len); List<ByteBuffer> r = new ArrayList<>();
            for (int n = 1; n <= nodes; n++) { int c = b.getInt(0x4000 * n + 4); need(c > 0 && c <= (0x4000 - 16) / stride); for (int i = 0; i < c; i++) { ByteBuffer e = little(all); e.position(0x4000 * n + 16 + stride * i); r.add(e); } }
            need(r.size() == patch.head.getInt(patch.fs + at + 24)); if (at == 0x178) size = b.getLong(8); return r;   // the first node ends with the size of the whole
        }
        private byte[] bytes(long at, long n) throws IOException, GeneralSecurityException { need(n >= 0 && n <= 16 << 20); ByteArrayOutputStream o = new ByteArrayOutputStream((int) n); copy(at, n, o); return o.toByteArray(); }
        void copy(long at, long n, OutputStream out) throws IOException, GeneralSecurityException {
            need(at >= 0 && n >= 0 && at <= size - n); if (packed.isEmpty()) { raw(at, n, out); return; }
            while (n > 0) {
                Map.Entry<Long, long[]> e = packed.floorEntry(at); Long next = packed.higherKey(at); long first = e.getKey(), end = next == null ? size : next, k = Math.min(n, end - at); long[] b = e.getValue(); need(k > 0);
                if (b[1] == 0) raw(b[0] + at - first, k, out);
                else {
                    if (blockAt != first) {
                        need(end - first <= 1 << 24 && b[2] <= 1 << 24); byte[] d = new byte[(int) (end - first)]; blockAt = -1;
                        if (b[1] == 3) { ByteArrayOutputStream o = new ByteArrayOutputStream((int) b[2]); raw(b[0], b[2], o); NspInstall.lz4(o.toByteArray(), d, 0, d.length); }
                        block = d; blockAt = first;
                    }
                    out.write(block, (int) (at - first), (int) k);
                }
                at += k; n -= k;
            }
        }
        private void raw(long at, long n, OutputStream out) throws IOException, GeneralSecurityException {
            need(at >= 0 && n >= 0 && at <= stored - n);
            for (long v = start + at; n > 0;) {
                Map.Entry<Long, long[]> e = parts.floorEntry(v); Long next = parts.higherKey(v); long p = e.getValue()[0] + v - e.getKey(), k = next == null ? n : Math.min(n, next - v);
                if (e.getValue()[1] == 0) base.copy(p, k, base.counter, out);
                else { Long change = counters.higherKey(p); if (change != null) k = Math.min(k, change - p); patch.copy(p, k, counters.floorEntry(p).getValue(), out); }
                v += k; n -= k;
            }
        }
        private static String name(ByteBuffer b, int at) throws IOException {
            int n = b.getInt(at); need(n > 0 && n < 256 && at + 4 + n <= b.capacity()); String s = new String(b.array(), at + 4, n, "UTF-8"); need(!s.equals(".") && !s.equals("..") && !s.contains("/") && !s.contains("\\") && s.indexOf(0) < 0); return s;
        }
        private void walk(ByteBuffer d, ByteBuffer f, int dir, String path, int depth, long data) throws IOException {
            need(depth < 32 && files.size() < 10000);
            for (int p = d.getInt(dir + 12); p != -1; p = f.getInt(p + 4)) { need(files.put(path + name(f, p + 28), new Entry(data + f.getLong(p + 8), f.getLong(p + 16))) == null); }
            for (int p = d.getInt(dir + 8); p != -1; p = d.getInt(p + 4)) walk(d, f, p, path + name(d, p + 20) + "/", depth + 1, data);
        }
    }
}
