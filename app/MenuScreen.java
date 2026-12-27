package xyz.signalis.meow;

import android.content.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;

/** Shared landscape frame, navigation, typography and touch targets. */
abstract class MenuScreen extends ViewGroup {
    static final int PAPER=0xfffff8ed, INK=0xff0a0909, RED=0xfff96241, BLUE=0xff76c8d6;
    /** The red of the game's own settings screen. */
    static final int GAME=0xffec2b10;
    int accent=RED;
    /** True while a controller or keyboard moves the marker. A touch hides it. */
    static boolean pad;
    Cell cursor;
    final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    final Rect glyphs=new Rect();
    final Typeface font;
    final Launcher activity;

    float w,h,left;
    private boolean moving;
    private long pulse;
    private final Runnable tick=()->{
        if(moving&&isShown()){
            invalidate();
            for(int i=0;i<getChildCount();i++){
                View v=getChildAt(i);
                if(v instanceof Cell && ((Cell)v).option<0)v.invalidate();
            }
        }
    };
    private void animate(boolean active){
        moving=active && android.animation.ValueAnimator.areAnimatorsEnabled();
        removeCallbacks(tick);
        invalidate();
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);animate(focused && isShown());
    }
    @Override public void onVisibilityAggregated(boolean visible){
        super.onVisibilityAggregated(visible);animate(visible && hasWindowFocus());
    }
    @Override protected void onDetachedFromWindow(){
        animate(false);super.onDetachedFromWindow();
    }
    final String heading;
    MenuScreen(Launcher a,String title){
        super(a);activity=a;heading=title;
        setBackgroundColor(INK);setWillNotDraw(false);
        font=Typeface.createFromAsset(a.getAssets(),"font/Silver.ttf");
        setOnApplyWindowInsetsListener((v,i)->{
            cutout(v,i);return i;
        });
    }
    /** Keeps the page clear of the camera hole. */
    static void cutout(View v,WindowInsets i){
        DisplayCutout cut=i.getDisplayCutout();
        if(cut==null)v.setPadding(0,0,0,0);
        else v.setPadding(cut.getSafeInsetLeft(),cut.getSafeInsetTop(),cut.getSafeInsetRight(),cut.getSafeInsetBottom());
    }
    void close(){activity.closeOptions();}
    void focusOption(int index){}
    /** Left and right on a setting. False moves the marker instead. */
    boolean turn(int option,int delta){return false;}
    /** L and R. */
    void shoulder(int delta){}
    /** Start, and X. */
    void start(){}
    void extra(){}
    /** The right stick. */
    void nudge(float x,float y){}
    boolean outlined(Cell cell){return cell.option<0;}
    Cell first(){
        Cell best=null;
        for(int i=0;i<getChildCount();i++){
            if(!(getChildAt(i) instanceof Cell))continue;
            Cell cell=(Cell)getChildAt(i);
            if(!usable(cell))continue;
            if(cell.option>=0)return cell;
            if(best==null||cell.y>best.y||cell.y==best.y&&cell.x<best.x)best=cell;
        }
        return best;
    }
    private static boolean usable(Cell cell){return cell.isEnabled()&&!cell.back;}
    void point(Cell cell){
        cursor=cell;
        if(cell!=null&&cell.option>=0)focusOption(cell.option);
        invalidate();
        for(int i=0;i<getChildCount();i++)getChildAt(i).invalidate();
    }
    /** Keeps the marker on a cell that is still on this screen. */
    void place(){if(pad&&(cursor==null||cursor.getParent()!=this))point(first());}
    boolean marked(Cell cell){return pad&&cursor==cell;}
    void press(){if(cursor!=null&&cursor.getParent()==this)cursor.performClick();}
    void move(int dx,int dy){
        if(cursor==null||cursor.getParent()!=this){place();return;}
        if(dx!=0&&cursor.option>=0&&turn(cursor.option,dx))return;
        Cell best=null;float score=Float.MAX_VALUE;
        for(int i=0;i<getChildCount();i++){
            if(!(getChildAt(i) instanceof Cell))continue;
            Cell cell=(Cell)getChildAt(i);
            if(cell==cursor||!usable(cell))continue;
            float ax=(cell.x+cell.dx*.5f-cursor.x-cursor.dx*.5f)*w,ay=(cell.y+cell.dy*.5f-cursor.y-cursor.dy*.5f)*h;
            float forward=dx!=0?dx*ax:dy*ay;
            if(forward<h*.02f)continue;
            float gap=dx!=0?Math.abs(ay)-(cell.dy+cursor.dy)*.5f*h:Math.abs(ax)-(cell.dx+cursor.dx)*.5f*w;
            if(dx!=0&&gap>=-h*.01f)continue;
            // The nearest row wins, then the closest cell in it.
            float value=forward+Math.max(0,gap)*.1f+(dx!=0?Math.abs(ay):Math.abs(ax)*.05f);
            if(value<score){score=value;best=cell;}
        }
        if(best!=null)point(best);
    }
    static boolean controller(){
        for(int id:InputDevice.getDeviceIds()){
            InputDevice d=InputDevice.getDevice(id);
            if(d!=null&&!d.isVirtual()&&d.supportsSource(InputDevice.SOURCE_GAMEPAD)&&d.hasKeys(KeyEvent.KEYCODE_BUTTON_A)[0])return true;
        }
        return false;
    }
    /** L and R beside the tabs, as the game shows its keys there. */
    void shoulders(Canvas c){
        if(!pad&&!controller())return;
        float half=h*.022f,mid=h*.1455f;
        for(int i=0;i<2;i++){
            float x=i==0?-h*.036f:w+h*.036f;
            block(c,x-half,mid-half,x+half,mid+half,PAPER);
            print(c,i==0?"L":"R",x,mid,.045f,half*2,INK,Paint.Align.CENTER);
        }
    }
    void change(int index,int delta){}
    abstract void drawContent(Canvas c);
    final class Cell extends View {
        final float x,y,dx,dy;
        final boolean white;
        final String text;
        int option=-1;
        boolean back;
        Cell(float x,float y,float dx,float dy,String text,boolean white,Runnable action){
            super(activity);this.x=x;this.y=y;this.dx=dx;this.dy=dy;this.white=white;this.text=text;
            setContentDescription(text);setFocusable(false);setSelected(white);
            setOnClickListener(v->{pulse=android.os.SystemClock.uptimeMillis();action.run();});
            addView(this);
        }
        @Override public CharSequence getAccessibilityClassName(){return "android.widget.Button";}
        @Override protected void onDraw(Canvas c){
            float mid=getHeight()*.5f;
            boolean here=marked(this);
            if(option<0)bar(c,text,0,mid,getWidth(),isPressed()||here||white);
            if(here&&outlined(this)){
                // On the edge of the bar itself, see bar(). The touch area around it is taller.
                float e=h*.004f,half=h*.032f-e*.5f;
                p.setColor(BLUE);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(e);
                c.drawRect(e*.5f,mid-half,getWidth()-e*.5f,mid+half,p);p.setStyle(Paint.Style.FILL);
            }
        }
        @Override protected void drawableStateChanged(){super.drawableStateChanged();invalidate();}
    }
    @Override protected void onMeasure(int ws,int hs){
        int width=MeasureSpec.getSize(ws),height=MeasureSpec.getSize(hs);
        setMeasuredDimension(width,height);
        h=height;
        w=Math.min(width-2*Math.max(getPaddingLeft(),getPaddingRight())-width*.065f,h*1.73f);
        left=(width-w)*.5f;
        for(int i=0;i<getChildCount();i++){
            View child=getChildAt(i);
            if(!(child instanceof Cell)){
                child.measure(MeasureSpec.makeMeasureSpec(Math.round(w),MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(Math.round(h*.538f),MeasureSpec.EXACTLY));
                continue;
            }
            Cell b=(Cell)child;
            b.measure(MeasureSpec.makeMeasureSpec(Math.round(w*b.dx),MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(Math.round(h*b.dy),MeasureSpec.EXACTLY));
        }
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        for(int i=0;i<getChildCount();i++){
            View child=getChildAt(i);
            if(!(child instanceof Cell)){
                int x=Math.round(left),y=Math.round(h*.215f);
                child.layout(x,y,x+child.getMeasuredWidth(),y+child.getMeasuredHeight());continue;
            }
            Cell cell=(Cell)child;
            int x=Math.round(left+w*cell.x),y=Math.round(h*cell.y);
            cell.layout(x,y,x+cell.getMeasuredWidth(),y+cell.getMeasuredHeight());
        }
    }
    void block(Canvas c,float x,float y,float r,float b,int color){
        p.setColor(color);p.setStyle(Paint.Style.FILL);c.drawRect(x,y,r,b,p);
    }
    void print(Canvas c,String s,float x,float y,float size,float max,int color,Paint.Align align){
        p.setTypeface(font);p.setTextAlign(align);p.setStyle(Paint.Style.FILL);p.setColor(color);p.setTextSize(size*h);
        float measured=p.measureText(s);
        if(measured>max)p.setTextSize(p.getTextSize()*max/measured);
        // Silver has extra line space below the glyphs. Center the visible ink in each bar.
        p.getTextBounds(s,0,s.length(),glyphs);
        c.drawText(s,x,y-glyphs.exactCenterY(),p);
    }
    void bar(Canvas c,String label,float x,float mid,float width,boolean hot){
        long now=android.os.SystemClock.uptimeMillis();
        float kick=moving?Math.max(0,1-(now-pulse)/220f):0;
        float edge=h*(.0018f+kick*.003f);
        float top=mid-h*.032f,bottom=mid+h*.032f;
        block(c,x,top-edge,x+width,bottom,0x88fa3726);
        block(c,x,top,x+width,bottom+edge,0x8855c4d5);
        block(c,x,top,x+width,bottom,hot?PAPER:accent);
        if(moving){
            float y=top+(bottom-top)*((now%3100L)/3100f);
            block(c,x,y,x+width,y+h*.003f,hot?0x2858cde0:0x35ffe2c3);
        }
        float cx=x+width*.5f;
        print(c,label,cx-edge,mid,.059f,width*.92f,0x90721b16,Paint.Align.CENTER);
        print(c,label,cx+edge,mid,.059f,width*.92f,0x9056bfc7,Paint.Align.CENTER);
        print(c,label,cx,mid,.059f,width*.92f,INK,Paint.Align.CENTER);
        if(kick>0){
            float band=top+(1-kick)*(bottom-top);
            c.save();c.clipRect(x,band,x+width,band+h*.008f);
            print(c,label,cx+h*.009f*kick,mid,.059f,width*.92f,INK,Paint.Align.CENTER);
            c.restore();
        }
    }
    @Override protected void onDraw(Canvas c){
        c.save();c.translate(left,0);
        bar(c,heading,0,h*.063f,w,false);
        drawContent(c);
        c.restore();
    }
    @Override protected void dispatchDraw(Canvas c){
        super.dispatchDraw(c);
        float pitch=Math.max(2,Math.round(h/260f));
        for(float y=0;y<h;y+=pitch)block(c,0,y,getWidth(),y+pitch*.32f,0x35000000);
        if(moving&&isShown()){
            float y=(android.os.SystemClock.uptimeMillis()%10400L)/10400f*h;
            block(c,0,y,getWidth(),y+pitch*3,0x07efefef);
            removeCallbacks(tick);postDelayed(tick,55);
        }
    }
}
