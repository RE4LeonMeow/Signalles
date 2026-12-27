package xyz.signalis.meow;

import android.content.*;
import android.system.*;

final class InputConfig {
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("controls",0);}
    static String map(Context c){
        String map=prefs(c).getString("bindings",PadBindings.DEFAULT);
        return PadBindings.valid(map)?map:PadBindings.DEFAULT;
    }
    static void configure(Context c)throws ErrnoException{
        String map=map(c);
        if(!map.equals(PadBindings.DEFAULT))Os.setenv("SIGNALLESS_PAD",map,true);
        Os.setenv("SIGNALLESS_TOGGLES",Integer.toString(prefs(c).getInt("toggles",0)&4095),true);
    }
}
