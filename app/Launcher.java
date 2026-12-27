package xyz.signalis.meow;

import android.app.*;
import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

public final class Launcher extends Activity {
    private static final int NSP=11, ZIP=12, EXPORT=13, HOST=14, DRIVER=15, SAVE_OUT=16, SAVE_IN=17;
    private static final String KEYS="prod.keys";
    private static final String[] NSP_FILES={Pack.BASE,Pack.UPDATE,KEYS};
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private TitleScreen root;
    private MenuScreen options;
    private TextView status, primary;
    private SharedPreferences prefs;
    private boolean busy;
    private String selectedLog,pendingExport;
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        state.putString("export",pendingExport);
    }

    int dp(int x) { return Math.round(x*getResources().getDisplayMetrics().density); }
    TextView action(String label,Runnable click) {
        return root.action(label,()->{if(!busy) click.run();});
    }
    void immersive() {
        if(Build.VERSION.SDK_INT<30){
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_FULLSCREEN|
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_LAYOUT_STABLE|
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
            return;
        }
        WindowInsetsController c=getWindow().getInsetsController();
        if (c!=null) {
            c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            c.hide(WindowInsets.Type.systemBars());
        }
    }
    @Override public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus); if (focus) immersive();
    }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if(state!=null)pendingExport=state.getString("export");
        prefs=getSharedPreferences("library",MODE_PRIVATE);
        selectedLog=prefs.getString("last","probe");
        root=new TitleScreen(this);
        status=root.status;
        primary=action("PLAY",this::primaryAction);
        action("IMPORT",this::imports);
        action("DRIVERS",this::drivers);
        action("OPTIONS",this::showOptions);
        action("SOCIALS",()->open(socials()));
        action("CREDITS",()->open(credits(0)));
        root.donate(()->{if(!busy)browse("https://ko-fi.com/4wu4teto");},this::surprise);
        setContentView(root); immersive();
        dataRoot().mkdirs();
        if((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0)
            root.postDelayed(()->{
                if(!hasWindowFocus()||root.getWidth()<1||isFinishing())return;
                preview(root,"title-preview.png");
                try {
                    SettingsScreen settings=new SettingsScreen(this);
                    sample(settings,"settings");
                    sample(new ControllerEditor(this,settings),"controller");
                    sample(new TouchEditor(this,settings),"touch");
                    sample(credits(0),"credits");
                    sample(credits(1),"playtesters");
                    sample(socials(),"socials");
                    sample(importPage(0),"import");
                    sample(importPage(2),"saves");
                } catch(IOException ignored){}
            },900);
        File old=new File(dataRoot(),"previous"), game=new File(dataRoot(),"game");
        if (!game.exists() && old.isDirectory()) old.renameTo(game);
        update(); event("Launcher started. Android API "+Build.VERSION.SDK_INT);
        crashed();
    }
    private void sample(MenuScreen screen,String name){
        int w=root.getWidth(),h=root.getHeight();
        screen.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        screen.layout(0,0,w,h);
        preview(screen,name+"-preview.png");
    }
    private void preview(View view,String name){
        Bitmap b=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(b));
        worker.execute(()->{
            try(FileOutputStream file=openFileOutput(name,MODE_PRIVATE)){
                b.compress(Bitmap.CompressFormat.PNG,100,file);
            } catch(IOException ignored){} finally {b.recycle();}
        });
    }
    private boolean stuck;
    private android.media.MediaPlayer song;
    /** Donate held for ten seconds. Stays until the launcher is closed. */
    private void surprise(){
        if(busy||stuck)return;
        try(InputStream in=getAssets().open("extra/asdasdasd.jpg")){
            ImageView picture=new ImageView(this);
            picture.setScaleType(ImageView.ScaleType.FIT_XY);
            picture.setImageBitmap(BitmapFactory.decodeStream(in));
            WindowManager.LayoutParams all=getWindow().getAttributes();
            all.layoutInDisplayCutoutMode=Build.VERSION.SDK_INT<30?WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES:
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            getWindow().setAttributes(all);
            if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
            setContentView(picture);immersive();
        }catch(IOException e){return;}
        stuck=true;
        song=new android.media.MediaPlayer();
        try(AssetFileDescriptor file=getAssets().openFd("extra/erap.mp3")){
            song.setDataSource(file);song.setLooping(true);song.prepare();song.start();
        }catch(IOException e){song.release();song=null;}
    }
    @Override protected void onStart(){super.onStart();if(song!=null)song.start();}
    @Override protected void onStop(){super.onStop();if(song!=null)song.pause();}
    @Override protected void onDestroy(){if(song!=null){song.release();song=null;}super.onDestroy();}
    void open(MenuScreen screen){
        if(stuck)return;
        options=screen;
        setContentView(screen==null?root:screen);immersive();
        if(screen!=null)screen.place();
    }
    private void showOptions(){
        try {open(new SettingsScreen(this));}
        catch(IOException error){message("Settings","Could not read the game settings.");}
    }
    void closeOptions(){open(null);}
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        int key=e.getKeyCode();
        if(stuck)return KeyEvent.isGamepadButton(key)||super.dispatchKeyEvent(e);
        if(options instanceof ControllerEditor){
            ControllerEditor editor=(ControllerEditor)options;
            boolean waiting=editor.waiting();
            if(editor.capture(e) && waiting)return true;
        }
        boolean arrow=key>=KeyEvent.KEYCODE_DPAD_UP && key<=KeyEvent.KEYCODE_DPAD_CENTER;
        if(!arrow && !KeyEvent.isGamepadButton(key) && key!=KeyEvent.KEYCODE_ENTER)return super.dispatchKeyEvent(e);
        if(e.getAction()==KeyEvent.ACTION_DOWN){
            boolean once=e.getRepeatCount()==0;
            switch(key){
                case KeyEvent.KEYCODE_DPAD_LEFT:steer(-1,0);break;
                case KeyEvent.KEYCODE_DPAD_RIGHT:steer(1,0);break;
                case KeyEvent.KEYCODE_DPAD_UP:steer(0,-1);break;
                case KeyEvent.KEYCODE_DPAD_DOWN:steer(0,1);break;
                case KeyEvent.KEYCODE_BUTTON_B:if(once && options!=null && !busy)options.close();break;
                default:if(once)button(key);
            }
        }
        return true;
    }
    /** Shows the marker on the first press after a touch. True if it was already there. */
    private boolean marking(){
        boolean shown=MenuScreen.pad;
        MenuScreen.pad=true;
        if(options!=null && !shown){options.place();options.point(options.cursor);}
        return shown || options==null;
    }
    private void steer(int dx,int dy){
        if(!marking())return;
        if(options!=null)options.move(dx,dy);
        else root.move(dx,dy);
    }
    private void button(int key){
        boolean confirm=key==KeyEvent.KEYCODE_BUTTON_A||key==KeyEvent.KEYCODE_ENTER||key==KeyEvent.KEYCODE_DPAD_CENTER;
        if(!marking() && confirm)return;
        MenuScreen screen=options;
        if(confirm){if(screen!=null)screen.press();else root.press();}
        else if(screen==null){if(key==KeyEvent.KEYCODE_BUTTON_START)root.press();}
        else if(key==KeyEvent.KEYCODE_BUTTON_L1)screen.shoulder(-1);
        else if(key==KeyEvent.KEYCODE_BUTTON_R1)screen.shoulder(1);
        else if(key==KeyEvent.KEYCODE_BUTTON_START)screen.start();
        else if(key==KeyEvent.KEYCODE_BUTTON_X)screen.extra();
        if(options!=null)options.place();
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e){
        if(e.getActionMasked()==MotionEvent.ACTION_DOWN && MenuScreen.pad){
            MenuScreen.pad=false;if(options!=null)options.point(null);
        }
        return super.dispatchTouchEvent(e);
    }
    private int stickX,stickY;
    private float aimX,aimY;
    private final Handler hold=new Handler(Looper.getMainLooper());
    private final Runnable again=new Runnable(){@Override public void run(){
        if((stickX==0 && stickY==0) || !hasWindowFocus())return;
        steer(stickX,stickX!=0?0:stickY);hold.postDelayed(this,130);
    }};
    private final Runnable aim=new Runnable(){@Override public void run(){
        if((aimX==0 && aimY==0) || options==null || !hasWindowFocus())return;
        MenuScreen.pad=true;options.nudge(aimX,aimY);hold.postDelayed(this,16);
    }};
    private static int step(float v,int old){float limit=old==0?.6f:.35f;return v>limit?1:v<-limit?-1:0;}
    private static float dead(float v){return Math.abs(v)<.25f?0:v;}
    @Override public boolean dispatchGenericMotionEvent(MotionEvent e){
        if((e.getSource() & InputDevice.SOURCE_CLASS_JOYSTICK)==0 || e.getAction()!=MotionEvent.ACTION_MOVE)
            return super.dispatchGenericMotionEvent(e);
        boolean binding=options instanceof ControllerEditor && ((ControllerEditor)options).waiting();
        if(options instanceof ControllerEditor)((ControllerEditor)options).capture(e);
        int x=step(e.getAxisValue(MotionEvent.AXIS_X)+e.getAxisValue(MotionEvent.AXIS_HAT_X),stickX);
        int y=step(e.getAxisValue(MotionEvent.AXIS_Y)+e.getAxisValue(MotionEvent.AXIS_HAT_Y),stickY);
        if(x!=stickX || y!=stickY){
            boolean pressed=x!=0 && x!=stickX || y!=0 && y!=stickY;
            int dx=x!=stickX?x:0,dy=y!=stickY?y:0;
            stickX=x;stickY=y;hold.removeCallbacks(again);
            if(!binding){
                if(pressed)steer(dx,dx!=0?0:dy);
                if(x!=0||y!=0)hold.postDelayed(again,420);
            }
        }
        boolean still=aimX==0 && aimY==0;
        aimX=dead(e.getAxisValue(MotionEvent.AXIS_Z));aimY=dead(e.getAxisValue(MotionEvent.AXIS_RZ));
        if(still && (aimX!=0 || aimY!=0))hold.post(aim);
        return true;
    }
    private static final String[][] SOCIALS={
        {"GitHub","RE4LeonMeow","https://github.com/RE4LeonMeow"},
        {"Discord","discord.gg/NkWB7E4nxV","https://discord.gg/NkWB7E4nxV"},
        {"Twitter","4wu4_","https://x.com/4wu4_"},
        {"Twitch","4wu4_","https://www.twitch.tv/4wu4_"},
        {"YouTube","4wu4","https://www.youtube.com/@4wu4"}};
    private LibraryScreen socials(){
        LibraryScreen page=new LibraryScreen(this,"SOCIALS").subtitle("4wu4");
        int[] at={0};
        for(String[] link:SOCIALS)page.row(link[0],link[1]);
        java.util.function.IntConsumer tip=i->{at[0]=i;page.note("Opens "+SOCIALS[i][2].substring(8)+" in your browser or its app.");};
        tip.accept(0);
        page.selectable(0,tip);
        page.enter(()->browse(SOCIALS[at[0]][2]));
        page.button(0,"DONE",page::close);
        page.button(2,"OPEN",()->browse(SOCIALS[at[0]][2]));
        return page;
    }
    private void browse(String address){
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(address)));}
        catch(ActivityNotFoundException | SecurityException e){message("No browser","Open "+address+" on another device.");}
    }
    private static final String[] PLAYTESTERS={"tokyoteddybear_","natnat11191010","ItzRealNiko","itsjordancore",
        "arepademortadela","alrfahad","volatlaxolotl","pinapile383","250bomboclat_chickennuggets","kittyomaybe","inarione1"};
    private LibraryScreen credits(int tab){
        LibraryScreen page=new LibraryScreen(this,"CREDITS");
        page.tabs(new String[]{"MADE BY 4WU4","PLAYTESTERS"},tab,i->open(credits(i)));
        page.button(0,"DONE",page::close);
        if(tab==1){
            for(int i=0;i<PLAYTESTERS.length;i+=2)
                page.row(i==0?"Playtesters":"",PLAYTESTERS[i]+(i+1<PLAYTESTERS.length?"   /   "+PLAYTESTERS[i+1]:""));
            return page.row("Dedicated to","vee").note("Thank you for testing Signalles.");
        }
        return page
            .row("SIGNALIS","rose-engine")
            .row("Android port","4wu4")
            .row("nx2android","shirai91 and contributors")
            .row("nxnative","seedds")
            .row("MikuXAndroid","4wu4")
            .row("Graphics drivers","bmdhacks, JimVulkan, whitebelyash and K11MCH1")
            .row("Silver font","(c) 2019 Poppy Works")
            .row("Type designers","Itou Hiro, Yoon Design and Wolfgang Wozniak")
            .note("Signalles "+AppVersion.NAME+"   /   Unofficial Android "+AppVersion.CHANNEL);
    }
    void confirm(String title,String detail,String ok,Runnable action){
        MenuScreen previous=options;
        LibraryScreen page=new LibraryScreen(this,title).back(()->open(previous));
        page.body(detail,false);
        page.button(0,"CANCEL",page::close);
        page.button(2,ok,()->{closeOptions();action.run();});
        open(page);
    }
    private File dataRoot() { return new File(getFilesDir(),"nx2a"); }
    private static boolean titleMatches(String json) {
        try {
            org.json.JSONObject meta=new org.json.JSONObject(json);
            return Pack.TITLE.equals(meta.getString("title_id")) && "1.4".equals(meta.getString("display"));
        } catch (org.json.JSONException error) { return false; }
    }
    private boolean ready() { return Pack.ready(new File(dataRoot(),"game")); }
    private File incoming() {
        File parent=getExternalFilesDir(null);
        if(parent==null)return null;
        File current=new File(parent,"Signalles-1.4.zip");
        File old=new File(parent,"Signalless-1.4.zip");
        return current.isFile() || !old.isFile()?current:old;
    }
    private boolean staged() {
        File zip=incoming();
        return zip!=null && zip.isFile();
    }
    @Override protected void onResume() {
        super.onResume();
        if (primary!=null && !busy) update();
        if (!busy && (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0
                && new File(getFilesDir(),"test-play-once").delete() && ready()) startHost(false);
    }
    private void primaryAction() {
        if (ready()) startHost(false);
        else if (staged()) installStaged();
        else if (linked()==3) installNsp();
        else pick(ZIP);
    }
    private void installStaged() {
        File zip=incoming();
        if (zip==null || !zip.isFile()) { update(); return; }
        confirm("INSTALL SIGNALIS 1.4","Install your trusted USB transfer and remove the temporary ZIP from this phone after success? Saves stay separate.","INSTALL",()->{
                busy=true;
                status.setText("Checking game data…");
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                worker.execute(()->{
                    try {
                        try (InputStream in=new FileInputStream(zip)) { install(in); }
                        boolean removed=zip.delete();
                        done("Ready to try Play."+(removed?"":" The transferred ZIP was retained."),true);
                    } catch (Exception e) {
                        done(e instanceof Nca.BadGame?e.getMessage():"Check the USB transfer and free space. "+e.getClass().getSimpleName(),false);
                    }
                });
            });
    }
    private int linked(){int n=0;for(String key:NSP_FILES)if(prefs.contains(key))n++;return n;}
    /** Unpacks the player's own base game and update on this phone. The key file is only read, never copied. */
    private void installNsp(){
        confirm("INSTALL FROM NSP","Unpack your SIGNALIS base game and update 1.4 and build the shaders on this phone. It needs 3.9 GB of free space and can take a while. Keep Signalles open. Saves stay separate.","INSTALL",()->{
            busy=true;status.setText("Checking your files");
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            worker.execute(()->{
                ContentResolver cr=getContentResolver();
                String[] shown={""};
                try(ParcelFileDescriptor base=cr.openFileDescriptor(Uri.parse(prefs.getString(Pack.BASE,"")),"r");
                    ParcelFileDescriptor update=cr.openFileDescriptor(Uri.parse(prefs.getString(Pack.UPDATE,"")),"r");
                    InputStream keys=cr.openInputStream(Uri.parse(prefs.getString(KEYS,"")));
                    FileInputStream b=new FileInputStream(base.getFileDescriptor());
                    FileInputStream u=new FileInputStream(update.getFileDescriptor())){
                    new NspInstall(name->getAssets().open("installer/"+name),(what,percent)->{
                        String text=what+"   /   "+percent+"%";
                        if(!text.equals(shown[0])){shown[0]=text;runOnUiThread(()->status.setText(text));}
                    }).run(dataRoot(),b.getChannel(),u.getChannel(),Nca.keys(keys),
                        new String[]{getApplicationInfo().nativeLibraryDir+"/libshaderinstall.so"});
                    done("SIGNALIS 1.4 installed from your NSP files. Tap Play to start.",true);
                }catch(Nca.BadGame e){done(e.getMessage(),false);
                }catch(FileNotFoundException | SecurityException e){done("A linked file was moved or deleted. Link it again under Import.",false);
                }catch(Exception e){done("Could not install. Check free space and try again. "+(e.getMessage()==null?"":shortLine(e.getMessage())),false);}
            });
        });
    }
    private void install(InputStream in) throws IOException {
        Pack.install(in,dataRoot(),Launcher::titleMatches,bytes->runOnUiThread(()->
            status.setText("Installing SIGNALIS 1.4   /   "+(bytes>>20)+" MiB")));
    }
    private void update() {
        boolean play=ready();
        int count=linked();
        primary.setText(play?"PLAY":staged()||count==3?"INSTALL":"CHOOSE FILE");
        int safe=SafeStart.level(this);
        boolean saving=getSystemService(android.os.PowerManager.class).isPowerSaveMode();
        status.setText(play?safe>0?"Safe graphics   /   Step "+safe+" of "+SafeStart.LAST:saving?"Power saving is on   /   The game may run slower":"":staged()?"SIGNALIS 1.4   /   USB transfer ready":
            count==3?"SIGNALIS 1.4   /   NSP files ready":
            count>0?"NSP files linked "+count+"/3   /   Choose the rest":"SIGNALIS 1.4   /   Choose your NSP files and prod.keys, or your data ZIP");
    }
    private void message(String title,String detail){
        LibraryScreen page=new LibraryScreen(this,title.toUpperCase(java.util.Locale.ROOT));
        page.body(detail,false);page.button(0,"DONE",page::close);open(page);
    }
    private void drivers(){
        busy=true;
        worker.execute(()->{
            try{
                GpuChoice.detect();
                org.json.JSONArray list=Drivers.catalog(this);
                java.util.ArrayList<String> labels=new java.util.ArrayList<>();
                java.util.ArrayList<Integer> ids=new java.util.ArrayList<>();
                java.util.ArrayList<String> kinds=new java.util.ArrayList<>(),notes=new java.util.ArrayList<>();
                labels.add("System");ids.add(-1);kinds.add("Device");notes.add("The driver that came with this phone.");
                for(int i=0;i<list.length();i++){
                    org.json.JSONObject row=list.getJSONObject(i);
                    if(Drivers.compatible(Drivers.kind(row),row.getInt("api"))){
                        labels.add(row.getString("name"));ids.add(i);
                        kinds.add("Bundled");notes.add("Comes with Signalles. Apply it for the next launch.");
                    }
                }
                org.json.JSONArray online=Drivers.online(this,list);
                for(int i=0;i<online.length();i++){
                    org.json.JSONObject row=online.getJSONObject(i);
                    boolean have=Drivers.downloaded(this,row.getString("sha"));
                    labels.add(row.getString("name"));ids.add(1000+i);kinds.add(have?"Downloaded":"Online");
                    notes.add(row.getString("note")+(have?"":" Apply downloads "+row.getString("size")+" MB from github.com."));
                }
                runOnUiThread(()->{
                    busy=false;
                    if(isDestroyed() || isFinishing())return;
                    String gpu=GpuChoice.gpu.isEmpty()?"Unknown GPU":GpuChoice.gpu;
                    String current=Drivers.label(this);
                    LibraryScreen page=new LibraryScreen(this,"GRAPHICS DRIVERS")
                        .subtitle(gpu+"    /    "+current)
                        .note("Select a driver and apply it. Online ones are downloaded first.");
                    int[] choice={current.startsWith("System")?0:labels.indexOf(current)};
                    for(int i=0;i<labels.size();i++)
                        page.row(i==choice[0]?"Active":kinds.get(i),labels.get(i));
                    page.selectable(choice[0],index->{choice[0]=index;page.note(notes.get(index));});
                    page.button(0,"DONE",page::close);
                    page.button(1,"IMPORT ZIP",()->confirm("IMPORT DRIVER",
                        "Drivers run native code inside Signalles. Only use a trusted Android driver ZIP with meta.json for your GPU. If startup fails, the next launch uses System.",
                        "CHOOSE ZIP",()->pick(DRIVER)));
                    page.button(2,"APPLY",()->{
                        if(choice[0]<0){page.note("Select a driver first.");page.invalidate();return;}
                        int id=ids.get(choice[0]);
                        closeOptions();
                        busy=true;status.setText("Preparing graphics driver…");
                        worker.execute(()->{
                            try{
                                SafeStart.reset(this);
                                if(id>=1000)Drivers.fetch(this,online.getJSONObject(id-1000),text->runOnUiThread(()->
                                    status.setText("Downloading driver   /   "+text)));
                                else if(id==-1)Drivers.system(this);
                                else try(InputStream in=getAssets().open("drivers/"+id+".zip")){
                                    Drivers.choose(this,in,list.getJSONObject(id));
                                }
                                done("Next launch uses "+Drivers.label(this)+".",true);
                            }catch(Drivers.Offline e){done(e.getMessage(),false);
                            }catch(Exception e){done("Driver selection failed. Check compatibility and storage.",false);}
                        });
                    });
                    open(page);
                });
            }catch(Exception e){done("Driver information unavailable.",false);}
        });
    }
    private void startHost(boolean probe) {
        selectedLog=probe?"probe":"game";
        File log=new File(dataRoot(),selectedLog+"/log.txt");
        if (log.isFile() && !log.renameTo(new File(log.getParentFile(),"log.prev.txt"))) {
            message("Storage error","Could not rotate the previous log.");
            return;
        }
        prefs.edit().putString("last",selectedLog).apply();
        if(!probe)SafeStart.started(this);
        event("Starting "+selectedLog+(probe||SafeStart.level(this)==0?"":", safe graphics step "+SafeStart.level(this)));
        startActivityForResult(new Intent(this,probe ? DisplayTest.class : Host.class),HOST);
    }
    /** After a crash: say what happened and offer the safer start. */
    private boolean crashed(){
        String text=SafeStart.check(this,new File(dataRoot(),"game/log.txt"));
        if(text==null)return false;
        event("Game crashed. Safe graphics step is now "+SafeStart.level(this));
        update();
        if(text.isEmpty())text="The safest graphics did not help either. Please send the log to 4wu4. Open Options, then Logs, then Share Log.";
        confirm("THE GAME STOPPED",text,"TRY AGAIN",()->startHost(false));
        return true;
    }
    private void imports(){open(importPage(0));}
    private LibraryScreen importPage(int tab){
        LibraryScreen page=new LibraryScreen(this,"IMPORT");
        page.tabs(new String[]{"GAME DATA","NSP FILES","SAVES","DIAGNOSTICS"},tab,i->open(importPage(i)));
        page.button(0,"DONE",page::close);
        if(tab==0){
            page.row("Game","SIGNALIS 1.4").row("Installation",ready()?"READY":"NO GAME DATA")
                .row("Data file","Signalles-1.4.zip")
                .note("For NSP files and prod.keys, open NSP Files. This page is for a prepared data ZIP.");
            if(staged())page.button(1,"USB TRANSFER",this::installStaged);
            page.button(2,"INSTALL ZIP",()->confirm("INSTALL GAME DATA",
                "Choose a trusted SIGNALIS ZIP with nx2a-data.json at its root. It contains executable code. Installation replaces game data and its graphics cache. Saves stay separate.",
                "CHOOSE ZIP",()->pick(ZIP)));
        }else if(tab==1){
            for(String key:NSP_FILES)page.row(key.equals(Pack.BASE)?"Base game":key,prefs.contains(key)?"LINKED":"UNLINKED");
            boolean all=linked()==3;
            page.row("Installation",ready()?"READY":all?"READY TO INSTALL":"NO GAME DATA")
                .note(all?"Your files are only read. Nothing leaves this phone.":missing());
            page.button(1,"FORGET LINKS",()->confirm("FORGET LINKS",
                "Remove the references to your NSP files and keys? The files and the installed game stay on the device.","FORGET",()->{
                    java.util.Set<String> links=new java.util.HashSet<>();
                    for(String key:NSP_FILES){links.add(prefs.getString(key,null));prefs.edit().remove(key).apply();}
                    for(String link:links)release(link);
                    update();event("NSP links cleared");open(importPage(1));
                }));
            if(all)page.button(2,"INSTALL NSP",this::installNsp);
            else page.button(2,"CHOOSE FILE",()->pick(NSP));
        }else if(tab==2){
            File progress=Saves.progress(saveRoot());
            boolean waiting=Saves.waiting(new File(dataRoot(),"game"));
            page.row(progress==null?"Current save":"Last played",progress==null?"NO SAVE YET":android.text.format.DateFormat.format("yyyy-MM-dd HH:mm",progress.lastModified()).toString())
                .row("Next launch",waiting?"LOADS THE IMPORTED SAVE":"KEEPS THIS SAVE")
                .note(waiting?"Tap Play to use the imported save. Your old one is kept.":"Export makes a ZIP. Import also takes a SIGNALIS save from a Switch, as a ZIP.");
            page.button(1,"EXPORT SAVE",()->{
                if(progress==null){page.note("There is no save yet. Play until the first save first.");page.invalidate();}
                else pick(SAVE_OUT);
            });
            page.button(2,"IMPORT SAVE",()->{
                if(!ready()){page.note("Install the game first, then import your save.");page.invalidate();return;}
                confirm("IMPORT SAVE","Replace the current save with one from a ZIP? The old save is kept on this phone. To get it back, open the menu in the game and choose Game, then Import save.",
                    "CHOOSE ZIP",()->pick(SAVE_IN));
            });
        }else{
            page.row("Graphics API","VULKAN").row("Driver",Drivers.label(this))
                .row("Controls","TOUCH TEST").note("Check the driver and gamepad without launching the game.");
            page.button(2,"RUN TEST",()->{closeOptions();startHost(true);});
        }
        return page;
    }
    private File saveRoot(){return new File(getFilesDir(),"save");}
    private String missing(){
        StringBuilder s=new StringBuilder();
        for(String key:NSP_FILES)if(!prefs.contains(key))s.append(s.length()==0?"Still needed:  ":",  ").append(key.equals(Pack.BASE)?"base game NSP":key.equals(KEYS)?KEYS:"update 1.4 NSP");
        return s.append(". Choose them one by one.").toString();
    }
    /** Links an NSP or prod.keys. Any file picker in the launcher accepts both. */
    private String link(ContentResolver cr,Uri uri) throws Exception {
        java.util.Set<String> kinds;
        try(ParcelFileDescriptor file=cr.openFileDescriptor(uri,"r")){
            if(file==null)throw new IOException();
            if(file.getStatSize()<0)throw new Nca.BadGame("That storage cannot be read directly. Copy the file to the phone's own storage first.");
            try(FileInputStream in=new FileInputStream(file.getFileDescriptor())){
                if(file.getStatSize()<(2L<<20)){
                    if(!Nca.keys(in).getProperty("header_key","").trim().matches("[0-9a-fA-F]{64}"))
                        throw new Nca.BadGame("That is not a prod.keys file, or it has no header_key. title.keys does not work.");
                    kinds=java.util.Collections.singleton(KEYS);
                }else{
                    java.util.Properties keys=null;
                    if(prefs.contains(KEYS))try(InputStream k=cr.openInputStream(Uri.parse(prefs.getString(KEYS,"")))){keys=Nca.keys(k);}
                        catch(IOException | SecurityException ignored){}
                    kinds=Nca.identify(in.getChannel(),keys);
                }
            }
        }
        try{cr.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}
        catch(SecurityException e){throw new Nca.BadGame("Android would not keep access to that file. Copy it to the phone's own storage and choose it there.");}
        for(String kind:kinds){
            String old=prefs.getString(kind,null);
            prefs.edit().putString(kind,uri.toString()).commit();
            if(old!=null && !prefs.getAll().containsValue(old))release(old);
        }
        return String.join(" and ",kinds);
    }
    private static boolean zip(ContentResolver cr,Uri uri) throws IOException {
        try(InputStream in=cr.openInputStream(uri)){
            if(in==null)throw new IOException();
            return in.read()=='P' && in.read()=='K';
        }
    }
    private void release(String uri) {
        if (uri!=null) try { getContentResolver().releasePersistableUriPermission(Uri.parse(uri),Intent.FLAG_GRANT_READ_URI_PERMISSION); }
        catch (SecurityException ignored) {}
    }
    private void pick(int kind) {
        Intent it=new Intent(kind==EXPORT||kind==SAVE_OUT?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        it.setType(kind==EXPORT?"text/plain":kind==SAVE_OUT?"application/zip":"*/*");
        if (kind==NSP || kind==ZIP) it.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        if (kind==EXPORT) it.putExtra(Intent.EXTRA_TITLE,LogProvider.NAME);
        if (kind==SAVE_OUT) it.putExtra(Intent.EXTRA_TITLE,"Signalles-save-"+android.text.format.DateFormat.format("yyyyMMdd",System.currentTimeMillis())+".zip");
        try{startActivityForResult(it,kind);}
        catch(ActivityNotFoundException e){
            if(kind==EXPORT)throw e;
            message("No file picker","This phone has no app to choose files with.");
        }
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request==HOST) {
            event("Returned from "+selectedLog);
            String log=tail(new File(dataRoot(),selectedLog+"/log.txt"),131072);
            for (String line : log.split("\n")) {
                if (diagnostic(line)) android.util.Log.i("SignallesTest",shortLine(line));
            }
            android.util.Log.i("SignallesTest","Returned from "+selectedLog);
            if(selectedLog.equals("game") && crashed())return;
            if (selectedLog.equals("game") && log.contains("on-screen up to frame")) status.setText("Host reported game frames   /   See Options, Logs");
            else if (log.contains("first Vulkan present accepted")) status.setText("Vulkan frame submitted   /   See Options, Logs");
            else status.setText("No first frame confirmed   /   See Options, Logs");
            return;
        }
        final String snapshot=pendingExport;
        if(request==EXPORT)pendingExport=null;
        if (result!=RESULT_OK || data==null || data.getData()==null) return;
        if(request==EXPORT)closeOptions();
        Uri uri=data.getData();
        busy=true; status.setText("Working…");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        worker.execute(()->{
            try {
                ContentResolver cr=getContentResolver();
                if(request==DRIVER) {
                    try(InputStream in=cr.openInputStream(uri)){
                        String name=Drivers.choose(this,in,null);
                        SafeStart.reset(this);
                        done("Next launch uses "+name+".",true);
                    }
                } else if (request==NSP || request==ZIP && !zip(cr,uri)) {
                    String kind=link(cr,uri);
                    runOnUiThread(()->{
                        busy=false;event(kind+" linked");
                        if(isFinishing() || isDestroyed())return;
                        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                        update();open(importPage(1));
                    });
                } else if (request==ZIP) {
                    try (InputStream in=cr.openInputStream(uri)) {
                        if (in==null) throw new IOException();
                        install(in);
                    }
                    done("SIGNALIS 1.4 installed. Tap Play to start.",true);
                } else if (request==SAVE_OUT) {
                    try(OutputStream out=cr.openOutputStream(uri,"wt")){
                        if(out==null)throw new IOException();
                        Saves.export(saveRoot(),out);
                    }
                    done("Save exported.",true);
                } else if (request==SAVE_IN) {
                    try(InputStream in=cr.openInputStream(uri)){
                        if(in==null)throw new IOException();
                        Saves.restore(new File(dataRoot(),"game"),in);
                    }
                    done("Save imported. The game uses it the next time you tap Play. Your old save is kept.",true);
                } else if (request==EXPORT) {
                    if(!LogDocument.valid(snapshot))throw new IOException();
                    File source=new File(new File(getCacheDir(),"playtest"),snapshot);
                    if(!source.isFile())throw new IOException();
                    try (OutputStream out=cr.openOutputStream(uri,"wt")) {
                        if (out==null) throw new IOException();
                        LogDocument.export(source,out);
                    }
                    done("Log and report saved.",true);
                }
            } catch (Nca.BadGame e) {done(e.getMessage(),false);
            } catch (Exception e) {
                done((request==DRIVER?"Driver rejected. Check your GPU, Android version and ARM64 driver ZIP.":
                        request==ZIP?"Could not install. Check the trusted pack format and free space.":
                        request==NSP?"That file could not be read. Copy it to the phone's own storage and choose it there.":
                        request==SAVE_OUT?"Could not export the save. Check free space and try another folder.":
                        request==SAVE_IN?"Could not import that save. Your current save is unchanged.":"Could not save log.")+" ("+e.getClass().getSimpleName()+")",false);
            }
        });
    }
    private void done(String text,boolean success) {
        runOnUiThread(()->{
            busy=false; event(text);
            if (isFinishing() || isDestroyed()) return;
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            update(); message(success?"Signalles":"File error",text);
        });
    }
    @Override public void onBackPressed(){
        if(stuck){finishAndRemoveTask();return;}
        if(busy)return;
        if(options!=null)options.close();
        else super.onBackPressed();
    }

    private void event(String msg) {
        File file=new File(dataRoot(),"launcher.log");
        try (FileOutputStream stream=new FileOutputStream(file,file.length()<32768)) {
            stream.write((System.currentTimeMillis()+"  "+msg+"\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {}
    }
    private static String tail(File file,int limit) {
        try (RandomAccessFile f=new RandomAccessFile(file,"r")) {
            int n=(int)Math.min(limit,f.length()); f.seek(f.length()-n);
            byte[] buf=new byte[n]; f.readFully(buf);
            return new String(buf,StandardCharsets.UTF_8);
        } catch (IOException e) {return "";}
    }
    static boolean diagnostic(String line) {
        return (line.contains("[Signalles]") || line.contains("[Signalless]")) || line.contains("passes by GPU time") ||
            line.contains("replay per frame") || line.contains("order-only barriers per frame") ||
            line.contains("[perf] latency") || line.contains("feedback draws per frame") ||
            line.contains("CRASH sig=") || line.contains("[dm] bt:") ||
            line.contains("DM_VK_DRIVER") || line.contains("Vulkan driver ") || line.contains("[MikuXAndroid]") ||
            line.contains("gamepad theme") || line.contains("occlusion queries:") || line.contains("two-stage replay") || line.contains("present tick") || line.contains("timing up to frame") ||
            line.contains("[probe]") || line.contains("[vk] GPU") || line.contains("swapchain ") ||
            line.contains("FATAL") || line.contains("nnMain") || line.contains("SIGSEGV") ||
            line.contains("SIGABRT") || line.contains("heap ") || line.contains("[RED]") ||
            line.contains("prewarm:") || line.contains("pipeline cache") || line.contains("pipeline-cache") ||
            line.contains("on-screen up to frame") || line.contains("replay up to present") ||
            line.contains("host returned") || line.contains("NX2A host on Android");
    }
    static String shortLine(String line) {
        return line.substring(0,Math.min(360,line.length())).replaceAll("/data/(user/\\d+|data)/xyz\\.signalis\\.meow/files","<app>");
    }
    private String report() {
        StringBuilder s=new StringBuilder("Signalles "+AppVersion.NAME+"   /   PLAYTEST REPORT\n");
        s.append(java.time.Instant.now()).append('\n');
        s.append("Device     ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        s.append("Android    ").append(Build.VERSION.RELEASE).append("   /   API ").append(Build.VERSION.SDK_INT).append("   /   ARM64\n");
        GraphicsOptions config=new GraphicsOptions(this);
        s.append("Game       SIGNALIS 1.4   /   ").append(config.docked?"docked":"handheld").append("   /   output ").append(config.height).append("p\n");
        s.append("Graphics preset      ").append(config.device.name(config.preset)).append('\n');
        s.append("Buffer limit now     ").append(config.cap).append(" MiB   /   Render thread ").append(config.threaded).append('\n');
        s.append("Configured driver    ").append(Drivers.label(this)).append('\n');
        s.append("Configured renderer  ").append(GraphicsOptions.MODES[config.choice.mode]).append('\n');
        s.append("Safe graphics step   ").append(SafeStart.level(this)).append(" of ").append(SafeStart.LAST).append('\n');
        s.append("Lighting precision   ").append(config.compactLighting?"8-bit test":"Original (16-bit)").append('\n');
        s.append("Shadow resolution    ").append(GraphicsOptions.SHADOWS[config.shadowIndex]).append("%\n");
        s.append("Frame target         ").append(config.choice.fast?60:30).append(" FPS\n");
        android.os.PowerManager power=getSystemService(android.os.PowerManager.class);
        s.append("Power saving         ").append(power.isPowerSaveMode()?"ON":"off").append("   /   Heat level ").append(power.getCurrentThermalStatus()).append(" of 6\n");
        s.append("Vulkan cache         ").append(new File(dataRoot(),"game/vk_pipeline_cache.bin").length()>>10).append(" KiB\n");
        s.append("\nRecent game timings and errors\n");
        java.util.ArrayDeque<String> recent=new java.util.ArrayDeque<>();
        for(String line:tail(new File(dataRoot(),"game/log.txt"),131072).split("\n")){
            if((line.contains("[Signalles]") || line.contains("[Signalless]")) || line.contains("on-screen up to frame") ||
                    line.contains("replay per frame") || line.contains("CRASH sig=") ||
                    line.contains("FATAL") || line.contains("[RED]") || line.contains("VK_ERROR_")){
                if(recent.size()==12)recent.removeFirst();
                recent.addLast(shortLine(line));
            }
        }
        if(recent.isEmpty())s.append("No game timings recorded yet.\n");
        for(String line:recent)s.append(line).append('\n');
        s.append("\nRecent process exits\n");
        if(Build.VERSION.SDK_INT<30)s.append("Not available before Android 11.\n");
        else exits(s);
        return s.toString();
    }
    private void exits(StringBuilder s) {
        try{
            ActivityManager manager=getSystemService(ActivityManager.class);
            for(ApplicationExitInfo info:manager.getHistoricalProcessExitReasons(getPackageName(),0,6)){
                String reason;
                switch(info.getReason()){
                    case ApplicationExitInfo.REASON_CRASH:reason="Java crash";break;
                    case ApplicationExitInfo.REASON_CRASH_NATIVE:reason="Native crash";break;
                    case ApplicationExitInfo.REASON_LOW_MEMORY:reason="Low memory";break;
                    case ApplicationExitInfo.REASON_ANR:reason="App unresponsive";break;
                    case ApplicationExitInfo.REASON_EXIT_SELF:reason="Process exited";break;
                    default:reason="Android reason "+info.getReason();
                }
                s.append(java.time.Instant.ofEpochMilli(info.getTimestamp())).append("  ").append(info.getProcessName())
                    .append("  ").append(reason).append("  status ").append(info.getStatus())
                    .append("  PSS ").append(info.getPss()/1024).append(" MiB  RSS ").append(info.getRss()/1024).append(" MiB\n");
            }
        }catch(RuntimeException ignored){s.append("Exit history unavailable.\n");}
    }
    private SettingsScreen logsFrom;
    /** The page returns to the settings it was opened from. */
    void logs(SettingsScreen from){
        if(busy)return;
        logsFrom=from;
        busy=true;
        status.setText("Preparing log...");
        worker.execute(()->{
            try{
                LogDocument doc=LogDocument.create(getCacheDir(),dataRoot(),report());
                runOnUiThread(()->{
                    busy=false;
                    if(isDestroyed()||isFinishing())return;
                    update();showLog(doc,0);
                });
            }catch(IOException|RuntimeException e){done("Could not prepare log. Check free space.",false);}
        });
    }
    private void showLog(LogDocument doc,int index){
        String text;
        try{text=doc.page(index);}catch(IOException e){message("Logs","Snapshot unavailable. Reopen Logs to refresh.");return;}
        LibraryScreen page=new LibraryScreen(this,"PLAYTEST LOG").back(()->open(logsFrom));
        page.top(0,"SAVE LOG AS...",()->{
            pendingExport=doc.file.getName();
            try{pick(EXPORT);}catch(ActivityNotFoundException e){pendingExport=null;message("Logs","No save dialog available.");}
        });
        page.top(1,"SHARE LOG",()->shareLog(doc));
        page.top(2,"REFRESH",()->logs(logsFrom));
        page.body(text,true);
        page.note("Page "+(index+1)+" / "+doc.pages()+"     Save and Share include all pages. Review before sharing.");
        page.button(0,"DONE",page::close);
        if(index>0)page.button(1,"PREVIOUS",()->showLog(doc,index-1));
        if(index+1<doc.pages())page.button(2,"NEXT",()->showLog(doc,index+1));
        open(page);
    }
    private void shareLog(LogDocument doc){
        Uri uri=LogProvider.uri(doc.file);
        Intent share=new Intent(Intent.ACTION_SEND).setType("text/plain");
        share.putExtra(Intent.EXTRA_STREAM,uri);
        share.putExtra(Intent.EXTRA_TITLE,LogProvider.NAME);
        share.setClipData(ClipData.newRawUri(LogProvider.NAME,uri));
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{startActivity(Intent.createChooser(share,"Share playtest log"));}
        catch(ActivityNotFoundException e){message("Logs","Use Save Log As to save a local copy.");}
    }
}
