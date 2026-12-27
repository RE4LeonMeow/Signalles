package xyz.signalis.meow;

import java.io.*;
import java.nio.channels.FileChannel;
import java.security.*;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Installs SIGNALIS from the player's own base and update NSP. Based on latsoP Redux (4wu4).
 * No Android classes here, so the PC can test it. Every file is checked against the tested version. */
final class NspInstall {
    interface Tell { void step(String what,int percent); }
    interface Assets { InputStream open(String name) throws IOException; }
    private static final long SPACE=3900L<<20;   // what the installed game takes
    private final Assets assets;
    private final Tell tell;
    NspInstall(Assets assets,Tell tell){this.assets=assets;this.tell=tell;}

    /** builder: the native shader builder, as a command. */
    void run(File root,FileChannel base,FileChannel update,Properties keys,String[] builder) throws Exception {
        tell.step("Checking your files",0);
        Pack.clean(new File(root,"staging"));
        long free=root.getUsableSpace();
        if(free<SPACE)throw new Nca.BadGame("Not enough free space. Free up at least "+((SPACE-free>>20)+100)+" MB more.");
        Pack.replace(root,json->true,stage->unpack(stage,base,update,keys,builder));
        tell.step("Finished",100);
    }

    private void unpack(File stage,FileChannel base,FileChannel update,Properties keys,String[] builder) throws Exception {
        Map<String,String[]> want=new LinkedHashMap<>();   // "<romfs|exefs> <size> <sha256> <path>"
        long total=0;
        for(String line:lines("files.txt")){
            String[] p=line.split(" ",4);
            want.put(p[0]+"/"+p[3],p);
            if(p[0].equals("romfs"))total+=Long.parseLong(p[1]);
        }
        List<Nca.Section> b=Nca.program(base,keys,"base game"),u=Nca.program(update,keys,"update");
        Map<String,Nca.Entry> exe=new HashMap<>();
        Nca.Section code=Nca.exefs(u,exe);
        Nca.Rom rom=new Nca.Rom(b,u);
        for(Map.Entry<String,String[]> x:want.entrySet()){   // a wrong version is found here, before the long part
            String n=x.getKey().substring(6);
            Nca.Entry e=x.getKey().startsWith("romfs/")?rom.files.get(n):exe.get(n);
            if(e==null || e.size!=Long.parseLong(x.getValue()[1]))
                throw new Nca.BadGame("These files are another version. Signalles needs the SIGNALIS base game and update 1.4.");
        }
        tell.step("Unpacking the game code",1);
        File exes=new File(stage,"exefs"),mods=new File(stage,"mods");
        if(!exes.mkdir() || !mods.mkdir())throw new IOException("Could not write to the app's folder.");
        for(String m:Pack.MODULES){
            Nca.Entry e=exe.get(m);
            try(Checked o=new Checked(new File(exes,m),want.get("exefs/"+m),null)){code.copy(e.at,e.size,code.counter,o);o.finish();}
        }
        modules(exes,mods);
        Pack.clean(exes);
        for(String m:Pack.MODULES)for(String t:new String[]{"fixups.tsv","gates.tsv","cuts.tsv"})
            try(InputStream in=assets.open("mods/"+m+"."+t);OutputStream o=new FileOutputStream(new File(mods,m+"."+t))){copy(in,o);}
        long done=0;
        final long all=total;
        for(Map.Entry<String,String[]> x:want.entrySet()){
            if(!x.getKey().startsWith("romfs/"))continue;
            String n=x.getKey().substring(6);
            Nca.Entry e=rom.files.get(n);
            File f=new File(stage,"RomFS/"+n);
            f.getParentFile().mkdirs();
            final long before=done;
            try(Checked o=new Checked(f,x.getValue(),k->tell.step("Unpacking the game",4+(int)(26*(before+k)/all)))){
                rom.copy(e.at,e.size,o);o.finish();
            }
            done+=e.size;
        }
        shaders(stage,builder);
        try(Writer w=new FileWriter(new File(stage,"nx2a-data.json"))){
            w.write("{\"title_id\":\""+Pack.TITLE+"\",\"name\":\"SIGNALIS\",\"display\":\"1.4\",\"source\":\"nsp\"}");
        }
        tell.step("Finishing",99);
    }

    private void shaders(File stage,String[] builder) throws Exception {
        tell.step("Building shaders",30);
        File rcp=new File(stage,"shaders.rcp");
        try(InputStream in=assets.open("shaders.rcp");OutputStream o=new FileOutputStream(rcp)){copy(in,o);}
        List<String> cmd=new ArrayList<>(Arrays.asList(builder));
        cmd.add(rcp.getPath());cmd.add(stage.getPath());cmd.add(new File(stage,"shaders.dmsv").getPath());
        Process p=new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String last="";
        try(BufferedReader r=new BufferedReader(new InputStreamReader(p.getInputStream(),"UTF-8"))){
            for(String l;(l=r.readLine())!=null;){
                if(l.startsWith("progress ")){
                    String[] n=l.split(" ");
                    tell.step("Building shaders",30+(int)(69*Long.parseLong(n[1])/Long.parseLong(n[2])));
                }else last=l;
            }
        }finally{p.destroy();}
        int code=p.waitFor();
        if(code!=0 || !last.equals("done"))throw new IOException("The shaders could not be built ("+(last.isEmpty()?"code "+code:last)+").");
        if(!rcp.delete())throw new IOException("Could not remove a work file.");
    }

    private List<String> lines(String name) throws IOException {
        List<String> r=new ArrayList<>();
        try(BufferedReader b=new BufferedReader(new InputStreamReader(assets.open(name),"UTF-8"))){
            for(String l;(l=b.readLine())!=null;)if(!l.isEmpty())r.add(l);
        }
        return r;
    }

    /** The code modules as the engine wants them: the NSO's segments at their addresses, then our changes (tools/make_recipes.py). */
    private void modules(File exes,File mods) throws Exception {
        try(DataInputStream r=new DataInputStream(new BufferedInputStream(new GZIPInputStream(assets.open("modules.rcp"),1<<16),1<<16))){
            if(r.readInt()!=0x4c524d31)throw new IOException("Unknown code recipe.");
            int count=Integer.reverseBytes(r.readInt());
            for(int i=0;i<count;i++){
                byte[] name=new byte[16],sha=new byte[32];
                r.readFully(name);r.readFully(sha);
                int size=Integer.reverseBytes(r.readInt()),runs=Integer.reverseBytes(r.readInt());
                String m=new String(name,"US-ASCII").trim();
                if(!Arrays.asList(Pack.MODULES).contains(m))throw new IOException("Damaged code recipe.");
                tell.step("Preparing the game code",1+i);
                byte[] image=nso(new File(exes,m),size);
                for(int k=0;k<runs;k++){
                    int at=Integer.reverseBytes(r.readInt()),n=Integer.reverseBytes(r.readInt());
                    if(at<0 || n<0 || at>size-n)throw new IOException("Damaged code recipe.");
                    r.readFully(image,at,n);
                }
                if(!Arrays.equals(MessageDigest.getInstance("SHA-256").digest(image),sha))throw new IOException("The game code ("+m+") came out wrong.");
                try(OutputStream o=new FileOutputStream(new File(mods,m+".patched.bin"))){o.write(image);}
            }
        }
    }
    private static byte[] nso(File in,int total) throws IOException {
        byte[] out=new byte[total];
        try(RandomAccessFile f=new RandomAccessFile(in,"r")){
            byte[] h=new byte[0x100];
            f.readFully(h);
            java.nio.ByteBuffer b=Nca.little(h);
            int flags=b.getInt(12);
            if(b.getInt(0)!=0x304f534e)throw new IOException("Unexpected game code.");
            for(int i=0;i<3;i++){
                int at=b.getInt(0x10+16*i),mem=b.getInt(0x14+16*i),size=b.getInt(0x18+16*i);
                boolean packed=(flags>>i&1)!=0;
                byte[] d=new byte[packed?b.getInt(0x60+4*i):size];
                f.seek(at);f.readFully(d);
                if(packed)lz4(d,out,mem,size);else System.arraycopy(d,0,out,mem,Math.min(size,total-mem));
            }
        }catch(IndexOutOfBoundsException | NegativeArraySizeException e){throw new IOException("Unexpected game code.");}
        return out;
    }
    static void lz4(byte[] s,byte[] o,int start,int size) throws IOException {
        int i=0,d=start;
        while(i<s.length){
            int t=s[i++]&255,n=t>>4;
            if(n==15)for(int x=255;x==255;)n+=x=s[i++]&255;
            System.arraycopy(s,i,o,d,n);i+=n;d+=n;
            if(i>=s.length)break;
            int back=s[i]&255|(s[i+1]&255)<<8;i+=2;n=t&15;
            if(n==15)for(int x=255;x==255;)n+=x=s[i++]&255;
            n+=4;
            if(back==0 || back>d-start)throw new IOException("Unexpected game code.");
            for(int e=d+n;d<e;d++)o[d]=o[d-back];
        }
        if(d!=start+size)throw new IOException("Unexpected game code.");
    }

    private interface Count { void at(long n); }
    /** A file being written that must end up with the given size and SHA-256. */
    private static final class Checked extends FilterOutputStream {
        private final MessageDigest h=MessageDigest.getInstance("SHA-256");
        private final String[] want;
        private final Count count;
        private long n;
        Checked(File f,String[] want,Count count) throws Exception {super(new FileOutputStream(f));this.want=want;this.count=count;}
        @Override public void write(byte[] b,int o,int l) throws IOException {out.write(b,o,l);h.update(b,o,l);n+=l;if(count!=null)count.at(n);}
        @Override public void write(int b) throws IOException {write(new byte[]{(byte)b},0,1);}
        void finish() throws IOException {
            byte[] d=h.digest();
            if(n!=Long.parseLong(want[1]) || !Nca.hex(d,0,32).equals(want[2]))
                throw new Nca.BadGame("A game file came out wrong ("+want[3]+"). Your NSP may be damaged or changed. Copy it to the phone again.");
        }
    }
    private static void copy(InputStream in,OutputStream o) throws IOException {
        byte[] b=new byte[1<<16];
        for(int n;(n=in.read(b))>0;)o.write(b,0,n);
    }
}
