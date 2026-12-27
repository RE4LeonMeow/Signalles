package xyz.signalis.meow;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;

/** Installs from real NSP files on the PC, with the same Java and shader code the phone uses.
 * NspInstallTest <base.nsp> <update.nsp> <prod.keys> <recipes> <out folder> <builder command...> */
public final class NspInstallTest {
    private static void check(String file,Properties keys,String want) throws Exception {
        try(FileChannel f=FileChannel.open(Paths.get(file))){
            byte[] list=Nca.read(f,0,Nca.listSize(Nca.read(f,0,16)));
            // With the ticket's name, and from the encrypted headers as for an NSP without a ticket.
            if(!Nca.identify(f,null).equals(Collections.singleton(want)))throw new AssertionError("ticket "+want);
            if(!Nca.contents(f,Nca.list(list,f.size()),keys).equals(Collections.singleton(want)))throw new AssertionError("headers "+want);
        }
        System.out.println("recognised twice: "+want);
    }
    public static void main(String[] a) throws Exception {
        Properties real;
        try(InputStream in=new FileInputStream(a[2])){real=Nca.keys(in);}
        for(int i=0;i<2;i++)check(a[i],real,i==0?Pack.BASE:Pack.UPDATE);
        if(a.length<4)return;
        File root=new File(a[4]);
        root.mkdirs();
        Properties keys;
        try(InputStream in=new FileInputStream(a[2])){keys=Nca.keys(in);}
        Properties none=new Properties();
        String[] last={""};
        NspInstall job=new NspInstall(n->new FileInputStream(a[3]+"/"+n),(what,percent)->{
            String s=what+" "+(percent/10*10)+"%";
            if(!s.equals(last[0])){last[0]=s;System.out.println(s);System.out.flush();}
        });
        String[] builder=Arrays.copyOfRange(a,5,a.length);
        try(FileChannel base=FileChannel.open(Paths.get(a[0]));FileChannel update=FileChannel.open(Paths.get(a[1]))){
            for(Object[] bad:new Object[][]{{base,update,none},{update,base,keys},{base,base,keys}}){
                try{job.run(root,(FileChannel)bad[0],(FileChannel)bad[1],(Properties)bad[2],builder);throw new AssertionError("Bad input accepted");}
                catch(Nca.BadGame expected){System.out.println("refused: "+expected.getMessage());}
                if(new File(root,"staging").exists() || new File(root,"game").exists())throw new AssertionError("Files were left behind");
            }
            job.run(root,base,update,keys,builder);
        }
        if(!Pack.ready(new File(root,"game")))throw new AssertionError("Not ready");
        System.out.println("installed");
    }
}
