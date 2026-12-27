package xyz.signalis.meow;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.function.IntConsumer;

/** Uses the same frame and touch sizes as the game options. */
final class LibraryScreen extends MenuScreen {
    private final ArrayList<String[]> rows=new ArrayList<>();
    private String subtitle="",note="";
    private Runnable back;
    private static final int VISIBLE=6;
    private int selected=-1,first;
    private float dragFrom;
    private IntConsumer choose,tab;
    private Runnable enter;
    private int tabs,open;
    private ScrollView scroll;
    LibraryScreen(Launcher a,String title){
        super(a,title);back=a::closeOptions;
    }
    LibraryScreen subtitle(String text){subtitle=text;return this;}
    LibraryScreen note(String text){note=text;return this;}
    LibraryScreen row(String label,String value){rows.add(new String[]{label,value});return this;}
    LibraryScreen back(Runnable action){back=action;return this;}
    @Override void close(){back.run();}
    void tabs(String[] names,int current,IntConsumer select){
        float width=1f/names.length;tab=select;tabs=names.length;open=current;
        for(int i=0;i<names.length;i++){
            int index=i;
            new Cell(.001f+i*width,.093f,width-.002f,.105f,names[i],i==current,()->select.accept(index));
        }
    }
    void button(int slot,String text,Runnable action){
        new Cell(.3515f*slot,.841f,.297f,.118f,text,false,action);
    }
    void top(int slot,String text,Runnable action){
        new Cell(.001f+slot/3f,.093f,1f/3-.002f,.105f,text,false,action);
    }
    private int shown(){return choose==null?rows.size():Math.min(VISIBLE,rows.size());}
    private float step(){return Math.min(.13f,.54f/Math.max(1,shown()));}
    private float center(int slot){return .48f+step()*(slot-(shown()-1)*.5f);}
    /** Runs on a second tap on the selected row, or A on a controller. */
    void enter(Runnable action){enter=action;}
    void selectable(int current,IntConsumer select){
        selected=current;choose=select;
        for(int i=0;i<shown();i++){
            int slot=i;
            Cell cell=new Cell(.04f,center(i)-step()*.5f,.92f,step(),"",false,()->{
                if(enter!=null && first+slot==selected)enter.run();else change(slot,0);
            });
            cell.option=i;
        }
        reveal(current-VISIBLE+1);
    }
    /** Cells are places on the screen. "first" is the row shown in the top one. */
    private void reveal(int row){
        first=Math.max(0,Math.min(row,rows.size()-shown()));
        for(int j=0;j<getChildCount();j++){
            View child=getChildAt(j);
            if(!(child instanceof Cell) || ((Cell)child).option<0)continue;
            int index=first+((Cell)child).option;
            child.setSelected(index==selected);
            child.setContentDescription(rows.get(index)[0]+", "+rows.get(index)[1]);
        }
        invalidate();
    }
    @Override public boolean onInterceptTouchEvent(MotionEvent e){
        if(choose==null || rows.size()<=VISIBLE)return false;
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN)dragFrom=e.getY();
        return e.getActionMasked()==MotionEvent.ACTION_MOVE && Math.abs(e.getY()-dragFrom)>step()*h*.5f;
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(choose==null || rows.size()<=VISIBLE)return super.onTouchEvent(e);
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN)dragFrom=e.getY();
        int moved=(int)((dragFrom-e.getY())/(step()*h));
        if(moved!=0){dragFrom-=moved*step()*h;reveal(first+moved);}
        return true;
    }
    @Override void focusOption(int index){change(index,0);}
    @Override boolean outlined(Cell cell){return cell.option<0;}
    @Override void shoulder(int delta){
        if(tab!=null){tab.accept(Math.floorMod(open+delta,tabs));return;}
        String wanted=delta<0?"PREVIOUS":"NEXT";
        for(int i=0;i<getChildCount();i++)
            if(getChildAt(i) instanceof Cell && ((Cell)getChildAt(i)).text.equals(wanted)){getChildAt(i).performClick();return;}
    }
    @Override Cell first(){
        if(choose!=null)for(int i=0;i<getChildCount();i++)
            if(getChildAt(i) instanceof Cell && ((Cell)getChildAt(i)).option==Math.max(0,selected-first))return (Cell)getChildAt(i);
        return super.first();
    }
    @Override void move(int dx,int dy){
        if(dy!=0 && scroll!=null && scroll.canScrollVertically(dy)){scroll.scrollBy(0,(int)(dy*h*.16f));return;}
        // A long list scrolls under the marker at its first and last place.
        if(dy!=0 && cursor!=null && cursor.option>=0 && choose!=null){
            int slot=cursor.option+dy,row=first+slot;
            if((slot<0||slot>=shown()) && row>=0 && row<rows.size()){change(slot,0);invalidate();return;}
        }
        super.move(dx,dy);
    }
    @Override void change(int slot,int delta){
        if(choose==null)return;
        selected=Math.floorMod(first+slot+delta,rows.size());
        reveal(selected<first?selected:selected>=first+shown()?selected-shown()+1:first);
        choose.accept(selected);
    }
    void body(String text,boolean log){
        scroll=new ScrollView(activity);scroll.setFocusable(false);
        scroll.setVerticalScrollBarEnabled(true);scroll.setFillViewport(true);
        TextView content=new TextView(activity);
        content.setText(text);content.setTextColor(log?0xffc7e2e4:PAPER);
        content.setTypeface(log?Typeface.MONOSPACE:font);
        content.setTextIsSelectable(log);
        content.setTextSize(log?12:21);
        content.setLineSpacing(0,log?1.18f:1.04f);
        content.setGravity(log?Gravity.TOP|Gravity.START:Gravity.CENTER);
        int pad=activity.dp(log?6:14);
        content.setPadding(pad,0,pad,0);
        scroll.addView(content,new ScrollView.LayoutParams(-1,-2));addView(scroll);
    }
    @Override void drawContent(Canvas c){
        if(tab!=null)shoulders(c);
        if(!subtitle.isEmpty()){
            block(c,0,h*.113f,w,h*.177f,PAPER);
            print(c,subtitle,w*.5f,h*.145f,.057f,w*.96f,INK,Paint.Align.CENTER);
        }
        if(rows.size()>shown()){
            float top=h*(center(0)-step()*.4f),tall=h*step()*(shown()-.2f);
            block(c,w*.915f,top,w*.921f,top+tall,0xff3a3532);
            block(c,w*.912f,top+tall*first/rows.size(),w*.924f,top+tall*(first+shown())/rows.size(),RED);
        }
        for(int i=0;i<shown();i++){
            String[] row=rows.get(first+i);boolean hot=first+i==selected;
            float y=h*center(i);
            if(hot)block(c,-left,y-step()*h*.43f,w+left,y+step()*h*.43f,0xff1d1b1b);
            print(c,row[0],w*.37f,y,.057f,w*.34f,hot?PAPER:RED,Paint.Align.RIGHT);
            if(choose!=null){
                float stroke=Math.max(1,h*.0024f);
                block(c,w*.405f,y-h*.036f,w*.88f,y+h*.036f,hot?PAPER:0xff706964);
                block(c,w*.405f+stroke,y-h*.036f+stroke,w*.88f-stroke,y+h*.036f-stroke,INK);
                print(c,row[1],w*.6425f,y,.061f,w*.44f,hot?PAPER:BLUE,Paint.Align.CENTER);
            }else print(c,row[1],w*.408f,y,.058f,w*.58f,BLUE,Paint.Align.LEFT);
        }
        if(!note.isEmpty())print(c,note,0,h*.803f,.05f,w,0xffc7bbb4,Paint.Align.LEFT);
    }
}
