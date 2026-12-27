package xyz.signalis.meow;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/** Share the native pause preferences without replacing layout or counter entries. */
final class PadOptions {
    private static File settings(File root){return new File(root,"game/settings.txt");}
    private static File pending(File root){return new File(root,"next-controls.txt");}
    private static String read(File f)throws IOException{
        if(!f.isFile())return "";
        if(f.length()>65536)throw new IOException("Unexpected settings size");
        return new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8);
    }
    private static void write(File f,String data)throws IOException{
        File tmp=new File(f.getParentFile(),f.getName()+".tmp");
        Files.write(tmp.toPath(),data.getBytes(StandardCharsets.UTF_8));
        Files.move(tmp.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    static int[] load(File root)throws IOException{
        int[] values={0,1,20,1,0};
        String text=read(settings(root))+"\n"+read(pending(root));
        for(String line:text.split("\\r?\\n")){
            String[] pair=line.split("=",2);
            if(pair.length!=2)continue;
            try {
                int n=Integer.parseInt(pair[1]);
                switch(pair[0]){
                    case "fps":values[0]=n&1;break;
                    case "overlay":values[1]=n&1;break;
                    case "opacity":values[2]=Math.max(20,Math.min(80,n));break;
                    case "rumble":values[3]=n&1;break;
                    case "docked":values[4]=n&1;break;
                }
            }catch(NumberFormatException ignored){}
        }
        return values;
    }
    static void save(File root,int fps,int overlay,int opacity,int rumble,int docked)throws IOException{
        String changes="fps="+fps+"\noverlay="+overlay+"\nopacity="+opacity+"\nrumble="+rumble+"\ndocked="+docked+"\n";
        if(overlay!=0)changes+="touch=0\n";
        write(pending(root),changes);
    }
    static File layoutFile(File root,String layout){
        if(!layout.equals("phone")&&!layout.equals("tablet"))throw new IllegalArgumentException();
        return new File(root,"next-"+layout+".txt");
    }
    static String layout(File root,String layout)throws IOException{
        File draft=layoutFile(root,layout);
        return read(draft.exists()?draft:settings(root));
    }
    static void saveLayout(File root,String layout,String text)throws IOException{
        write(layoutFile(root,layout),text);
    }
    static void apply(File root,boolean migrate)throws IOException{
        File file=settings(root),next=pending(root);
        if(!migrate && !next.isFile() && !layoutFile(root,"phone").exists() && !layoutFile(root,"tablet").exists())return;
        String old=read(file),text=migrate?old.replaceFirst("(?m)^opacity=(?:45|30)$","opacity=20"):old;
        for(String line:read(next).split("\n")){
            if(!line.matches("(fps|overlay|rumble|touch|docked)=[01]|opacity=[0-9]{2}"))continue;
            String key=line.substring(0,line.indexOf('='));
            text=text.replaceAll("(?m)^"+key+"=[^\\r\\n]*\\r?\\n?","");
            if(!text.isEmpty()&&!text.endsWith("\n"))text+="\n";
            text+=line+"\n";
        }
        for(String layout:new String[]{"phone","tablet"}){
            File draft=layoutFile(root,layout);
            if(!draft.isFile())continue;
            text=text.replaceAll("(?m)^ui="+layout+",[^\\r\\n]*\\r?\\n?","");
            if(!text.isEmpty()&&!text.endsWith("\n"))text+="\n";
            for(String line:read(draft).split("\n")){
                if(line.matches("ui="+layout+",[a-z_]+,-?[0-9]+,-?[0-9]+,[0-9]+,[01]"))text+=line+"\n";
            }
        }
        if(!text.equals(old))write(file,text);
        Files.deleteIfExists(layoutFile(root,"phone").toPath());
        Files.deleteIfExists(layoutFile(root,"tablet").toPath());
        Files.deleteIfExists(next.toPath());
    }
}
