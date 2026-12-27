package xyz.signalis.meow;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.zip.*;

// Pure Java so both file formats can be tested without access to the phone.
final class Pack {
    static final String TITLE = "0100307018934000";
    static final String[] MODULES = {"main","subsdk0","sdk"};
    static final String[] BUILDS = {"c32a27e10515b7b8c25465b4eacf1b45",
        "c781dd63daf0ddcdb9975da50a198f93","2aef2cffb104ee7c9e212fd2f4c731e9"};
    static final String BASE = "Base", UPDATE = "Update 1.4";
    private static final long LIMIT = 12L << 30;
    private static final String MANIFEST = "nx2a-data.json";
    interface TitleCheck { boolean matches(String json); }

    interface Progress { void bytes(long n); }

    static boolean allowed(String name) {
        if (name.length() > 900 || name.contains("\\") || name.indexOf('\0') >= 0) return false;
        for (String part : name.split("/",-1)) if (part.isEmpty() || part.equals(".") || part.equals("..")) return false;
        return name.equals(MANIFEST) || name.startsWith("RomFS/") || name.equals("shaders.dmsv") ||
            name.equals("settings.txt") || name.equals("env.txt") || name.equals("nintendo_ext.ttf") ||
            name.equals("vk_pipelines.seed.bin") ||
            name.matches("mods/(main|subsdk0|sdk)\\.(patched\\.bin|(fixups|cuts|gates)\\.tsv)");
    }

    static boolean ready(File dir) {
        return new File(dir,".ready14").isFile() && new File(dir,"mods/main.patched.bin").isFile()
            && new File(dir,"mods/subsdk0.patched.bin").isFile()
            && new File(dir,"mods/sdk.patched.bin").isFile() && new File(dir,"shaders.dmsv").isFile()
            && new File(dir,"RomFS/Data/globalgamemanagers").isFile();
    }

    static void clean(File f) throws IOException {
        if (!f.exists()) return;
        File[] children = f.listFiles();
        if (children != null) for (File child : children) clean(child);
        if (!f.delete()) throw new IOException("Cannot clear staging files");
    }

    interface Fill { void into(File stage) throws Exception; }
    static void install(InputStream source, File root, TitleCheck title, Progress progress) throws IOException {
        try { replace(root,title,tmp->unzip(source,tmp,progress)); }
        catch (IOException | RuntimeException e) { throw e; }
        catch (Exception e) { throw new IOException(e); }
    }
    /** Fills a staging folder, checks it and swaps it in. The installed game stays if anything fails. */
    static void replace(File root, TitleCheck title, Fill fill) throws Exception {
        File target = new File(root,"game"), tmp = new File(root,"staging"), old = new File(root,"previous");
        if (!target.exists() && old.exists() && !old.renameTo(target)) throw new IOException("Restore failed");
        clean(tmp);
        if (!tmp.mkdir()) throw new IOException("Cannot create staging directory");
        try {
            fill.into(tmp);
            finish(tmp,target,old,title);
        } finally { clean(tmp); }
    }
    private static void unzip(InputStream source, File tmp, Progress progress) throws IOException {
            long total = 0, next = 0;
            int entries = 0;

            byte[] buf = new byte[256 * 1024];
            try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(source,buf.length))) {
                ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    if (++entries > 100000) throw new IOException("Too many entries");
                    if (entry.isDirectory()) {
                        if (zip.read() != -1) throw new IOException("Unexpected directory contents");
                        continue;
                    }
                    String name = entry.getName();
                    if (!allowed(name)) throw new Nca.BadGame("This ZIP is not prepared SIGNALIS data. If your NSP files are inside it, unzip it first and choose them one by one.");
                    File f = new File(tmp,name);
                    if (!f.getCanonicalPath().startsWith(tmp.getCanonicalPath() + File.separator) ||
                        (!f.getParentFile().isDirectory() && !f.getParentFile().mkdirs()) || !f.createNewFile())
                        throw new IOException("Invalid path or duplicate entry");
                    try (OutputStream out = new FileOutputStream(f)) {
                        int n;
                        while ((n = zip.read(buf)) != -1) {
                            total += n;
                            if ((name.equals(MANIFEST) || name.equals("env.txt") || name.equals("settings.txt"))
                                    && f.length()+n > 1024*1024) throw new IOException("Oversized metadata");
                            if (total > LIMIT) throw new IOException("Pack too large");
                            if (total >= next) {
                                if (tmp.getUsableSpace() < (128L << 20)) throw new Nca.BadGame("Not enough free space on this phone. Free up some space and try again.");
                                progress.bytes(total);
                                next = total + (8L << 20);
                            }
                            out.write(buf,0,n);
                        }
                    }

                }
            }
    }
    private static void finish(File tmp, File target, File old, TitleCheck title) throws IOException {
            File manifest=new File(tmp,MANIFEST);
            if (!new File(tmp,"RomFS/Data/globalgamemanagers").isFile() ||
                    !new File(tmp,"RomFS/Data/Managed/Metadata/global-metadata.dat").isFile() || !manifest.isFile() ||
                    !title.matches(new String(java.nio.file.Files.readAllBytes(manifest.toPath()),StandardCharsets.UTF_8)))
                throw new Nca.BadGame("This ZIP is not prepared SIGNALIS 1.4 data, or it is incomplete.");
            // Never install untrusted process settings or path overrides from a ZIP.
            java.nio.file.Files.deleteIfExists(new File(tmp,"env.txt").toPath());
            java.nio.file.Files.deleteIfExists(new File(tmp,"settings.txt").toPath());
            for (int i=0;i<MODULES.length;i++) {
                String module=MODULES[i];
                if (new File(tmp,"mods/"+module+".patched.bin").length() < 4096) throw new IOException("Missing module");
                if (!new File(tmp,"mods/"+module+".gates.tsv").isFile()) throw new IOException("Missing module gates");
                try (FileInputStream f = new FileInputStream(new File(tmp,"mods/"+module+".fixups.tsv"))) {
                    byte[] start = new byte[4096];
                    int n = f.read(start);
                    String hdr=new String(start,0,Math.max(0,n),StandardCharsets.US_ASCII);
                    if (!hdr.matches("(?s).*# TARGET\\s+android\\b.*") ||
                        !hdr.matches("(?s).*# BUILD_ID\\s+"+BUILDS[i]+"\\b.*"))
                        throw new Nca.BadGame("This ZIP was prepared for another version. Signalles needs SIGNALIS 1.4.");
                }
            }
            File shaders = new File(tmp,"shaders.dmsv");
            try (DataInputStream f = new DataInputStream(new FileInputStream(shaders))) {
                if (f.readInt() != 0x444d5356) throw new IOException("Missing DMSV header");
                int v = Integer.reverseBytes(f.readInt()), count = Integer.reverseBytes(f.readInt());
                if (v < 1 || v > 2 || count < 1 || shaders.length() < 12 + count*32L) throw new IOException("Invalid shader table");
            }
            try (FileOutputStream out = new FileOutputStream(new File(tmp,"settings.txt"))) {
                out.write("overlay=1\ndocked=0\nopacity=20\ndisplay=0\n".getBytes(StandardCharsets.US_ASCII));
            }
            if (!new File(tmp,".ready14").createNewFile()) throw new IOException("Cannot finalize");
            clean(old);
            if (target.exists() && !target.renameTo(old)) throw new IOException("Cannot replace data");
            if (!tmp.renameTo(target)) {
                if (old.exists() && !old.renameTo(target)) throw new IOException("Restore failed");
                throw new IOException("Cannot activate data");
            }
            // Exported saves and a save waiting to be imported belong to the player, not to the game data.
            File saves=new File(old,"saves");
            if(saves.isDirectory() && !saves.renameTo(new File(target,"saves")))throw new IOException("Cannot keep the exported saves");
            clean(old);
    }
}
