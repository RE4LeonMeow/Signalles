package xyz.signalis.meow;

import android.content.*;
import android.system.*;
import java.io.*;

/** After a graphics crash the next start leaves out more of the speed work, one step at a time.
 * Step 0 is the normal path and stays untouched on phones that work. The step that works is kept
 * until the app is updated or the player picks another driver or renderer. */
final class SafeStart {
    static final int LAST=3;
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("safestart",0);}
    static int level(Context c){
        SharedPreferences p=prefs(c);
        return AppVersion.NAME.equals(p.getString("version",""))?Math.max(0,Math.min(LAST,p.getInt("level",0))):0;
    }
    static void reset(Context c){prefs(c).edit().remove("level").commit();}
    static void started(Context c){prefs(c).edit().putString("running",Drivers.label(c)).commit();}
    /** Null: the last start was fine or was looked at already. Otherwise what to tell the player. */
    static String check(Context c,File log){
        String driver=prefs(c).getString("running",null);
        if(driver==null)return null;
        prefs(c).edit().remove("running").commit();
        try(BufferedReader in=new BufferedReader(new FileReader(log))){if(!failed(in))return null;}
        catch(IOException e){return null;}
        // A driver that dies before its first picture is already replaced by System for the next start.
        if(!driver.equals(Drivers.label(c)))return "The graphics driver did not start. The next launch uses the driver that came with this phone.";
        GraphicsOptions config=new GraphicsOptions(c);
        int now=level(c),next=next(now,config.device.tuned,config.choice.mode);
        if(next==now)return "";
        prefs(c).edit().putInt("level",next).putString("version",AppVersion.NAME).commit();
        return "The graphics driver of this phone stopped the game. Signalles will now use safer graphics, step "+next+" of "+LAST+
            ". The picture stays the same but it may run slower."+(next<LAST?" If it stops again, the next step is used.":"");
    }
    /** A lost GPU always counts. Any other crash counts only before the first 300 frames were shown. */
    static boolean failed(BufferedReader log) throws IOException {
        boolean crash=false,played=false;
        for(String line;(line=log.readLine())!=null;){
            if(line.contains("FATAL [vk]") && (line.contains("device lost") || line.matches(".*: -4\\b.*")))return true;
            crash|=line.contains("CRASH sig=");
            played|=line.contains("on-screen up to frame");
        }
        return crash && !played;
    }
    static int next(int level,boolean tuned,int renderer){
        // Step 1 has nothing to leave out on other phones in Standard.
        return Math.min(LAST,level==0 && !tuned && renderer==0?2:level+1);
    }
    static void apply(int level) throws ErrnoException {
        if(level<1)return;
        // 1: the original render passes, shaders and presentation, and no MSAA.
        for(String name:new String[]{"SIGNALLESS_PASSES","SIGNALLESS_SPRITES","SIGNALLESS_FILTER","SIGNALLESS_OVERLAP",
                "DM_VK_DEFER_CLEAR","DM_VK_ORDER_KEEP","DM_VK_CB_DRAWS","DM_VK_ZEROCOPY_LAZY"})Os.unsetenv(name);
        Os.setenv("SIGNALLESS_DIRECT","0",true);
        Os.setenv("SIGNALLESS_MSAA","0",true);
        if(level<2)return;
        // 2: also one recording thread and no compute shaders made in the background.
        Os.unsetenv("DM_VK_MT_REPLAY");
        Os.setenv("DM_VK_COMPUTE_WARM_MAX","0",true);
        // 3: also the phone's own driver, see Host.
        // DM_VK_NO_ZEROCOPY is no step: copying the memory pools ran at 3 FPS on a Realme 10.
    }
}
