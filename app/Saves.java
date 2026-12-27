package xyz.signalis.meow;

import java.io.*;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

/** The game's saves as one ZIP, out and back in. Based on the saves page of latsoP Redux (4wu4). */
final class Saves {
    static final String PROGRESS="lstr.replika";
    private static final long MOST=64L<<20;
    private static final Pattern TREE=Pattern.compile("(?:[^/]+/)*?(Save/[^/]+/.+)");
    private static final Pattern LOOSE=Pattern.compile("(?:[^/]+/)*?([0-9]{2}/)?(lstr\\.replika|settings\\.ini)");

    /** The newest progress file, or null before the first save in the game. */
    static File progress(File dir){
        File best=null;
        File[] list=dir.listFiles();
        if(list!=null)for(File f:list){
            File found=f.isDirectory()?progress(f):f.getName().equals(PROGRESS) && f.length()>0?f:null;
            if(found!=null && (best==null || found.lastModified()>best.lastModified()))best=found;
        }
        return best;
    }
    static int export(File save,OutputStream out) throws IOException {
        try(ZipOutputStream zip=new ZipOutputStream(out)){return add(save,"",zip);}
    }
    private static int add(File dir,String at,ZipOutputStream zip) throws IOException {
        File[] list=dir.listFiles();
        if(list==null)throw new IOException("Unreadable save folder");
        Arrays.sort(list);
        int count=0;
        for(File f:list){
            String name=at+f.getName();
            if(f.isDirectory()){count+=add(f,name+"/",zip);continue;}
            ZipEntry entry=new ZipEntry(name);
            entry.setTime(f.lastModified());
            zip.putNextEntry(entry);
            try(InputStream in=new FileInputStream(f)){DriverZip.copy(in,zip,MOST);}
            zip.closeEntry();
            count++;
        }
        return count;
    }
    /** Where a file of the ZIP belongs. Also takes a save dumped from a Switch, with or without folders above it. Null: not part of a save. */
    static String place(String name){
        String last=name.substring(name.lastIndexOf('/')+1);
        if(last.isEmpty() || last.startsWith(".") || name.startsWith("__MACOSX/"))return null;
        Matcher m=TREE.matcher(name);
        if(m.matches())return m.group(1);
        m=LOOSE.matcher(name);
        return m.matches()?"Save/"+(m.group(1)==null?"01/":m.group(1))+m.group(2):null;
    }
    static boolean waiting(File game){return new File(game,"saves/import.txt").isFile();}
    /** Unpacks a save and leaves a note for the engine. It swaps the save in at the next start and keeps the old one as saves/...-before-import. */
    static void restore(File game,InputStream file) throws IOException {
        File dir=new File(game,"saves");
        String name="launcher-"+new java.text.SimpleDateFormat("yyyyMMdd-HHmmss-SSS",Locale.ROOT).format(new Date());
        File to=new File(dir,name);
        if(!to.mkdirs())throw new Nca.BadGame("Could not make a folder. Check the free space on this phone.");
        boolean done=false;
        try{
            String base=to.getCanonicalPath()+File.separator;
            long room=MOST;
            int entries=0;
            try(ZipInputStream zip=new ZipInputStream(file)){
                for(ZipEntry entry;(entry=zip.getNextEntry())!=null;){
                    if(++entries>2000)throw new Nca.BadGame("That ZIP has too many files for a save.");
                    String place=entry.isDirectory()?null:place(entry.getName());
                    if(place==null)continue;
                    File f=new File(to,place);
                    if(!f.getCanonicalPath().startsWith(base))throw new Nca.BadGame("That ZIP has an unsafe path in it.");
                    if(!f.getParentFile().isDirectory() && !f.getParentFile().mkdirs() || !f.createNewFile())
                        throw new Nca.BadGame("That ZIP holds more than one save. Choose a ZIP with just one.");
                    try(OutputStream out=new FileOutputStream(f)){room-=DriverZip.copy(zip,out,room);}
                }
            }
            if(progress(to)==null)throw new Nca.BadGame("There is no SIGNALIS save in that file. It needs "+PROGRESS+".");
            File note=new File(dir,"import.tmp");
            try(Writer out=new OutputStreamWriter(new FileOutputStream(note),"UTF-8")){out.write(name+"\nrequest=launcher\n");}
            java.nio.file.Files.move(note.toPath(),new File(dir,"import.txt").toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            done=true;
        }finally{if(!done)Pack.clean(to);}
    }
}
