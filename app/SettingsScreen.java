package xyz.signalis.meow;

import android.content.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.Arrays;

final class SettingsScreen extends MenuScreen {
    private static final int[] LIMITS=GraphicsProfile.LIMITS;
    private static final String[] TABS={"DISPLAY","GRAPHICS","CONTROLS","LOGS"};
    private final File root;
    private final SharedPreferences prefs;
    private GraphicsOptions config;
    private final int[] saved,value;
    private final int auto;
    private int tab=1,selected=8;
    private String message="";
    private final String[] names={"Frame Target","FPS Counter","Graphics Cache","Render Thread","Show Gamepad","Opacity","Vibration","Renderer","Preset","Render Scale","Lighting Precision","Shadow Resolution"};
    private final String[] notes={
        "60 FPS is experimental. Select 30 for a lower target.",
        "Show frame timing during play. Customize the counter in Pause.",
        "Spare buffers only. Low available memory may reduce this limit.",
        "Uses a separate 32 MiB command queue with at least 256 MiB of cache.",
        "The pause button stays visible when the gamepad is hidden.",
        "Lower values make the gamepad more transparent.",
        "Controls vibration for touch input and game events.","",
        "Auto detects your phone. Low End saves memory. Custom keeps manual choices.",
        "720p is the default. Lower values save GPU time.",
        "8-bit tests lower precision for glow only. Use Original if colors change.",
        "Lower shadow map resolution softens shadows. Screen resolution stays the same."};
    private static final int[][] GROUPS={{0,1,9},{8,2,3,7,10,11},{4,5,6}};
    SettingsScreen(Launcher a)throws IOException{
        super(a,"SETTINGS");accent=GAME;root=new File(a.getFilesDir(),"nx2a");
        prefs=GraphicsOptions.prefs(a);
        config=new GraphicsOptions(a);
        auto=config.limit(0);
        int[] pad=PadOptions.load(root);
        if(!prefs.getBoolean("lightControls",false) && (pad[2]==30||pad[2]==45))pad[2]=20;
        value=new int[]{0,pad[0],0,0,pad[1],pad[2],pad[3],0,0,0,config.compactLighting?1:0,config.shadowIndex};
        choose(config.preset);
        if(config.docked)value[9]=GraphicsOptions.DOCKED;
        saved=value.clone();
        populate();
    }
    private void choose(int preset){
        GraphicsProfile.Choice choice=config.profile(preset);
        value[8]=preset;
        value[0]=choice.fast?1:0;
        value[2]=Math.max(0,Arrays.binarySearch(LIMITS,choice.ram));
        value[3]=choice.replay?1:0;
        value[7]=choice.mode;
        value[9]=preset==GraphicsProfile.CUSTOM&&config.docked?GraphicsOptions.DOCKED:config.scaleIndex(preset,prefs);
    }
    private boolean dirty(){return !Arrays.equals(saved,value);}
    void close(){
        if(!dirty()){activity.closeOptions();return;}
        activity.confirm("DISCARD CHANGES","Leave settings without applying your changes?","DISCARD",()->{});
    }
    private void save(){
        try{
            SharedPreferences.Editor edit=prefs.edit().putInt("preset",value[8])
                    .putBoolean("compactLighting",value[10]==1).putInt("shadowIndex",value[11]);
            if(value[8]==GraphicsProfile.CUSTOM)edit.putInt("ram",LIMITS[value[2]]).putBoolean("target60",value[0]==1)
                    .putBoolean("replay",value[3]==1).putInt("renderer",value[7]);
            int docked=value[9]==GraphicsOptions.DOCKED?1:0;
            if(value[8]==GraphicsProfile.CUSTOM&&docked==0)edit.putInt("scaleIndex",value[9]);
            if(!edit.commit())throw new IOException();
            if(value[1]!=saved[1]||value[4]!=saved[4]||value[5]!=saved[5]||value[6]!=saved[6]||value[9]!=saved[9])
                PadOptions.save(root,value[1],value[4],value[5],value[6],docked);
            // Another renderer is a new try for a phone on safer graphics.
            if(value[7]!=saved[7])SafeStart.reset(activity);
            config=new GraphicsOptions(activity);
            System.arraycopy(value,0,saved,0,value.length);
            message="Applied for next launch";
        }catch(IOException error){message="Could not save all settings";}
        invalidate();
    }
    private String label(int i){
        switch(i){
            case 0:return value[i]==1?"60 FPS":"30 FPS";
            case 2:return value[i]==0?"AUTO ("+auto+" MiB)":LIMITS[value[i]]+" MiB";
            case 7:return GraphicsOptions.MODES[value[i]];
            case 8:return config.device.name(value[8]);
            case 9:return new String[]{"1x  /  720p","0.75x  /  540p","0.625x  /  450p","0.5x  /  360p","DOCKED  /  1080p"}[value[9]];
            case 5:return value[i]+"%";
            case 10:return value[i]==1?"8-BIT  /  TEST":"ORIGINAL  /  16-BIT";
            case 11:return value[i]==0?"ORIGINAL  /  100%":GraphicsOptions.SHADOWS[value[i]]+"%";
            default:return value[i]==1?"ON":"OFF";
        }
    }
    @Override void focusOption(int index){selected=index;refresh();}
    @Override void change(int i,int delta){
        selected=i;message="";
        if(i==0||i==2||i==3||i==7||i==9)value[8]=GraphicsProfile.CUSTOM;
        if(i==8)choose(Math.floorMod(value[8]+delta,3));
        else if(i==9)value[i]=Math.floorMod(value[i]+delta,GraphicsOptions.HEIGHTS.length);
        else if(i==11)value[i]=Math.floorMod(value[i]+delta,GraphicsOptions.SHADOWS.length);
        else if(i==2)value[i]=Math.floorMod(value[i]+delta,LIMITS.length);
        else if(i==7)value[i]=Math.floorMod(value[i]+delta,GraphicsOptions.MODES.length);
        else if(i==5)value[i]=20+Math.floorMod(value[i]-20+delta*5,65);
        else value[i]=1-value[i];
        refresh();
    }
    private void refresh(){
        for(int i=0;i<getChildCount();i++){
            Cell b=(Cell)getChildAt(i);
            if(b.option>=0)b.setContentDescription(names[b.option]+", "+label(b.option)+", "+(b.back?"previous":"next"));
            b.invalidate();
        }
        invalidate();
    }
    @Override boolean turn(int option,int delta){change(option,delta);return true;}
    @Override void shoulder(int delta){show(Math.floorMod(tab+delta,TABS.length));place();}
    @Override void start(){save();}
    /** The log has its own page and comes back to this tab. */
    private void show(int index){
        if(index==3){activity.logs(this);return;}
        tab=index;selected=GROUPS[index][0];populate();
    }
    private float rowStep(){return tab==1?.092f:.118f;}
    private float rowY(int row){return (tab==1?.254f:.267f)+row*rowStep();}
    private void touchEditor(){
        try{activity.open(new TouchEditor(activity,this));}
        catch(IOException error){message="Could not load touch layout";invalidate();}
    }
    private void populate(){
        removeAllViews();
        for(int i=0;i<TABS.length;i++){
            int index=i;
            new Cell(.001f+i*.25f,.093f,.248f,.105f,TABS[i],i==tab,()->show(index));
        }
        int row=0;
        for(int i:GROUPS[tab]){
            float hit=tab==1?.091f:.116f;
            float top=rowY(row++)-hit/2;
            Cell prev=new Cell(.04f,top,.395f,hit,"",false,()->change(i,-1));
            Cell next=new Cell(.435f,top,.244f,hit,"",false,()->change(i,1));
            prev.option=next.option=i;prev.back=true;
        }
        if(tab==2){
            new Cell(.025f,.641f,.45f,.13f,"TOUCH EDITOR",false,this::touchEditor);
            new Cell(.525f,.641f,.45f,.13f,"CONTROLLER EDITOR",false,()->activity.open(new ControllerEditor(activity,this)));
        }
        new Cell(0,.841f,.297f,.118f,"DONE",false,this::close);
        new Cell(.3515f,.841f,.297f,.118f,"DEFAULTS",false,()->{
            choose(GraphicsProfile.AUTO);value[1]=0;value[4]=1;value[5]=20;value[6]=1;value[10]=value[11]=0;message="";refresh();
        });
        new Cell(.703f,.841f,.297f,.118f,"APPLY",false,this::save);
        refresh();
    }
    private void triangle(Canvas c,float x,float y,int sign,int color){
        Path tri=new Path();tri.moveTo(x,y);tri.lineTo(x+sign*h*.016f,y-h*.017f);
        tri.lineTo(x+sign*h*.016f,y+h*.017f);tri.close();p.setColor(color);p.setStyle(Paint.Style.FILL);c.drawPath(tri,p);
    }
    @Override void drawContent(Canvas c){
        int row=0;
        for(int i:GROUPS[tab]){
            float y=h*rowY(row++);
            boolean hot=selected==i&&(!pad||cursor==null||cursor.option>=0);
            float half=.045f;
            if(hot)block(c,-left,y-h*half,w+left,y+h*half,0xff191918);
            print(c,names[i],w*.298f,y,.065f,w*.28f,hot?PAPER:accent,Paint.Align.RIGHT);
            int edge=hot?PAPER:0xff706964;
            block(c,w*.35f,y-h*.036f,w*.63f,y+h*.036f,edge);
            float stroke=Math.max(1,h*.0024f);
            block(c,w*.35f+stroke,y-h*.036f+stroke,w*.63f-stroke,y+h*.036f-stroke,INK);
            String text=label(i);
            print(c,text,w*.49f,y,.062f,w*.26f,text.equals("OFF")?0xff7d7672:BLUE,Paint.Align.CENTER);
            triangle(c,w*.333f,y,1,edge);triangle(c,w*.647f,y,-1,edge);
        }
        if(tab==2)controls(c);else output(c);
        String hint=notes[selected];
        if(selected==3 && value[3]==1 && config.limit(LIMITS[value[2]])<256)
            hint="Render thread will stay off until the buffer budget reaches 256 MiB.";
        if(selected==9 && value[9]==GraphicsOptions.DOCKED)
            hint="Renders in 1080p like a docked Switch. Cleaner edges, uses more GPU.";
        if(selected==7){
            switch(value[7]){
                case 0:hint="Original 0.8 presentation. Use if the image or controls look wrong.";break;
                case 1:hint="Combine the game, controls and screen rotation in one pass.";break;
                case 2:hint="Experimental draw batching. Check for broken effects or missing objects.";break;
                case 3:hint="Record GPU pass timings in Logs. Profiling adds overhead.";break;
            }
        }
        print(c,hint,0,h*.803f,.05f,w,0xffc7bbb4,Paint.Align.LEFT);
        print(c,message.isEmpty()&&dirty()?"You have unapplied settings.":message,w,h*.967f,.042f,w,accent,Paint.Align.RIGHT);
        shoulders(c);
    }
    private TouchEditor preview;
    /** The layout can change in the Touch Editor, so it is read again when this screen comes back. */
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();preview=null;phone=null;}
    private String[] phone;
    /** What decides the speed on this phone right now. Read once each time the screen opens. */
    private String[] phone(){
        if(phone!=null)return phone;
        android.os.PowerManager power=activity.getSystemService(android.os.PowerManager.class);
        android.app.ActivityManager.MemoryInfo m=new android.app.ActivityManager.MemoryInfo();
        activity.getSystemService(android.app.ActivityManager.class).getMemoryInfo(m);
        int heat=power.getCurrentThermalStatus();
        String driver=Drivers.label(activity);
        return phone=new String[]{driver.startsWith("System")?"System":driver,
            String.format(java.util.Locale.ROOT,"%.1f of %.1f GB",m.availMem/1073741824f,m.totalMem/1073741824f),
            power.isPowerSaveMode()?"ON":"OFF",heat==0?"NORMAL":heat<3?"WARM":"HOT"};
    }
    /** The touch controls as they look over the game with the opacity on the left. */
    private void controls(Canvas c){
        if(preview==null)try{preview=new TouchEditor(activity,this);}catch(IOException e){return;}
        float aspect=getWidth()/h,wide=Math.min(w*.29f,h*.32f*aspect),tall=wide/aspect,x=w*.845f-wide/2,y=h*.235f,line=Math.max(1,h*.0024f);
        block(c,x-line,y-line,x+wide+line,y+tall+line,accent);block(c,x,y,x+wide,y+tall,0xff120d0c);
        preview.mini(c,x,y,wide,aspect,value[5],value[4]==1);
        print(c,value[4]==1?"Touch Controls":"Gamepad Hidden",w*.845f,y+tall+h*.046f,.054f,w*.25f,accent,Paint.Align.CENTER);
    }
    private void output(Canvas c){
        int height=GraphicsOptions.HEIGHTS[value[9]];
        String[] names={"Picture","Driver","Free RAM","Power saving","Heat"},now=phone();
        float line=Math.max(1,h*.0024f),x=w*.7f,r=w*.99f,y=h*.235f,step=h*.062f,b=y+step*names.length+h*.02f;
        block(c,x-line,y-line,r+line,b+line,accent);block(c,x,y,r,b,0xff120d0c);
        for(int i=0;i<names.length;i++){
            String text=i==0?(height*16/9)+" x "+height:now[i-1];
            float mid=y+h*.01f+step*(i+.5f);
            boolean bad=i==3&&text.equals("ON")||i==4&&text.equals("HOT");
            print(c,names[i],x+w*.012f,mid,.05f,w*.115f,0xffc7bbb4,Paint.Align.LEFT);
            print(c,text,r-w*.012f,mid,.05f,w*.145f,bad?accent:BLUE,Paint.Align.RIGHT);
        }
        print(c,"Your Phone",(x+r)/2,b+h*.046f,.054f,w*.25f,accent,Paint.Align.CENTER);
    }
}
