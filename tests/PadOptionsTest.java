package xyz.signalis.meow;

import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.nio.file.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

public final class PadOptionsTest {
    static void require(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        File root=Files.createTempDirectory(Paths.get("build"),"pad-").toFile();
        File dir=new File(root,"game"),file=new File(dir,"settings.txt");
        try{
            require(Arrays.equals(PadOptions.load(root),new int[]{0,1,20,1,0}));
            PadOptions.save(root,1,1,45,0,1);
            require(dir.mkdir());
            Files.write(file.toPath(),"opacity=45\r\nui=3 5 4 1\r\nfps_rows=7\ndocked=0\ntouch=1\nrumble=1".getBytes("UTF-8"));
            PadOptions.apply(root,true);
            require(Arrays.equals(PadOptions.load(root),new int[]{1,1,45,0,1}));
            String text=new String(Files.readAllBytes(file.toPath()),"UTF-8");
            require(text.contains("ui=3 5 4 1\r\nfps_rows=7\n") && text.contains("touch=0\n"));
            require(!text.contains("touch=1") && !text.contains("docked=0") && !text.contains("rumble=1"));
            Files.write(file.toPath(),text.replace("opacity=45","opacity=25").getBytes("UTF-8"));
            PadOptions.apply(root,false);
            require(PadOptions.load(root)[2]==25);
            PadOptions.save(root,0,0,30,1,0);
            PadOptions.apply(root,false);
            require(Arrays.equals(PadOptions.load(root),new int[]{0,0,30,1,0}));
            String phone="ui=phone,zl,1200,3300,900,0\n",tablet="ui=tablet,x,-1,-1,1300,1\n";
            PadOptions.saveLayout(root,"phone",phone);
            PadOptions.saveLayout(root,"tablet",tablet);
            require(PadOptions.layout(root,"phone").equals(phone));
            PadOptions.apply(root,true);
            text=PadOptions.layout(root,"phone");
            require(text.contains(phone+tablet) && text.contains("opacity=20"));
            PadOptions.saveLayout(root,"phone","");
            PadOptions.apply(root,false);
            text=PadOptions.layout(root,"phone");
            require(!text.contains(phone) && text.contains(tablet) && text.contains("fps_rows=7"));
            System.out.println("Control settings, saved layout, pause edits and first launch passed.");
        }finally{
            Files.deleteIfExists(file.toPath());Files.deleteIfExists(dir.toPath());
            Files.deleteIfExists(new File(root,"next-controls.txt").toPath());Files.deleteIfExists(root.toPath());
        }
        try(ZipFile apk=new ZipFile(args[0])){
            BufferedReader lines=new BufferedReader(new InputStreamReader(apk.getInputStream(apk.getEntry("assets/overlay/theme.tsv")),"UTF-8"));
            BufferedImage image=null;
            int[] idle=null;int pairs=0;
            for(String s;(s=lines.readLine())!=null;){
                String[] row=s.split("\t");
                if(row[0].equals("layout"))image=ImageIO.read(apk.getInputStream(apk.getEntry("assets/overlay/"+row[4])));
                if(!row[0].equals("sprite")||row[4].equals("knob"))continue;
                int w=Integer.parseInt(row[7]),h=Integer.parseInt(row[8]);
                int[] rgb=image.getRGB(Integer.parseInt(row[5]),Integer.parseInt(row[6]),w,h,null,0,w);
                if(row[4].equals("idle")){idle=rgb;continue;}
                require(idle!=null && idle.length==rgb.length);
                boolean darker=false;
                for(int i=0;i<rgb.length;i++){
                    require((idle[i]>>>24)==(rgb[i]>>>24));
                    for(int shift=0;shift<24;shift+=8)require(((idle[i]>>shift)&255)*3/4==((rgb[i]>>shift)&255));
                    darker |= idle[i]!=rgb[i];
                }
                require(darker);pairs++;idle=null;
            }
            require(pairs==38);
            System.out.println("All 38 phone and tablet pressed sprites darken and preserve alpha.");
        }
    }
}
