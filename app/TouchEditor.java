package xyz.signalis.meow;

import android.graphics.*;
import android.view.*;
import android.widget.Toast;
import java.io.*;
import java.util.*;

final class TouchEditor extends MenuScreen {
    private static final List<String> BUTTONS=Arrays.asList("a","b","x","y","ls","rs","l","r","zl","zr","plus","minus");
    private static final class Sprite {
        final Rect src;
        final float ox,oy;
        Sprite(String[] r){
            int x=Integer.parseInt(r[5]),y=Integer.parseInt(r[6]);
            src=new Rect(x,y,x+Integer.parseInt(r[7]),y+Integer.parseInt(r[8]));
            ox=Float.parseFloat(r[9]);oy=Float.parseFloat(r[10]);
        }
    }
    private static final class Key {
        final String id,label;
        final int bit;
        final float anchor,x,y,width,height;
        final List<Sprite> sprites=new ArrayList<>();
        int u=-1,v=-1,size=1000;
        boolean hidden;
        float cx,cy,dx,dy;
        Key(String[] row){
            id=row[1];label=row[9].equals("~")?id.replace('_',' ').toUpperCase(Locale.ROOT):row[9];
            int i=BUTTONS.indexOf(id);
            bit=i<0?0:1<<i;
            anchor=Float.parseFloat(row[3]);x=Float.parseFloat(row[4]);y=Float.parseFloat(row[5]);
            width=Float.parseFloat(row[6]);height=Float.parseFloat(row[7]);
        }
        void reset(){u=v=-1;size=1000;hidden=false;}
        void load(String[] row){
            try{
                int a=Integer.parseInt(row[2]),b=Integer.parseInt(row[3]),z=Integer.parseInt(row[4]);
                if(a>=0&&b>=0&&a<=10000&&b<=10000){u=a;v=b;}
                if(z>=500&&z<=2000)size=z;
                hidden=row.length>5&&row[5].equals("1")&&!id.equals("menu");
            }catch(NumberFormatException ignored){}
        }
    }
    private final List<Key> keys=new ArrayList<>();
    private final SettingsScreen parent;
    private final File root;
    private final String layout,original;
    private final int oldMask;
    private final Bitmap atlas;
    private final Paint image=new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF rect=new RectF();
    private int selected=3,mask,pointer=-1;
    private float px,py,pw,ph,offsetX,offsetY,scale;
    private final Cell mode,visibility,cycle;
    TouchEditor(Launcher a,SettingsScreen owner)throws IOException{
        super(a,"TOUCH EDITOR");accent=GAME;parent=owner;root=new File(a.getFilesDir(),"nx2a");
        android.util.DisplayMetrics m=a.getResources().getDisplayMetrics();
        layout=m.widthPixels>=1.9f*m.heightPixels?"phone":"tablet";
        try(InputStream s=a.getAssets().open("overlay/"+layout+".png")){atlas=BitmapFactory.decodeStream(s);}
        if(atlas==null)throw new IOException();
        for(String[] r:rows("layout"))if(r[0].equals(layout))keys.add(new Key(r));
        for(String[] r:rows("theme"))if(r[0].equals("sprite") && r[1].equals(layout) && !r[4].equals("held"))
            for(Key k:keys)if(k.id.equals(r[2]))k.sprites.add(new Sprite(r));
        for(String line:PadOptions.layout(root,layout).split("\\r?\\n")){
            String[] r=line.split(",");
            if(r.length>=5&&r[0].equals("ui="+layout))for(Key k:keys)if(k.id.equals(r[1]))k.load(r);
        }
        mask=oldMask=InputConfig.prefs(a).getInt("toggles",0)&4095;original=serialize();
        cycle=new Cell(.75f,.146f,.25f,.124f,"Next",false,()->{selected=(selected+1)%keys.size();refresh();});
        cycle.option=0;
        new Cell(.75f,.342f,.115f,.125f,"-",false,()->resize(-100));
        new Cell(.885f,.342f,.115f,.125f,"+",false,()->resize(100));
        mode=new Cell(.75f,.473f,.25f,.119f,"Mode",false,()->{mask^=key().bit;refresh();});
        mode.option=1;
        visibility=new Cell(.75f,.605f,.25f,.119f,"Visibility",false,()->{key().hidden=!key().hidden;refresh();});
        visibility.option=2;
        new Cell(0,.841f,.297f,.118f,"BACK",false,this::close);
        new Cell(.3515f,.841f,.297f,.118f,"RESET",false,()->{for(Key k:keys)k.reset();mask=0;refresh();});
        new Cell(.703f,.841f,.297f,.118f,"APPLY",false,this::save);
        refresh();
    }
    private List<String[]> rows(String name)throws IOException{
        List<String[]> lines=new ArrayList<>();
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(activity.getAssets().open("overlay/"+name+".tsv"),"UTF-8"))){
            for(String s;(s=reader.readLine())!=null;)lines.add(s.split("\t"));
        }
        return lines;
    }
    private String serialize(){
        StringBuilder text=new StringBuilder();
        for(Key k:keys)if(k.u>=0||k.hidden||k.size!=1000)
            text.append("ui=").append(layout).append(',').append(k.id).append(',').append(k.u).append(',')
                .append(k.v).append(',').append(k.size).append(',').append(k.hidden?1:0).append('\n');
        return text.toString();
    }
    private void save(){
        try{
            PadOptions.saveLayout(root,layout,serialize());
            if(!InputConfig.prefs(activity).edit().putInt("toggles",mask).commit())throw new IOException();
            activity.open(parent);
        }catch(IOException e){Toast.makeText(activity,"Could not save layout",Toast.LENGTH_SHORT).show();}
    }
    @Override void close(){
        if(mask==oldMask&&serialize().equals(original))activity.open(parent);
        else activity.confirm("DISCARD CHANGES","Leave without saving touch controls?","DISCARD",()->activity.open(parent));
    }
    @Override boolean outlined(Cell cell){return true;}
    @Override void nudge(float x,float y){move(key(),key().cx+x*ph*.012f,key().cy+y*ph*.012f);}
    @Override void shoulder(int delta){selected=Math.floorMod(selected+delta,keys.size());refresh();}
    private Key key(){return keys.get(selected);}
    private void refresh(){
        Key k=key();
        cycle.setContentDescription(k.label+", next control");
        mode.setEnabled(k.bit!=0);
        mode.setContentDescription((mask&k.bit)!=0?"Toggle":"Hold");
        visibility.setEnabled(!k.id.equals("menu"));
        visibility.setContentDescription(k.hidden?"Hidden":"Visible");
        invalidate();
    }
    private void resize(int delta){
        Key k=key();k.size=Math.max(500,Math.min(2000,k.size+delta));position(k);
        if(k.cx<px+k.dx||k.cx>px+pw-k.dx||k.cy<py+k.dy||k.cy>py+ph-k.dy)move(k,k.cx,k.cy);
        invalidate();
    }
    private void position(Key k){
        k.cx=px+(k.u>=0?pw*k.u/10000f:k.anchor*pw+k.x*ph*(k.anchor==.5f?1:scale));
        k.cy=py+ph*(k.v>=0?k.v/10000f:k.anchor==.5f?k.y*scale:1-(1-k.y)*scale);
        k.dx=k.width*ph*scale*k.size/2000f;k.dy=k.height*ph*scale*k.size/2000f;
    }
    private void move(Key k,float x,float y){
        k.u=Math.round(10000*Math.max(k.dx,Math.min(pw-k.dx,x-px))/pw);
        k.v=Math.round(10000*Math.max(k.dy,Math.min(ph-k.dy,y-py))/ph);
        invalidate();
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            float x=e.getX()-left,y=e.getY(),best=Float.MAX_VALUE;
            for(int i=0;i<keys.size();i++){
                Key k=keys.get(i);
                float dx=x-k.cx,dy=y-k.cy;
                if(Math.abs(dx)>Math.max(k.dx,.052f*ph)||Math.abs(dy)>Math.max(k.dy,.052f*ph))continue;
                if(dx*dx+dy*dy<best){best=dx*dx+dy*dy;selected=i;}
            }
            if(best==Float.MAX_VALUE)return false;
            pointer=e.getPointerId(0);offsetX=x-key().cx;offsetY=y-key().cy;refresh();
        }else if(action==MotionEvent.ACTION_MOVE){
            int i=e.findPointerIndex(pointer);
            if(i>=0)move(key(),e.getX(i)-left-offsetX,e.getY(i)-offsetY);
        }else if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_UP||
            (action==MotionEvent.ACTION_POINTER_UP&&e.getPointerId(e.getActionIndex())==pointer))pointer=-1;
        return true;
    }
    /** A small picture of the saved layout for the Controls tab. Without the gamepad only the pause button is left. */
    void mini(Canvas c,float x,float y,float width,float aspect,int opacity,boolean gamepad){
        px=x;py=y;pw=width;ph=width/aspect;
        scale=Math.min(1,aspect/(layout.equals("phone")?2.06f:1.56f));
        for(Key k:keys){
            boolean menu=k.id.equals("menu");
            if(k.hidden||!gamepad&&!menu)continue;
            position(k);
            float unit=ph/308*scale*k.size/1000f;
            image.setAlpha(Math.max(menu?150:0,opacity*255/100));
            for(Sprite s:k.sprites){
                float a=k.cx+s.ox*unit,b=k.cy+s.oy*unit;
                rect.set(a,b,a+s.src.width()*unit/3,b+s.src.height()*unit/3);
                c.drawBitmap(atlas,s.src,rect,image);
            }
        }
    }
    @Override void drawContent(Canvas c){
        float aspect=getWidth()/h;
        ph=Math.min(.59f*h,.72f*w/aspect);pw=ph*aspect;px=(.72f*w-pw)/2;py=.435f*h-ph/2;
        scale=Math.min(1,aspect/(layout.equals("phone")?2.06f:1.56f));
        block(c,px,py,px+pw,py+ph,0xff191516);
        float edge=Math.min(pw/2,ph*8/9);
        block(c,.36f*w-edge,py,.36f*w+edge,py+ph,0xff292222);
        RectF shown=new RectF();
        for(Key k:keys){
            position(k);
            float unit=ph/308*scale*k.size/1000f;
            image.setAlpha(k.hidden?55:k==key()?255:170);
            for(Sprite s:k.sprites){
                float x=k.cx+s.ox*unit,y=k.cy+s.oy*unit;
                rect.set(x,y,x+s.src.width()*unit/3,y+s.src.height()*unit/3);
                c.drawBitmap(atlas,s.src,rect,image);
                if(k==key())shown.union(rect);
            }
        }
        Key k=key();
        p.setColor(BLUE);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(.003f*h);
        // Around the picture of the control. Its touch area is larger.
        if(shown.isEmpty())shown.set(k.cx-k.dx,k.cy-k.dy,k.cx+k.dx,k.cy+k.dy);
        c.drawRect(shown,p);
        bar(c,k.label+"  >",.75f*w,.208f*h,.25f*w,true);
        print(c,"Size   "+k.size/10+"%",.875f*w,.306f*h,.05f,.245f*w,BLUE,Paint.Align.CENTER);
        if(mode.isEnabled())bar(c,(mask&k.bit)!=0?"TOGGLE":"HOLD",.75f*w,.532f*h,.25f*w,(mask&k.bit)!=0);
        else print(c,"Fixed input",.875f*w,.532f*h,.047f,.24f*w,BLUE,Paint.Align.CENTER);
        if(visibility.isEnabled())bar(c,k.hidden?"HIDDEN":"VISIBLE",.75f*w,.665f*h,.25f*w,k.hidden);
        else print(c,"Always visible",.875f*w,.665f*h,.045f,.24f*w,BLUE,Paint.Align.CENTER);
        print(c,pad?"Right stick moves. L and R cycle controls.":"Drag to move. Tap the name to cycle controls.",.5f*w,.787f*h,.045f,w,BLUE,Paint.Align.CENTER);
    }
}
