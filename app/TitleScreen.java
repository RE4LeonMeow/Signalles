package xyz.signalis.meow;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;

/** Title card composed in window coordinates. The menu's entire row is touchable. */
final class TitleScreen extends FrameLayout {
    private final Bitmap wordmark,bar;
    private final Drawable art;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint lines=new Paint();
    private final Paint beam=new Paint();
    private final Paint credit=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ColorFilter red=new PorterDuffColorFilter(0xfffc3825,PorterDuff.Mode.SRC_IN);
    private final ColorFilter cyan=new PorterDuffColorFilter(0xff51d2e8,PorterDuff.Mode.SRC_IN);
    private final ColorFilter white=new PorterDuffColorFilter(0xfffffaf3,PorterDuff.Mode.SRC_IN);
    private long changedAt=SystemClock.uptimeMillis();
    private boolean moving;
    private final RectF rect=new RectF();
    private final Typeface silver;
    private final LinearLayout row;
    final TextView status;
    private int selected=0;
    private View donate;
    private float left,right;
    private static final String[] captions={"开始","导入","显卡驱动","设置","社交","致谢"};

    private static final String CREDIT="Signalles made by 4wu4 (RE4LeonMeow)";
    TitleScreen(Context c){
        super(c);
        setWillNotDraw(false);setBackgroundColor(Color.BLACK);
        art=background();
        art.setCallback(this);
        wordmark=BitmapFactory.decodeResource(getResources(),R.drawable.wordmark);
        bar=BitmapFactory.decodeResource(getResources(),R.drawable.bar);
        silver=Typeface.createFromAsset(c.getAssets(),"font/Silver.ttf");
        credit.setTypeface(silver);
        credit.setLetterSpacing(.07f);
        credit.setColor(bar.getPixel(bar.getWidth()/2,bar.getHeight()/2));
        row=new LinearLayout(c); row.setOrientation(LinearLayout.HORIZONTAL);addView(row);
        status=new TextView(c);status.setTypeface(silver);status.setTextColor(0xffbeb1ac);
        status.setLetterSpacing(.08f);status.setSingleLine();status.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setAutoSizeTextTypeUniformWithConfiguration(9,24,1,TypedValue.COMPLEX_UNIT_SP);
        addView(status);
        setOnApplyWindowInsetsListener((v,i)->{
            Insets cut=i.getInsets(WindowInsets.Type.displayCutout());
            setPadding(cut.left,cut.top,cut.right,cut.bottom);
            return i;
        });
    }
    @Override protected void onMeasure(int ws,int hs){
        int w=MeasureSpec.getSize(ws),h=MeasureSpec.getSize(hs);
        setMeasuredDimension(w,h);
        int pad=Math.max((int)(w*.071f),Math.max(getPaddingLeft(),getPaddingRight())+w/40);
        left=pad;right=w-pad;
        int width=MeasureSpec.makeMeasureSpec(w-pad*2,MeasureSpec.EXACTLY);
        row.measure(width,MeasureSpec.makeMeasureSpec((int)(h*.168f),MeasureSpec.EXACTLY));
        credit.setTextSize(Math.min(h*.047f,w*.026f));
        donate.measure(MeasureSpec.makeMeasureSpec((int)(h*.2f),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec((int)(h*.132f),MeasureSpec.EXACTLY));
        int remaining=Math.max(1,(int)(right-creditX()-credit.measureText(CREDIT)-w*.04f));
        status.measure(MeasureSpec.makeMeasureSpec(remaining,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec((int)(h*.052f),MeasureSpec.EXACTLY));
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
        int h=getHeight(), y=(int)(h*.688f);
        row.layout((int)left,y,(int)right,y+row.getMeasuredHeight());
        int foot=(int)(h*.932f),side=(int)(left+inset());
        donate.layout(side,(int)(h*.868f),side+donate.getMeasuredWidth(),(int)(h*.868f)+donate.getMeasuredHeight());
        status.layout((int)right-status.getMeasuredWidth(),foot,(int)right,foot+status.getMeasuredHeight());
    }
    private float inset(){return (right-left)/6*.037f;}
    private float creditX(){return left+inset()+donate.getMeasuredWidth()+getMeasuredHeight()*.035f;}
    private void select(int i){
        changedAt=SystemClock.uptimeMillis();
        selected=i;
        donate.setSelected(i==row.getChildCount());donate.invalidate();
        for(int j=0;j<row.getChildCount();j++) {
            View child=row.getChildAt(j);child.setSelected(i==j);child.invalidate();
        }
    }
    void move(int dx,int dy){
        int items=row.getChildCount();
        if(dy>0)select(items);
        else if(selected==items){if(dy<0)select(0);}
        else if(dx!=0)select(Math.floorMod(selected+dx,items));
    }
    void press(){(selected<row.getChildCount()?row.getChildAt(selected):donate).performClick();}
    /** A small bar of the menu's own kind in the corner. */
    void donate(Runnable click,Runnable held){
        donate=new View(getContext()){
            final Paint fill=new Paint(),type=new Paint(Paint.ANTI_ALIAS_FLAG);
            final Rect bounds=new Rect();
            final RectF box=new RectF();
            final ColorFilter light=new PorterDuffColorFilter(0xfffaf7f0,PorterDuff.Mode.SRC_IN);
            @Override protected void onDraw(Canvas canvas){
                int w=getWidth(),h=getHeight();
                boolean hot=isPressed()||isSelected();
                float ghost=h*(hot?.034f:.017f);
                box.set(ghost,h*.477f,w-ghost,h*.886f);
                echo(canvas,bar,box,fill,-ghost,0,red,110);
                echo(canvas,bar,box,fill,ghost,0,cyan,79);
                fill.setColorFilter(hot?light:null);
                canvas.drawBitmap(bar,null,box,fill);
                type.setTextAlign(Paint.Align.CENTER);
                type.setTypeface(Typeface.DEFAULT);type.setTextSize(h*.21f);type.setLetterSpacing(.08f);type.setColor(0xffed513e);
                canvas.drawText("《捐赠》",w*.5f,h*.37f,type);
                type.setTypeface(silver);type.setLetterSpacing(.12f);
                type.setTextSize(h*.394f);type.setColor(0xff140f0f);
                type.getTextBounds("DONATE",0,6,bounds);
                canvas.drawText("DONATE",w*.5f,box.centerY()-bounds.exactCenterY(),type);
            }
            @Override protected void drawableStateChanged(){super.drawableStateChanged();invalidate();}
            @Override public CharSequence getAccessibilityClassName(){return "android.widget.Button";}
        };
        donate.setContentDescription("Donate");donate.setFocusable(false);
        donate.setOnClickListener(v->click.run());
        Runnable wait=()->{if(donate.isPressed())held.run();};
        donate.setOnTouchListener((v,e)->{
            int touch=e.getActionMasked();
            if(touch==MotionEvent.ACTION_DOWN)v.postDelayed(wait,10000);
            else if(touch==MotionEvent.ACTION_UP||touch==MotionEvent.ACTION_CANCEL)v.removeCallbacks(wait);
            return false;
        });
        addView(donate);
    }
    private Drawable background(){
        try {
            Drawable d=ImageDecoder.decodeDrawable(ImageDecoder.createSource(getResources(),R.drawable.backgrounds));
            if(d instanceof AnimatedImageDrawable){
                ((AnimatedImageDrawable)d).setRepeatCount(AnimatedImageDrawable.REPEAT_INFINITE);
                android.util.Log.i("SignallesTest","Animated WebP loaded");
            }
            return d;
        }catch(java.io.IOException error){
            android.util.Log.w("SignallesTest","WebP fallback",error);
            return getContext().getDrawable(R.drawable.backgrounds);
        }
    }
    @Override protected boolean verifyDrawable(Drawable d){return d==art||super.verifyDrawable(d);}
    private void animate(boolean active){
        moving=active && android.animation.ValueAnimator.areAnimatorsEnabled();
        if(art instanceof AnimatedImageDrawable){
            AnimatedImageDrawable loop=(AnimatedImageDrawable)art;
            if(moving && !loop.isRunning())loop.start();
            else if(!moving && loop.isRunning())loop.stop();
        }
        invalidate();
    }
    @Override public void onVisibilityAggregated(boolean visible){
        super.onVisibilityAggregated(visible);
        animate(visible && hasWindowFocus());
    }
    @Override protected void onDetachedFromWindow(){
        animate(false);super.onDetachedFromWindow();
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        animate(focused && isShown());
    }
    private void echo(Canvas canvas,Bitmap src,RectF box,Paint paint,float x,float y,ColorFilter filter,int alpha){
        paint.setColorFilter(filter);paint.setAlpha(alpha);
        canvas.save();canvas.translate(x,y);canvas.drawBitmap(src,null,box,paint);canvas.restore();
        paint.setColorFilter(null);paint.setAlpha(255);
    }
    TextView action(String label,Runnable click){
        int index=row.getChildCount();
        TextView item=new TextView(getContext()){
            final Paint type=new Paint(Paint.ANTI_ALIAS_FLAG);
            final Paint fill=new Paint();
            final Rect bounds=new Rect();
            final RectF box=new RectF();
            final ColorFilter light=new PorterDuffColorFilter(0xfffaf7f0,PorterDuff.Mode.SRC_IN);
            @Override protected void onDraw(Canvas canvas){
                int w=getWidth(),h=getHeight();
                boolean hot=isPressed()||index==selected;
                float margin=w*.037f;
                box.set(margin,h*.51f,w-margin,h*.79f);
                long now=SystemClock.uptimeMillis();
                float fraction=moving?Math.max(0,1-(now-changedAt)/240f):0;
                float roll=moving?(now%3100L)/3100f:.5f;
                float ghost=h*(.011f+(hot?.014f:0)+(hot?.028f*fraction:0));
                echo(canvas,bar,box,fill,-ghost,-h*.006f,red,hot?155:110);
                echo(canvas,bar,box,fill,ghost,h*.006f,cyan,hot?132:79);
                fill.setColorFilter(hot?light:null);
                canvas.drawBitmap(bar,null,box,fill);
                canvas.save();canvas.clipRect(box);
                float ry=box.top+roll*box.height();
                beam.setColor(hot?0x2866d7f0:0x34ffe1b4);
                canvas.drawRect(0,ry,w,ry+Math.max(1,h*.025f),beam);
                beam.setColor(0x33fff3ca);canvas.drawRect(0,box.top,w,box.top+h*.017f,beam);
                canvas.restore();
                type.setTextAlign(Paint.Align.CENTER);
                type.setTypeface(Typeface.DEFAULT);
                type.setTextSize(Math.min(w*.135f,h*.207f));
                type.setLetterSpacing(.08f);type.setColor(0xffed513e);
                String title=getText().toString();
                String caption="CHOOSE FILE".equals(title)?"选择文件":"INSTALL".equals(title)?"安装":captions[index];
                canvas.drawText("《"+caption+"》",w*.5f,h*.372f,type);
                type.setTypeface(silver); type.setLetterSpacing(.155f);
                type.setTextSize(h*.36f);
                float width=type.measureText(title);
                if(width>w*.82f)type.setTextSize(type.getTextSize()*w*.82f/width);
                type.getTextBounds(title,0,title.length(),bounds);
                float baseline=box.centerY()-bounds.exactCenterY();
                float spread=h*(hot?.009f:.006f);
                type.setColor(0x90792823);canvas.drawText(title,w*.5f-spread,baseline,type);
                type.setColor(0x8858adb5);canvas.drawText(title,w*.5f+spread,baseline,type);
                type.setColor(0xff140f0f);canvas.drawText(title,w*.5f,baseline,type);
                if(hot && fraction>0){
                    float band=box.top+box.height()*(1-fraction);
                    canvas.save();canvas.clipRect(0,band,w,band+h*.04f);
                    canvas.translate(h*.043f*fraction,0);
                    echo(canvas,bar,box,fill,0,0,light,255);
                    canvas.drawText(title,w*.5f,baseline,type);canvas.restore();
                }
            }
        };
        item.setText(label); item.setFocusable(false); item.setSelected(index==selected);
        item.setOnHoverListener((v,e)->{if(e.getActionMasked()==MotionEvent.ACTION_HOVER_ENTER)select(index);return false;});
        item.setOnTouchListener((v,e)->{if(e.getActionMasked()==MotionEvent.ACTION_DOWN)select(index);return false;});
        item.setOnClickListener(v->{select(index);click.run();});
        row.addView(item,new LinearLayout.LayoutParams(0,-1,1));
        return item;
    }
    @Override protected void onDraw(Canvas c){
        int w=getWidth(),h=getHeight();
        float s=Math.max(w/(float)art.getIntrinsicWidth(),h/(float)art.getIntrinsicHeight());
        float bw=s*art.getIntrinsicWidth(),bh=s*art.getIntrinsicHeight();
        float dx=(w-bw)*.79f,dy=(h-bh)*.43f;
        art.setBounds(Math.round(dx),Math.round(dy),Math.round(dx+bw),Math.round(dy+bh));
        art.draw(c);
        float lw=Math.min(w*.447f,h*.99f),lh=lw*wordmark.getHeight()/wordmark.getWidth();
        rect.set(left,h*.127f,left+lw,h*.127f+lh);
        long now=moving?SystemClock.uptimeMillis():0;
        float drift=(float)Math.sin(now*.0032);
        float offset=h*(.0036f+.0013f*drift);
        echo(c,wordmark,rect,p,-offset,-.4f,red,164);
        echo(c,wordmark,rect,p,offset,.4f,cyan,134);
        echo(c,wordmark,rect,p,0,0,null,224+(int)(drift*9));
        float y=rect.top+rect.height()*((now%3100L)/3100f);
        c.save();c.clipRect(0,y,w,y+lh*.13f);
        echo(c,wordmark,rect,p,0,0,white,245);
        c.restore();
        if(moving && now%5300L<175){
            float band=rect.top+lh*(.16f+.64f*(now%5300L)/175f);
            c.save();c.clipRect(0,band,w,band+lh*.064f);
            echo(c,wordmark,rect,p,offset*2.7f,0,cyan,188);
            echo(c,wordmark,rect,p,-offset*2,0,red,182);
            c.restore();
        }
        float inset=inset();
        p.setColor(0xffbd382c);
        c.drawRect(left+inset,h*.761f,right-inset,h*.764f,p);
        c.drawText(CREDIT,creditX(),h*.958f-(credit.ascent()+credit.descent())*.5f,credit);
    }
    @Override protected void dispatchDraw(Canvas c){
        super.dispatchDraw(c);
        int w=getWidth(),h=getHeight();
        float pitch=Math.max(2,Math.round(h/260f));
        lines.setColor(0x35000000);
        for(float y=0;y<h;y+=pitch)c.drawRect(0,y,w,y+Math.max(1,pitch*.31f),lines);
        float cy=(SystemClock.uptimeMillis()%10400L)/10400f*h;
        lines.setColor(0x06efefef);c.drawRect(0,cy,w,cy+pitch*3,lines);
        if(moving&&isShown()){
            for(int i=0;i<row.getChildCount();i++)row.getChildAt(i).postInvalidateDelayed(50);
            postInvalidateDelayed(50);
        }
    }
}
