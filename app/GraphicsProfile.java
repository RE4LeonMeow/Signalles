package xyz.signalis.meow;

import java.util.Locale;

/** Pure settings policy. Memory quantities are MiB. */
final class GraphicsProfile {
    static final int AUTO=0, LOW=1, CUSTOM=2;
    static final int[] LIMITS={0,128,256,384,512,640};
    static final String[] MODES={"STANDARD","DIRECT","BATCHED","PROFILE"};
    final boolean g99,g68,tuned,small;
    final long total;
    GraphicsProfile(String model,String soc,String hardware,long totalMiB,boolean lowRamDevice){
        String chip=(soc+" "+hardware).toUpperCase(Locale.ROOT);
        g99="RMX3630".equalsIgnoreCase(model) || chip.contains("MT6789") || chip.contains("HELIO G99");
        // Same Mali family as the G99. The speed work was only measured on the G99.
        g68=has(chip,"S5E8825","S5E8835","EXYNOS1280","EXYNOS1380","MT6877");
        tuned=g99 || g68 || has(chip,"MT6781","MT6833","MT6853","MT6768","MT6769");
        total=totalMiB;
        small=lowRamDevice || totalMiB<=4608;
    }
    private static boolean has(String chip,String... names){
        for(String name:names)if(chip.contains(name))return true;
        return false;
    }
    boolean lightweight(int preset){return preset==LOW || (preset==AUTO && small);}
    String name(int preset){
        if(preset==CUSTOM)return "CUSTOM";
        if(preset==LOW)return "LOW END";
        return small?"AUTO (LOW)":g99?"AUTO (G99)":tuned?"AUTO (MALI)":"AUTO";
    }
    static final class Choice {
        final int ram,mode;
        final boolean fast,replay;
        Choice(int ram,boolean fast,boolean replay,int mode){
            this.ram=ram;this.fast=fast;this.replay=replay;
            this.mode=mode>=0 && mode<MODES.length?mode:0;
        }
    }
    Choice recommended(int preset){
        if(lightweight(preset))return new Choice(total<3200?128:256,false,tuned && !small,1);
        if(tuned)return new Choice(0,false,true,1);
        return new Choice(0,true,false,0);
    }
    int limit(long available,boolean pressure,int choice){
        // Spare buffers stay in RAM and Android cannot swap them out. A Galaxy A14 was closed for low memory twice.
        if(small)return 64;
        if(pressure || available<1024 || total<3200)return 128;
        int budget=total<5500 || available<1536 ? 256 : total>=7000 && available>=2304 ? 512 : 384;
        if(choice==0)return budget;
        return Math.min(choice,available<1536?256:640);
    }
    static boolean threaded(Choice choice,int cap){return choice.replay && cap>=256;}
    boolean singleWorker(int preset,int cap){return lightweight(preset)||small||cap<=128;}
}
