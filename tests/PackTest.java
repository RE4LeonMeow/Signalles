package xyz.signalis.meow;

import java.io.*;
import java.util.zip.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;

public final class PackTest {
    static void entry(ZipOutputStream zip,String path,byte[] data) throws IOException {
        zip.putNextEntry(new ZipEntry(path));
        zip.write(data);
        zip.closeEntry();
    }
    static InputStream fixture(String extra, boolean badShader) throws IOException {
        ByteArrayOutputStream raw=new ByteArrayOutputStream();
        try(ZipOutputStream zip=new ZipOutputStream(raw)) {
            entry(zip,"nx2a-data.json",("{\"title_id\":\""+Pack.TITLE+"\"}").getBytes(StandardCharsets.UTF_8));
            entry(zip,"env.txt","ignored".getBytes(StandardCharsets.UTF_8));
            entry(zip,"settings.txt","ignored".getBytes(StandardCharsets.UTF_8));
            for(int i=0;i<Pack.MODULES.length;i++) {
                String mod=Pack.MODULES[i];
                entry(zip,"mods/"+mod+".patched.bin",new byte[4096]);
                entry(zip,"mods/"+mod+".fixups.tsv",("# TARGET\tandroid\n# BUILD_ID\t"+Pack.BUILDS[i]+"\n").getBytes(StandardCharsets.US_ASCII));
                entry(zip,"mods/"+mod+".gates.tsv",new byte[1]);
            }
            byte[] sh=new byte[44];
            sh[0]='D'; sh[1]='M'; sh[2]='S'; sh[3]='V'; sh[4]=2; sh[8]=1;
            if (badShader) sh[8]=127;
            entry(zip,"shaders.dmsv",sh);
            entry(zip,"RomFS/Data/globalgamemanagers",new byte[1]);
            entry(zip,"RomFS/Data/Managed/Metadata/global-metadata.dat",new byte[1]);
            if (extra!=null) entry(zip,extra,new byte[1]);
        }
        return new ByteArrayInputStream(raw.toByteArray());
    }
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        File root=Files.createTempDirectory(new File("build").toPath(),"pack-test").toFile();
        try {
            File target=new File(root,"game");
            check(!Pack.ready(target));
            Pack.install(fixture(null,false),root,json->json.contains(Pack.TITLE),n->{});
            check(Pack.ready(target) && !new File(target,"env.txt").exists());
            try {
                Pack.install(fixture(null,false),root,json->false,n->{});
                throw new AssertionError("Wrong title accepted");
            } catch (IOException expected) {}
            File marker=new File(target,"settings-preserved");
            check(marker.createNewFile());
            for(String extra:new String[]{"RomFS/../../outside","extra.txt","../save/file","mods/other.patched.bin","RomFS/a\\b","/tmp/x",null}) {
                try { Pack.install(fixture(extra,extra==null),root,json->json.contains(Pack.TITLE),n->{}); throw new AssertionError("Bad pack accepted"); }
                catch(IOException expected) {}
                check(marker.exists() && Pack.ready(target) && !new File(root,"staging").exists());
            }
            File save=new File(root,"save");
            check(save.createNewFile());
            Pack.install(fixture(null,false),root,json->json.contains(Pack.TITLE),n->{});
            check(save.isFile() && Pack.ready(target) && !marker.exists());
            System.out.println("Pack staging, replacement, save isolation and eight invalid inputs passed.");
            if (args.length==1) {
                try(InputStream in=new FileInputStream(args[0])) {
                    Pack.install(in,root,json->json.contains(Pack.TITLE),n->{});
                }
                check(Pack.ready(target) && save.isFile());
                System.out.println("Actual SIGNALIS 1.4 pack imported and checked.");
            }
        } finally { Pack.clean(root); }
    }
}
