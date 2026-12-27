package xyz.signalis.meow;

import android.os.Bundle;
import android.system.Os;
import android.system.ErrnoException;
import org.nx2a.GameActivity;

public class Host extends GameActivity {
    // A one-shot test flag captures only this NativeActivity surface in a debuggable build.
    @Override public void surfaceCreated(android.view.SurfaceHolder holder){
        super.surfaceCreated(holder);
        if((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)==0 ||
            !new java.io.File(getFilesDir(),"test-picture-once").delete())return;
        android.os.Handler handler=new android.os.Handler(getMainLooper());
        for(int seconds:new int[]{11,24,44})handler.postDelayed(()->{
            android.view.Surface surface=holder.getSurface();
            if(!hasWindowFocus() || !surface.isValid())return;
            android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(848,400,android.graphics.Bitmap.Config.ARGB_8888);
            android.view.PixelCopy.request(surface,image,result->{
                if(result!=android.view.PixelCopy.SUCCESS){image.recycle();return;}
                new Thread(()->{
                    try(java.io.OutputStream out=openFileOutput("game-test-"+seconds+".png",MODE_PRIVATE)){
                        image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
                    }catch(java.io.IOException ignored){}finally{image.recycle();}
                }).start();
            },handler);
        },seconds*1000L);
    }
    private void updateTouchDefaults(){
        android.content.SharedPreferences prefs=getSharedPreferences("graphics",MODE_PRIVATE);
        try {
            PadOptions.apply(getExternalFilesDir(null).getParentFile(),!prefs.getBoolean("lightControls",false));
            prefs.edit().putBoolean("lightControls",true).apply();
        }catch(java.io.IOException e){
            android.util.Log.w("SignallesTest","Previous controller settings kept");
        }
    }
    public void returnToLauncher() {
        runOnUiThread(()->{
            if(isFinishing() || isDestroyed())return;
            new android.app.AlertDialog.Builder(this).setTitle("Return to launcher?")
                .setMessage("Unsaved progress will be lost.")
                .setNegativeButton("Stay",null)
                .setPositiveButton("Return",(d,i)->{setResult(RESULT_OK);finish();}).show();
        });
    }
    // USB speed tests in a debuggable build: one launch with extra renderer options, one NAME=value per line.
    private void testSettings() throws ErrnoException {
        if((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)==0)return;
        java.io.File file=new java.io.File(getFilesDir(),"test-settings-once");
        if(!file.isFile())return;
        try(java.io.BufferedReader in=new java.io.BufferedReader(new java.io.FileReader(file))){
            String line;
            while((line=in.readLine())!=null)if(line.matches("(SIGNALLESS|DM|MIKUX)_[A-Z0-9_]+=[^=]*")){
                int at=line.indexOf('=');
                Os.setenv(line.substring(0,at),line.substring(at+1),true);
                android.util.Log.i("SignallesTest","Test setting "+line);
            }
        }catch(java.io.IOException e){android.util.Log.w("SignallesTest","Test settings unreadable");}
        if(!file.delete())android.util.Log.w("SignallesTest","Test settings remain");
    }
    private boolean stagePipelines() {
        java.io.File dir=getExternalFilesDir(null);
        java.io.File seed=new java.io.File(dir,"vk_pipelines.seed.bin");
        java.io.File tmp=new java.io.File(dir,"vk_pipelines.seed.tmp");
        try {
            try(java.io.InputStream in=getAssets().open("graphics/vk_pipelines.seed.bin");
                java.io.OutputStream out=new java.io.FileOutputStream(tmp)) {
                DriverZip.copy(in,out,16L<<20);
            }
            Os.rename(tmp.getPath(),seed.getPath());
            return !new java.io.File(dir,"vk_pipeline_cache.bin").isFile();
        } catch(java.io.IOException | ErrnoException e) {
            android.util.Log.w("SignallesTest","Starter pipeline list unavailable. Using local pipelines.");
            return false;
        }
    }
    // NativeActivity obtains externalDataPath here. Keep the two hosts in
    // separate internal directories and preserve the ordinary save path.
    @Override public java.io.File getExternalFilesDir(String type) {
        if (type != null) return super.getExternalFilesDir(type);
        java.io.File dir=new java.io.File(getFilesDir(),this instanceof DisplayTest ? "nx2a/probe" : "nx2a/game");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IllegalStateException("Data directory unavailable");
        return dir;
    }
    @Override protected void onCreate(Bundle state) {
        try {
            int safe=this instanceof DisplayTest?0:SafeStart.level(this);
            if(safe<SafeStart.LAST)Drivers.prepare(this);
            if(!(this instanceof DisplayTest))updateTouchDefaults();
            // GameActivity loads libdmhost in super.onCreate. Only this process gets these options.
            if (this instanceof DisplayTest) {
                Os.setenv("DM_VK_SYNC_PRESENT","1",true);
                java.io.File dir=getExternalFilesDir(null);
                // Without this folder some phones report the path as outside the app, and the test ends.
                new java.io.File(dir,"RomFS").mkdir();
                try (java.io.FileWriter f=new java.io.FileWriter(new java.io.File(dir,"settings.txt"))) {
                    f.write("overlay=1\nfps=1\nopacity=20\ndocked=0\n");
                } catch (java.io.IOException e) { throw new IllegalStateException(e); }
            }
            Os.setenv("DM_OPMODE", "0", true);
            Os.setenv("DM_VK_SR","0",true);
            Os.setenv("DM_ADAPTIVE_FPS", "0", true);
            boolean cold=!(this instanceof DisplayTest) && stagePipelines();
            Os.setenv("DM_VK_PREWARM_WAIT",cold?"15":"3",true);
            if(cold) android.widget.Toast.makeText(this,"Preparing graphics for this phone…",
                    android.widget.Toast.LENGTH_LONG).show();
            if(!(this instanceof DisplayTest) && getSystemService(android.os.PowerManager.class).isPowerSaveMode())
                android.widget.Toast.makeText(this,"Power saving is on. Turn it off if the game runs slowly.",
                    android.widget.Toast.LENGTH_LONG).show();
            new GraphicsOptions(this).apply(this);
            SafeStart.apply(safe);
            if(safe>0)android.util.Log.i("SignallesTest","Safe graphics step "+safe);
            InputConfig.configure(this);
            if((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0)
                for(int height:GraphicsOptions.HEIGHTS)
                    if(new java.io.File(getFilesDir(),"test-height-"+height).delete())
                        Os.setenv("SIGNALLESS_HEIGHT",Integer.toString(height),true);
            testSettings();
        } catch (ErrnoException e) {
            throw new IllegalStateException("Could not configure renderer", e);
        }
        super.onCreate(state);
        if (!(this instanceof DisplayTest)) {
            java.io.File log=new java.io.File(getExternalFilesDir(null),"log.txt");
            Thread watcher=new Thread(()->watchBoot(log),"SignallesBoot");
            watcher.setDaemon(true);
            watcher.start();
        }
    }
    // Report only our native startup events. Stop polling after the first two minutes.
    private static void watchBoot(java.io.File log) {
        long offset=0;
        int remaining=180;
        for (int tick=0;tick<120 && remaining>0;tick++) {
            try { Thread.sleep(1000); } catch (InterruptedException stopped) { return; }
            if (!log.isFile() || log.length()<=offset) continue;
            try (java.io.RandomAccessFile f=new java.io.RandomAccessFile(log,"r")) {
                f.seek(Math.max(offset,f.length()-65536));
                String line;
                while (remaining>0 && (line=f.readLine())!=null) {
                    if (Launcher.diagnostic(line)) {
                        android.util.Log.i("SignallesTest",Launcher.shortLine(line));
                        remaining--;
                    }
                }
                offset=f.getFilePointer();
            } catch (java.io.IOException ignored) {}
        }
    }
}
