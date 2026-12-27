package xyz.signalis.meow;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class LogDocumentTest {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory(Paths.get("build"),"logtest-");
        Path game=Files.createDirectory(root.resolve("game"));
        Path current=game.resolve("log.txt"),previous=game.resolve("log.prev.txt");
        StringBuilder text=new StringBuilder("first unfiltered event\n");
        for(int i=0;i<5000;i++)text.append("[dm] ").append(i).append(" event 例\n");
        text.append("local content://files/sensitive /data/user/0/private /storage/emulated/0/other\n");
        for(int i=0;i<60000;i++)text.append("字");
        text.append("\nlast unfiltered event\n");
        Files.write(current,text.toString().getBytes(StandardCharsets.UTF_8));
        Files.write(previous,"previous crash\n".getBytes(StandardCharsets.UTF_8));
        LogDocument doc=LogDocument.create(root.toFile(),root.toFile(),"Signalles test.10\nDevice  TEST\n");
        check(doc.pages()>3 && LogDocument.valid(doc.file.getName()) && !LogDocument.valid("../log.txt"));
        StringBuilder pages=new StringBuilder();
        for(int i=0;i<doc.pages();i++)pages.append(doc.page(i));
        Files.write(current,new byte[0]);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        LogDocument.export(doc.file,bytes);
        check(Arrays.equals(pages.toString().getBytes(StandardCharsets.UTF_8),bytes.toByteArray()));
        String log=bytes.toString("UTF-8");
        check(log.startsWith(LogDocument.ART+"\nSignalles test.10\nDevice  TEST\n") && log.contains("first unfiltered event"));
        check(log.contains("last unfiltered event") && log.contains("previous crash") && log.contains("4999 event 例"));
        check(!log.contains("sensitive")&&!log.contains("private")&&!log.contains("/storage/")&&!log.contains("\ufffd"));
        System.out.println("Combined report and logs verified, "+doc.pages()+" pages, UTF-8 intact, paths removed, export matches preview.");
        Files.delete(doc.file.toPath());Files.delete(root.resolve("playtest"));Files.delete(previous);
        Files.delete(current);Files.delete(game);Files.delete(root);
    }
}
