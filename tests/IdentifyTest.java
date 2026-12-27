package xyz.signalis.meow;

import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;

/** Made-up file lists only: which picked files are accepted, and the reason shown for the others. */
public final class IdentifyTest {
    private static int cases;
    static byte[] nsp(int extra,String... names) throws IOException {
        StringBuilder text=new StringBuilder();
        for(String n:names)text.append(n).append('\0');
        ByteBuffer b=ByteBuffer.allocate(16+24*names.length+text.length()+0x1000*names.length+extra).order(ByteOrder.LITTLE_ENDIAN);
        b.put("PFS0".getBytes("US-ASCII")).putInt(names.length).putInt(text.length()).putInt(0);
        int at=0,name=0;
        for(String n:names){b.putLong(at).putLong(0x1000).putInt(name).putInt(0);at+=0x1000;name+=n.length()+1;}
        b.put(text.toString().getBytes("US-ASCII"));
        return b.array();
    }
    static Set<String> run(byte[] data,Properties keys) throws Exception {
        Path p=Files.createTempFile(Paths.get("build"),"identify",".bin");
        try{
            Files.write(p,data);
            try(FileChannel f=FileChannel.open(p)){return Nca.identify(f,keys);}
        }finally{Files.delete(p);}
    }
    static void good(byte[] data,String... want) throws Exception {
        if(!run(data,null).equals(new HashSet<>(Arrays.asList(want))))throw new AssertionError(Arrays.toString(want));
        cases++;
    }
    static void bad(byte[] data,Properties keys,String why) throws Exception {
        try{run(data,keys);}catch(Nca.BadGame e){
            if(!e.getMessage().contains(why))throw new AssertionError(e.getMessage());
            cases++;return;
        }
        throw new AssertionError("Accepted: "+why);
    }
    static byte[] start(String s,int at) throws IOException {
        byte[] b=new byte[0x400],t=s.getBytes("US-ASCII");
        System.arraycopy(t,0,b,at,t.length);return b;
    }
    public static void main(String[] a) throws Exception {
        String base="0100307018934000000000000000000e.tik",update="0100307018934800000000000000000E.TIK";
        good(nsp(0,"a.nca",base),Pack.BASE);
        good(nsp(0,"a.nca",update),Pack.UPDATE);
        good(nsp(777,"a.nca",update),Pack.UPDATE);
        good(nsp(0,"a.nca",base,"b.nca",update),Pack.BASE,Pack.UPDATE);
        byte[] whole=nsp(0,"a.nca",update);
        bad(Arrays.copyOf(whole,whole.length-1),null,"not complete");
        bad(nsp(0,"a.ncz",update),null,"NSZ");
        bad(nsp(0,"a.nca","01007ef00011e0000000000000000001.tik"),null,"01007EF00011E000");
        bad(nsp(0,"a.nca"),null,"prod.keys");
        bad(nsp(0,"a.nca"),new Properties(),"header_key");
        char[] zeros=new char[64];Arrays.fill(zeros,'1');
        Properties keys=new Properties();keys.setProperty("header_key",new String(zeros));
        bad(nsp(0,"a.nca"),keys,"does not fit");
        bad(start("HEAD",0x100),null,"XCI");
        bad(start("PK",0),null,"ZIP");
        bad(start("Rar!",0),null,"archive");
        bad(start("hello",0),null,"not an NSP");
        bad(new byte[5],null,"empty");
        byte[] broken=nsp(0,"a.nca",base);broken[4]=broken[5]=broken[6]=-1;
        bad(broken,null,"could not be read");
        System.out.println(cases+" picked files accepted or refused with the right reason");
    }
}
