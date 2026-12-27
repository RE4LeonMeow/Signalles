package xyz.signalis.meow;

import android.graphics.*;
import android.view.*;
import android.widget.Toast;
import static android.view.KeyEvent.*;

/** One list: the game's button on the left, the button of the player's controller on the right. */
final class ControllerEditor extends MenuScreen {
    private static final int[] KEYS={KEYCODE_BUTTON_B,KEYCODE_BUTTON_A,KEYCODE_BUTTON_Y,KEYCODE_BUTTON_X,
        KEYCODE_BUTTON_THUMBL,KEYCODE_BUTTON_THUMBR,KEYCODE_BUTTON_L1,KEYCODE_BUTTON_R1,
        KEYCODE_BUTTON_L2,KEYCODE_BUTTON_R2,KEYCODE_BUTTON_START,KEYCODE_BUTTON_SELECT,
        KEYCODE_DPAD_LEFT,KEYCODE_DPAD_UP,KEYCODE_DPAD_RIGHT,KEYCODE_DPAD_DOWN};
    private static final String[] STICKS={"SWAP STICKS","INVERT LEFT STICK","INVERT RIGHT STICK"};
    private static final int VISIBLE=8;
    private static final float TOP=.176f,STEP=.0775f,WIDE=.575f;
    final SettingsScreen parent;
    private final String original;
    private String map;
    private int waiting=-1,keys,axes,first,selected;
    private float dragFrom;
    ControllerEditor(Launcher a,SettingsScreen owner){
        super(a,"CONTROLLER");accent=GAME;
        parent=owner;map=original=InputConfig.map(a);populate();
    }
    private int rows(){return waiting<0?16+STICKS.length:16;}
    private String name(int row){
        if(waiting>=0)return PadBindings.SOURCE[row].toUpperCase(java.util.Locale.ROOT);
        return row<16?PadBindings.TARGET[row].toUpperCase(java.util.Locale.ROOT):STICKS[row-16];
    }
    private String value(int row){
        if(waiting>=0)return "";
        return row<16?PadBindings.label(map,row):map.charAt(row)=='1'?"ON":"OFF";
    }
    private void populate(){
        removeAllViews();
        for(int i=0;i<VISIBLE;i++){
            int slot=i;
            Cell cell=new Cell(0,TOP+i*STEP-STEP*.5f,WIDE,STEP,"",false,()->pick(first+slot));
            cell.option=i;
            cell.setOnLongClickListener(v->{selected=first+slot;extra();return true;});
        }
        if(waiting<0){
            new Cell(0,.841f,.297f,.118f,"BACK",false,this::close);
            new Cell(.3515f,.841f,.297f,.118f,"RESTORE DEFAULTS",false,()->{map=PadBindings.DEFAULT;show(first);});
            new Cell(.703f,.841f,.297f,.118f,"APPLY",false,()->{
                if(InputConfig.prefs(activity).edit().putString("bindings",map).commit())activity.open(parent);
                else Toast.makeText(activity,"Could not save bindings",Toast.LENGTH_SHORT).show();
            });
        }else{
            new Cell(0,.841f,.44f,.118f,"CANCEL",false,this::close);
            new Cell(.56f,.841f,.44f,.118f,"CLEAR",false,()->bind(-1));
        }
        show(first);
    }
    /** The cells are places on the screen, "first" is the row in the top one. */
    private void show(int row){
        first=Math.max(0,Math.min(row,rows()-VISIBLE));
        for(int i=0;i<getChildCount();i++){
            Cell cell=(Cell)getChildAt(i);
            if(cell.option<0)continue;
            int at=first+cell.option;
            cell.setSelected(at==selected);
            cell.setContentDescription(waiting<0?name(at)+", "+value(at):name(at));
        }
        invalidate();
    }
    private void select(int row){
        selected=Math.max(0,Math.min(row,rows()-1));
        show(selected<first?selected:selected>=first+VISIBLE?selected-VISIBLE+1:first);
    }
    private void pick(int row){
        if(waiting>=0){bind(row);return;}
        select(row);
        if(row>=16){
            char[] m=map.toCharArray();m[row]=m[row]=='1'?'0':'1';map=new String(m);show(first);
        }else{waiting=row;first=selected=0;populate();}
    }
    private void bind(int source){
        map=PadBindings.bind(map,waiting,source);
        list();
    }
    /** Back from the question to the row it was about. */
    private void list(){
        int row=waiting;waiting=-1;cursor=null;selected=row;first=row-VISIBLE/2;
        populate();place();
    }
    boolean waiting(){return waiting>=0;}
    @Override void focusOption(int slot){select(first+slot);}
    @Override boolean outlined(Cell cell){return cell.option<0;}
    @Override Cell first(){
        for(int i=0;i<getChildCount();i++)if(((Cell)getChildAt(i)).option==selected-first)return (Cell)getChildAt(i);
        return super.first();
    }
    @Override boolean turn(int slot,int delta){
        if(waiting>=0||first+slot<16)return false;
        pick(first+slot);return true;
    }
    @Override void move(int dx,int dy){
        if(dy!=0 && cursor!=null && cursor.option>=0){
            int slot=cursor.option+dy,row=first+slot;
            if((slot<0||slot>=VISIBLE) && row>=0 && row<rows()){select(row);return;}
        }
        super.move(dx,dy);
    }
    @Override void extra(){if(waiting<0&&selected<16){map=PadBindings.bind(map,selected,-1);show(first);}}
    @Override void close(){
        if(waiting>=0){list();return;}
        if(map.equals(original))activity.open(parent);
        else activity.confirm("DISCARD CHANGES","Leave without saving bindings?","DISCARD",()->activity.open(parent));
    }
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN)dragFrom=e.getY();
        return e.getActionMasked()==MotionEvent.ACTION_MOVE && Math.abs(e.getY()-dragFrom)>STEP*h*.5f;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN)dragFrom=e.getY();
        int moved=(int)((dragFrom-e.getY())/(STEP*h));
        if(moved!=0){dragFrom-=moved*STEP*h;show(first+moved);}
        return true;
    }
    boolean capture(KeyEvent e){
        if(!e.isFromSource(InputDevice.SOURCE_GAMEPAD)&&!e.isFromSource(InputDevice.SOURCE_JOYSTICK))return false;
        for(int i=0;i<KEYS.length;i++)if(e.getKeyCode()==KEYS[i]){
            if(e.getAction()==ACTION_UP)keys&=~(1<<i);
            else if(e.getAction()==ACTION_DOWN && e.getRepeatCount()==0){
                keys|=1<<i;
                if(waiting>=0)bind(i);
            }
            invalidate();return true;
        }
        return false;
    }
    boolean capture(MotionEvent e){
        if(!e.isFromSource(InputDevice.SOURCE_JOYSTICK))return false;
        int now=PadBindings.axes(Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER),e.getAxisValue(MotionEvent.AXIS_BRAKE)),
            Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER),e.getAxisValue(MotionEvent.AXIS_GAS)),
            e.getAxisValue(MotionEvent.AXIS_HAT_X),e.getAxisValue(MotionEvent.AXIS_HAT_Y));
        int pressed=now&~axes;
        if(now!=axes){axes=now;invalidate();}
        if(waiting>=0 && pressed!=0)bind(Integer.numberOfTrailingZeros(pressed));
        return true;
    }
    private static String device(){
        for(int id:InputDevice.getDeviceIds()){
            InputDevice d=InputDevice.getDevice(id);
            if(d!=null&&!d.isVirtual()&&d.supportsSource(InputDevice.SOURCE_GAMEPAD)&&d.hasKeys(KEYCODE_BUTTON_A)[0])
                return d.getName().replaceFirst("(?i) touchpad$",""); // A PlayStation controller is listed in parts.
        }
        return "none connected";
    }
    private void hint(Canvas c,String key,String text,float x,float y){
        float half=h*.025f;
        block(c,x,y-half,x+half*2,y+half,PAPER);
        print(c,key,x+half,y,.048f,half*2,INK,Paint.Align.CENTER);
        print(c,text,x+half*2+w*.012f,y,.05f,w*.14f,PAPER,Paint.Align.LEFT);
    }
    @Override void drawContent(Canvas c){
        int active=waiting<0?PadBindings.targets(map,axes|keys):axes|keys;
        for(int i=0;i<VISIBLE;i++){
            int row=first+i;
            float y=h*(TOP+i*STEP),half=STEP*h*.46f;
            boolean here=row==selected&&(!pad||cursor==null||cursor.option>=0),held=row<16&&(active&(1<<row))!=0;
            if(here){
                block(c,-left,y-half,w*WIDE,y+half,0xff211b19);
                Path mark=new Path();mark.moveTo(w*.028f,y);mark.lineTo(w*.028f-h*.022f,y-h*.02f);
                mark.lineTo(w*.028f-h*.022f,y+h*.02f);mark.close();
                p.setColor(BLUE);p.setStyle(Paint.Style.FILL);c.drawPath(mark,p);
            }
            if(held)block(c,w*.04f,y-half,w*WIDE,y+half,PAPER);
            print(c,name(row),w*.05f,y,.062f,w*.31f,held?INK:here?PAPER:accent,Paint.Align.LEFT);
            String value=value(row);
            print(c,value,w*(WIDE-.025f),y,.06f,w*.2f,held?INK:value.equals("None")||value.equals("OFF")?0xff7d7672:BLUE,Paint.Align.RIGHT);
        }
        float top=h*(TOP-STEP*.42f),tall=h*STEP*(VISIBLE-.16f),bar=w*(WIDE+.012f);
        block(c,bar,top,bar+w*.005f,top+tall,0xff3a3532);
        block(c,bar-w*.002f,top+tall*first/rows(),bar+w*.007f,top+tall*(first+VISIBLE)/rows(),accent);

        float x=w*.64f,mid=w*.82f,edge=Math.max(1,h*.0035f),y=h*.262f,b=h*.545f;
        print(c,"DEVICE:  "+device(),mid,h*.212f,.052f,w*.36f,PAPER,Paint.Align.CENTER);
        block(c,x,y,w,b,accent);block(c,x+edge,y+edge,w-edge,b-edge,0xff120d0c);
        String[] help=waiting>=0?new String[]{"Press a button on your","controller for "+PadBindings.TARGET[waiting].toUpperCase(java.util.Locale.ROOT)+",","or pick it from the list."}:
            selected>=16?new String[]{"Turns this on or off for","every controller."}:
            new String[]{"Pick a game button, then","press a button on your","controller. Hold to clear."};
        for(int i=0;i<help.length;i++)
            print(c,help[i],x+w*.02f,y+h*(.066f+.075f*i),.056f,w*.325f,PAPER,Paint.Align.LEFT);
        if(pad&&waiting<0){
            hint(c,"A","Change",x,h*.615f);hint(c,"X","Clear",x+w*.19f,h*.615f);hint(c,"B","Back",x,h*.69f);
        }
    }
}
