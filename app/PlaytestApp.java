package xyz.signalis.meow;

import android.app.Application;
import java.io.*;
import java.time.Instant;

public final class PlaytestApp extends Application {
    @Override public void onCreate(){
        super.onCreate();
        Thread.UncaughtExceptionHandler prior=Thread.getDefaultUncaughtExceptionHandler();
        if(prior==null)return;
        Thread.setDefaultUncaughtExceptionHandler((thread,error)->{
            try{
                File dir=new File(getFilesDir(),"nx2a");dir.mkdirs();
                File log=new File(dir,"crashes.log");
                try(PrintWriter out=new PrintWriter(new FileOutputStream(log,log.length()<65536))){
                    out.println(Instant.now()+"  "+getProcessName());
                    Throwable cause=error;
                    for(int i=0;i<5 && cause!=null;i++,cause=cause.getCause()){
                        out.println(cause.getClass().getName());
                        StackTraceElement[] frames=cause.getStackTrace();
                        for(int j=0;j<Math.min(24,frames.length);j++)out.println("  at "+frames[j]);
                    }
                }
            }catch(IOException|RuntimeException ignored){}
            finally{prior.uncaughtException(thread,error);}
        });
    }
}
