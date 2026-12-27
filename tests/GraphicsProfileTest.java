package xyz.signalis.meow;

public final class GraphicsProfileTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        GraphicsProfile realme=new GraphicsProfile("RMX3630","","",7691,false);
        GraphicsProfile chip=new GraphicsProfile("Other","MT6789","",6000,false);
        GraphicsProfile small=new GraphicsProfile("Other","","",3750,false);
        GraphicsProfile tiny=new GraphicsProfile("Other","","",2900,true);
        GraphicsProfile.Choice g=realme.recommended(0);
        check(g.mode==1 && g.replay && !g.fast && chip.g99);
        check(realme.limit(3797,false,g.ram)==512);
        check(realme.limit(800,false,512)==128 && !GraphicsProfile.threaded(g,128));
        check(realme.limit(3500,true,640)==128);
        check(small.lightweight(0) && small.singleWorker(0,256) && !small.recommended(0).replay);
        check(small.limit(1700,false,640)==64 && small.limit(1700,false,0)==64 && tiny.recommended(0).ram==128);
        check(realme.lightweight(1) && !realme.lightweight(2));
        GraphicsProfile a26=new GraphicsProfile("SM-A266B","s5e8835","erd8835",5427,false);
        GraphicsProfile adreno=new GraphicsProfile("CPH2767","SM8845","canoe",11000,false);
        check(a26.tuned && a26.g68 && !a26.g99 && a26.recommended(0).mode==1 && !a26.recommended(0).fast);
        check(a26.recommended(1).replay && GraphicsProfile.threaded(a26.recommended(1),a26.limit(1700,false,256)));
        check(!adreno.tuned && !adreno.g68 && adreno.recommended(0).mode==0 && !adreno.recommended(1).replay);
        check(realme.tuned && !realme.g68);
        GraphicsProfile a14=new GraphicsProfile("SM-A145R","MT6769V/CT","mt6768",3600,false);
        GraphicsProfile a05s=new GraphicsProfile("SM-A057F","SM6225","qcom",3500,false);
        check(a14.tuned && a14.small && !a14.g68 && a14.recommended(0).mode==1 && a14.limit(900,true,256)==64);
        check(!a05s.tuned && a05s.small && !realme.small && !a26.small);
        check(!GraphicsProfile.threaded(new GraphicsProfile.Choice(256,false,true,1),a14.limit(1700,false,256)));
        String map=PadBindings.DEFAULT;
        check(PadBindings.valid(map) && !PadBindings.valid(map+"1"));
        for(int i=0;i<16;i++){
            check(PadBindings.targets(map,1<<i)==(1<<i));
            check(PadBindings.targets(PadBindings.bind(map,i,-1),1<<i)==0);
            for(int j=0;j<16;j++){
                String remap=PadBindings.bind(map,i,j);
                check(PadBindings.valid(remap));
                check(PadBindings.targets(remap,1<<j)==(1<<i));
                check(PadBindings.label(remap,i).equals(PadBindings.SOURCE[j]));
            }
        }
        check(PadBindings.axes(.5f,.5f,.5f,-.5f)==0);
        check(PadBindings.axes(.6f,1,-1,1)==(256|512|4096|32768));
        System.out.println("G99, low RAM, memory pressure, all 256 bindings and axis thresholds passed.");
    }
}
