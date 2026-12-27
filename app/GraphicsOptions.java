package xyz.signalis.meow;

import android.app.*;
import android.content.*;
import android.os.Build;
import android.system.*;


final class GraphicsOptions {
    /** 1080p is the docked mode of the game. It is last because the others are saved by their number. */
    static final int[] HEIGHTS={720,540,450,360,1080};
    static final int DOCKED=4;
    static final int[] SHADOWS={100,75,50};
    final int shadowIndex;
    static final String[] MODES=GraphicsProfile.MODES;
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("graphics",0);}
    final GraphicsProfile device;
    final GraphicsProfile.Choice choice,custom;
    final int preset,height,cap;
    final boolean threaded,low,compactLighting,docked;
    final long available;
    final boolean pressure;
    GraphicsOptions(Context context){
        ActivityManager manager=context.getSystemService(ActivityManager.class);
        ActivityManager.MemoryInfo m=new ActivityManager.MemoryInfo();manager.getMemoryInfo(m);
        device=new GraphicsProfile(Build.MODEL,Build.VERSION.SDK_INT>=31?Build.SOC_MODEL:"",Build.HARDWARE,m.totalMem>>20,manager.isLowRamDevice());
        available=m.availMem>>20;pressure=m.lowMemory;
        SharedPreferences p=prefs(context);
        compactLighting=p.getBoolean("compactLighting",false);
        shadowIndex=Math.max(0,Math.min(SHADOWS.length-1,p.getInt("shadowIndex",0)));
        int selected=p.getInt("preset",-1);
        // Keep previously customized profiles available under Custom.
        preset=selected>=0 && selected<=GraphicsProfile.CUSTOM?selected:
            (device.tuned||device.small||!p.contains("renderer")?GraphicsProfile.AUTO:GraphicsProfile.CUSTOM);
        custom=new GraphicsProfile.Choice(p.getInt("ram",0),p.getBoolean("target60",true),
            p.getBoolean("replay",device.tuned),p.getInt("renderer",device.tuned?1:0));
        choice=profile(preset);
        docked=docked(context);
        height=HEIGHTS[docked?DOCKED:scaleIndex(preset,p)];
        cap=limit(choice.ram);
        threaded=GraphicsProfile.threaded(choice,cap);
        low=device.singleWorker(preset,cap);
    }
    int scaleIndex(int selected,SharedPreferences p){
        if(selected==GraphicsProfile.CUSTOM)return Math.max(0,Math.min(DOCKED-1,p.getInt("scaleIndex",0)));
        return device.lightweight(selected)?1:0;
    }
    /** Shared with Handheld / Docked in the pause menu, so both always show the same choice. */
    private static boolean docked(Context c){
        try{return PadOptions.load(new java.io.File(c.getFilesDir(),"nx2a"))[4]==1;}
        catch(java.io.IOException e){return false;}
    }
    GraphicsProfile.Choice profile(int selected){
        return selected==GraphicsProfile.CUSTOM?custom:device.recommended(selected);
    }
    int limit(int requested){return device.limit(available,pressure,requested);}
    void apply(Context c) throws ErrnoException {
        int mode=choice.mode;
        Os.setenv("SIGNALLESS_HEIGHT",Integer.toString(height),true);
        Os.setenv("SIGNALLESS_LIGHT_BITS",compactLighting?"8":"16",true);
        Os.setenv("SIGNALLESS_SHADOW_PERCENT",Integer.toString(SHADOWS[shadowIndex]),true);
        Os.setenv("DM_FPS_TARGET",choice.fast?"60":"30",true);
        Os.setenv("DM_PRESENT_INTERVAL",choice.fast?"display":"game",true);
        Os.setenv("DM_FPS_HOLD",choice.fast?"off":"on",true);
        if(device.tuned)Os.setenv("DM_VK_DEFER_CLEAR","1",true);
        if(device.tuned && mode==1){
            Os.setenv("SIGNALLESS_SPRITES","1",true);
            Os.setenv("SIGNALLESS_FILTER","1",true);
        }
        // Same picture with less waiting and less memory traffic between render passes. Standard keeps the original path.
        if(device.tuned && mode!=0)Os.setenv("SIGNALLESS_PASSES","13",true);
        if(device.tuned && mode==2)Os.setenv("SIGNALLESS_OVERLAP","1",true);
        // A Galaxy A26 (Mali-G68) hung twice in the item view, the first picture drawn with 2x MSAA.
        if(device.g68)Os.setenv("SIGNALLESS_MSAA","0",true);
        Os.setenv("SIGNALLESS_DIRECT",mode==0?"0":"1",true);
        // Keep order-only barriers within a pass only in the opt-in A/B test.
        if(mode==2){
            Os.setenv("DM_VK_ORDER_KEEP","1",true);
            Os.setenv("DM_VK_CB_DRAWS","0",true);
        }
        if(mode==3){
            Os.setenv("DM_VK_PASS_TIMES","1",true);
            Os.setenv("DM_VK_PASS_SPIKE","100",true);
        }
        android.util.Log.i("SignallesTest","Presentation mode "+MODES[mode]);
        Os.setenv("MIKUX_PRESENT_720","1",true);
        Os.setenv("SIGNALLESS_BUFFER_MB",Integer.toString(cap),true);
        if(threaded) Os.setenv("DM_VK_MT_REPLAY","1",true);
        if(low) Os.setenv("MIKUX_LOW_MEMORY","1",true);
        // Memory pools are pinned in RAM only once the GPU uses them. The engine does this by itself on some
        // phones: a Galaxy A05s needed a third of the memory of a Galaxy A14 with the same RAM.
        if(device.small) Os.setenv("DM_VK_ZEROCOPY_LAZY","2",true);
        // DM_GPU_TURBO stays off. On a Galaxy A05s (Adreno 610) the GPU time rose from 17 to 64 ms and more after it went on.
        android.util.Log.i("SignallesTest",device.name(preset)+" "+height+"p, "+(choice.fast?60:30)+" FPS, graphics cache "+cap+" MiB, separate thread "+threaded);
    }
}
