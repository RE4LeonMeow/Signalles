package xyz.signalis.meow;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.zip.*;

public final class SavesTest {
    private static byte[] zip(String... files) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(ZipOutputStream z=new ZipOutputStream(out)){
            for(String name:files){z.putNextEntry(new ZipEntry(name));if(!name.endsWith("/"))z.write(name.getBytes(StandardCharsets.UTF_8));z.closeEntry();}
        }
        return out.toByteArray();
    }
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private static File restored(File game) throws IOException {
        String note=new String(Files.readAllBytes(new File(game,"saves/import.txt").toPath()),StandardCharsets.UTF_8);
        check(note.endsWith("\nrequest=launcher\n"),note);
        return new File(game,"saves/"+note.substring(0,note.indexOf('\n')));
    }
    private static void refused(File game,byte[] data) throws IOException {
        int before=new File(game,"saves").list().length;
        try{Saves.restore(game,new ByteArrayInputStream(data));throw new AssertionError("Unexpected success");}
        catch(Nca.BadGame expected){}
        check(new File(game,"saves").list().length==before,"Left files behind");
    }
    public static void main(String[] args) throws Exception {
        File tmp=Files.createTempDirectory(new File("build").toPath(),"saves-test").toFile();
        try{
            File save=new File(tmp,"save"),game=new File(tmp,"game");
            check(Saves.progress(save)==null,"No folder yet");
            File slot=new File(save,"Save/01");slot.mkdirs();game.mkdirs();
            byte[] bytes=new byte[6018];new java.util.Random(4).nextBytes(bytes);
            Files.write(new File(slot,"settings.ini").toPath(),new byte[]{1,2});
            check(Saves.progress(save)==null,"Settings alone are no save");
            Files.write(new File(slot,Saves.PROGRESS).toPath(),bytes);
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            check(Saves.export(save,out)==2,"Two files");
            Saves.restore(game,new ByteArrayInputStream(out.toByteArray()));
            check(Saves.waiting(game),"Note for the engine");
            check(java.util.Arrays.equals(bytes,Files.readAllBytes(new File(restored(game),"Save/01/"+Saves.PROGRESS).toPath())),"Same bytes back");
            check(new File(restored(game),"Save/01/settings.ini").length()==2,"Settings back");
            for(String[] files:new String[][]{
                    {"0100307018934000/Save/01/lstr.replika","0100307018934000/Save/01/settings.ini"},
                    {"SIGNALIS/2026/Save/01/lstr.replika",".nx_save_meta.bin","__MACOSX/Save/01/._lstr.replika"},
                    {"01/lstr.replika"},{"lstr.replika","settings.ini"},{"my save/","my save/lstr.replika"}}){
                Saves.restore(game,new ByteArrayInputStream(zip(files)));
                check(new File(restored(game),"Save/01/lstr.replika").isFile(),files[0]);
            }
            String last=restored(game).getName();
            refused(game,zip("photo.png"));
            refused(game,zip("Save/01/settings.ini"));
            refused(game,zip("Save/01/../../../../lstr.replika"));
            refused(game,zip("a/Save/01/lstr.replika","b/Save/01/lstr.replika"));
            refused(game,"not a zip".getBytes(StandardCharsets.UTF_8));
            check(restored(game).getName().equals(last),"A refused file changes nothing");
            System.out.println("Saves: round trip, five Switch layouts, five refused files passed.");
        }finally{Pack.clean(tmp);}
    }
}
