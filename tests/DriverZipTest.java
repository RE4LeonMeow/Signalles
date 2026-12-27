package xyz.signalis.meow;

import java.io.*;
import java.nio.file.*;
import java.util.regex.*;
import java.util.zip.*;

/** Unpack real driver files for format testing only. Never load a library on the PC. */
public final class DriverZipTest {
    static String library(String json) throws IOException {
        Matcher m=Pattern.compile("\"libraryName\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        if(!m.find())throw new IOException("Missing libraryName");
        return m.group(1);
    }
    static void clean(File dir) throws IOException {
        File[] children=dir.listFiles();
        if(children!=null)for(File f:children){f.setWritable(true);clean(f);}
        Files.deleteIfExists(dir.toPath());
    }
    public static void main(String[] args) throws Exception {
        File tmp=Files.createTempDirectory(new File("build").toPath(),"driver-test").toFile();
        try(ZipFile apk=new ZipFile(args[0])){
            File src=new File(tmp,"driver.zip");
            for(int i=0;i<4;i++){
                try(InputStream in=apk.getInputStream(apk.getEntry("assets/drivers/"+i+".zip"))){
                    Files.copy(in,src.toPath(),StandardCopyOption.REPLACE_EXISTING);
                }
                File dir=new File(tmp,"valid-"+i);
                if(!dir.mkdir())throw new AssertionError();
                System.out.println("Checked "+DriverZip.extract(src,dir,DriverZipTest::library));
            }
            int i=0;
            for(String name:new String[]{"../outside.so","/abs.so","sub/lib.so","wrong.so","not-elf.so"}){
                try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(src))){
                    z.putNextEntry(new ZipEntry("meta.json"));z.write(1);z.closeEntry();
                    z.putNextEntry(new ZipEntry(name));z.write(new byte[64]);z.closeEntry();
                }
                File dir=new File(tmp,"bad-"+i++);
                if(!dir.mkdir())throw new AssertionError();
                try {
                    DriverZip.extract(src,dir,json->name.equals("wrong.so")?"missing.so":name);
                    throw new AssertionError("Unexpected success");
                } catch(IOException expected) {}
            }
            if(new File(tmp,"outside.so").exists())throw new AssertionError();
            System.out.println("Five invalid driver ZIPs rejected");
        } finally {clean(tmp);}
    }
}
