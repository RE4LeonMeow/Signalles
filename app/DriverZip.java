package xyz.signalis.meow;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/** Unpack only flat ARM64 driver libraries into a fresh staging directory. */
final class DriverZip {
    interface Metadata { String read(String json) throws Exception; }
    static long copy(InputStream src, OutputStream dst, long max) throws IOException {
        byte[] buf=new byte[65536];
        long count=0;
        int n;
        while((n=src.read(buf))!=-1) {
            if((count+=n)>max) throw new IOException("Size limit exceeded");
            dst.write(buf,0,n);
        }
        return count;
    }
    static String extract(File file, File dir, Metadata check) throws Exception {
        try(ZipFile zip=new ZipFile(file)) {
            if(zip.size()>48) throw new IOException("Too many files");
            ZipEntry meta=zip.getEntry("meta.json");
            if(meta==null) throw new IOException("Missing meta.json");
            ByteArrayOutputStream text=new ByteArrayOutputStream();
            try(InputStream in=zip.getInputStream(meta)){copy(in,text,65536);}
            String main=check.read(new String(text.toByteArray(),StandardCharsets.UTF_8));
            if(!main.matches("[A-Za-z0-9_][A-Za-z0-9_.-]{0,119}\\.so")) throw new IOException("Invalid library name");
            long remaining=192L<<20;
            Set<String> names=new HashSet<>();
            for(Enumeration<? extends ZipEntry> it=zip.entries();it.hasMoreElements();) {
                ZipEntry entry=it.nextElement();
                String name=entry.getName();
                if(!names.add(name)) throw new IOException("Duplicate entry");
                if(!name.endsWith(".so")) continue;
                if(!name.matches("[A-Za-z0-9_][A-Za-z0-9_.-]{0,119}\\.so")) throw new IOException("Invalid library path");
                File dest=new File(dir,name);
                if(!dest.createNewFile()) throw new IOException("Duplicate output");
                CRC32 crc=new CRC32();
                try(InputStream in=new CheckedInputStream(zip.getInputStream(entry),crc);
                    OutputStream out=new FileOutputStream(dest)) {
                    if(!dest.setReadOnly()) throw new IOException("Cannot protect driver");
                    remaining-=copy(in,out,remaining);
                }
                if(crc.getValue()!=entry.getCrc() || dest.length()<64) throw new IOException("Invalid driver");
                try(DataInputStream data=new DataInputStream(new FileInputStream(dest))) {
                    if(data.readInt()!=0x7f454c46 || data.readUnsignedShort()!=0x0201 ||
                       data.skipBytes(10)!=10 || data.readInt()!=0x0300b700)
                        throw new IOException("Expected ARM64 Android library");
                }
            }
            if(!new File(dir,main).isFile()) throw new IOException("Missing driver library");
            return main;
        }
    }
}
