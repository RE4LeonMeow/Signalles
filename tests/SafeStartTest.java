package xyz.signalis.meow;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

public final class SafeStartTest {
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private static boolean failed(String log)throws IOException{return SafeStart.failed(new BufferedReader(new StringReader(log)));}
    public static void main(String[] args)throws Exception{
        check(!failed(""),"empty");
        check(!failed("[dm] on-screen up to frame 600\n[dm] host returned\n"),"normal run");
        check(failed("[dm] 218s FATAL [vk] vkQueueSubmit: -4 (device lost?)\n"),"lost at start");
        check(failed("on-screen up to frame 600\nFATAL [vk] GPU timeline wait did not complete: -4\n"),"lost later");
        check(!failed("FATAL [vk] something: -40\n"),"other code");
        check(failed("[dm] CRASH sig=11 addr=0x0\n"),"early crash");
        check(!failed("[nvn] on-screen up to frame 600: 600 frames\n[dm] CRASH sig=11 addr=0x0\n"),"late crash");
        check(SafeStart.next(0,true,1)==1&&SafeStart.next(1,true,1)==2&&SafeStart.next(2,true,1)==3&&SafeStart.next(3,true,1)==3,"steps");
        check(SafeStart.next(0,false,0)==2&&SafeStart.next(0,false,1)==1,"other phones");
        // Real playtest logs: path, then "crash" or "fine".
        for(int i=0;i+1<args.length;i+=2)try(BufferedReader in=Files.newBufferedReader(Paths.get(args[i]),StandardCharsets.UTF_8)){
            check(SafeStart.failed(in)==args[i+1].equals("crash"),args[i+1]);
        }
        System.out.println("Crash detection and safe graphics steps passed, "+args.length/2+" real logs.");
    }
}
