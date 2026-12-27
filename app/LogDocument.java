package xyz.signalis.meow;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.UUID;
import java.util.regex.Pattern;

/** A single immutable snapshot for viewing, Save As and Android's share sheet. */
final class LogDocument {
    /** Drawn by 4wu4. The first lines of every log. */
    static final String ART=
        "  _________.__                     .__  .__\n" +
        " /   _____/|__| ____   ____ _____  |  | |  |   ____   ______\n" +
        " \\_____  \\ |  |/ ___\\ /    \\\\__  \\ |  | |  | _/ __ \\ /  ___/\n" +
        " /        \\|  / /_/  >   |  \\/ __ \\|  |_|  |_\\  ___/ \\___ \\\n" +
        "/_______  /|__\\___  /|___|  (____  /____/____/\\___  >____  >\n" +
        "        \\/   /_____/      \\/     \\/               \\/     \\/\n";
    private static final Pattern PATH=Pattern.compile("(?i)(?:content://|file://|/(?:data|storage|sdcard|mnt|apex|system|vendor)/)[^\\s\"']+");
    private static final int PAGE_BYTES=48*1024;
    private static final long DAY=86400000L;
    final File file;
    private final ArrayList<Long> offsets=new ArrayList<>();
    private long size;
    private LogDocument(File f){file=f;offsets.add(0L);}
    static boolean valid(String name){
        return name!=null && name.matches("log-[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\\.txt");
    }
    static String clean(String line){return PATH.matcher(line).replaceAll("<path>");}
    static LogDocument create(File cache,File root,String report)throws IOException{
        File folder=new File(cache,"playtest");
        if(!folder.isDirectory()&&!folder.mkdirs())throw new IOException("Cannot create log directory");
        File[] old=folder.listFiles();
        if(old!=null)for(File f:old)if(valid(f.getName()) && f.lastModified()<System.currentTimeMillis()-DAY)f.delete();
        File file=new File(folder,"log-"+UUID.randomUUID()+".txt");
        LogDocument doc=new LogDocument(file);
        try(OutputStream out=new BufferedOutputStream(new FileOutputStream(file))){
            for(String line:ART.split("\n"))doc.line(out,line);
            doc.line(out,"");
            for(String line:report.split("\n"))doc.line(out,line);
            doc.section(out,root,"game/log.txt","CURRENT GAME LOG");
            doc.section(out,root,"game/log.prev.txt","PREVIOUS GAME LOG");
            doc.section(out,root,"launcher.log","LAUNCHER LOG");
            doc.section(out,root,"crashes.log","JAVA EXCEPTIONS");
            doc.section(out,root,"probe/log.txt","DISPLAY TEST LOG");
        }catch(IOException e){file.delete();throw e;}
        return doc;
    }
    private void section(OutputStream out,File root,String name,String title)throws IOException{
        File f=new File(root,name);
        if(!f.isFile()||f.length()==0)return;
        line(out,"");line(out,"===== "+title+" =====");
        try(BufferedReader in=new BufferedReader(new InputStreamReader(new FileInputStream(f),StandardCharsets.UTF_8))){
            for(String s;(s=in.readLine())!=null;)line(out,s);
        }
    }
    private void line(OutputStream out,String text)throws IOException{
        byte[] bytes=(clean(text)+"\n").getBytes(StandardCharsets.UTF_8);
        if(size>offsets.get(offsets.size()-1) && size+bytes.length-offsets.get(offsets.size()-1)>PAGE_BYTES)offsets.add(size);
        for(int pos=0;pos<bytes.length;){
            int end=pos+Math.min(PAGE_BYTES,bytes.length-pos);
            while(end<bytes.length && (bytes[end]&0xc0)==0x80)end--;
            out.write(bytes,pos,end-pos);size+=end-pos;pos=end;
            if(pos<bytes.length)offsets.add(size);
        }
    }
    int pages(){return offsets.size();}
    String page(int i)throws IOException{
        long start=offsets.get(i),end=i+1<pages()?offsets.get(i+1):size;
        byte[] bytes=new byte[(int)(end-start)];
        try(RandomAccessFile in=new RandomAccessFile(file,"r")){
            in.seek(start);in.readFully(bytes);
        }
        return new String(bytes,StandardCharsets.UTF_8);
    }
    static void export(File file,OutputStream out)throws IOException{
        try(InputStream in=new FileInputStream(file)){
            byte[] buf=new byte[32768];
            for(int n;(n=in.read(buf))!=-1;)out.write(buf,0,n);
        }
    }
}
