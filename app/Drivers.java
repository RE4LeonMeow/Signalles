package xyz.signalis.meow;

import android.content.Context;
import android.os.Build;
import android.system.Os;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.Locale;
import org.json.*;

final class Drivers {
    private static File home(Context c){ return new File(c.getFilesDir(),"drivers"); }
    private static File current(Context c){ return new File(home(c),"selected.json"); }
    private static File pending(Context c){ return new File(home(c),"startup-pending"); }
    private static JSONObject selection(Context c) throws Exception {
        return new JSONObject(new String(Files.readAllBytes(current(c).toPath()),StandardCharsets.UTF_8));
    }
    static String label(Context c) {
        if(pending(c).exists()) return "System (driver startup incomplete)";
        try {return selection(c).getString("name");} catch(Exception e){return "System";}
    }
    static JSONArray catalog(Context c) throws Exception {
        try(InputStream in=c.getAssets().open("drivers/index.json")){
            ByteArrayOutputStream text=new ByteArrayOutputStream();
            DriverZip.copy(in,text,16384);
            return new JSONArray(text.toString("UTF-8"));
        }
    }
    /** Drivers that can be downloaded: fixed addresses and SHA-256 sums. Nothing is fetched until the player applies one. */
    static JSONArray online(Context c,JSONArray bundled) throws Exception {
        java.util.HashSet<String> have=new java.util.HashSet<>();
        for(int i=0;i<bundled.length();i++)have.add(bundled.getJSONObject(i).getString("sha"));
        JSONArray list=new JSONArray();
        try(BufferedReader r=new BufferedReader(new InputStreamReader(c.getAssets().open("drivers/online.tsv"),StandardCharsets.UTF_8))){
            for(String line;(line=r.readLine())!=null;){
                String[] f=line.split("\t");
                if(line.startsWith("#") || f.length!=6 || have.contains(f[4]) || !fits(f[0]))continue;
                list.put(new JSONObject().put("name",f[1]).put("note",f[2]).put("size",f[3]).put("sha",f[4]).put("url",f[5]));
            }
        }
        return list;
    }
    /** "mali" for MaliSX2, "panvk", or "a67" for Adreno 6xx and 7xx. */
    static boolean fits(String kind){
        return kind.equals("mali")||kind.equals("panvk")?compatible(kind,kind.equals("panvk")?31:0):GpuChoice.adreno()>0 && kind.indexOf(Character.forDigit(GpuChoice.adreno()/100,10))>0;
    }
    private static File details(Context c,String id){return new File(home(c),id+".json");}
    static boolean downloaded(Context c,String id){return details(c,id).isFile() && new File(home(c),id).isDirectory();}
    interface Progress { void at(String text); }
    static final class Offline extends IOException { Offline(String text){super(text);} }
    /** Selects an online driver. The file is downloaded once and must match the known SHA-256. */
    static void fetch(Context c,JSONObject row,Progress progress) throws Exception {
        String id=row.getString("sha");
        if(downloaded(c,id)){
            File tmp=new File(home(c),"selected.tmp");
            Files.copy(details(c,id).toPath(),tmp.toPath(),StandardCopyOption.REPLACE_EXISTING);
            Files.move(tmp.toPath(),current(c).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            Files.deleteIfExists(pending(c).toPath());
            return;
        }
        java.net.HttpURLConnection net=(java.net.HttpURLConnection)new java.net.URL(row.getString("url")).openConnection();
        net.setConnectTimeout(20000);net.setReadTimeout(30000);
        try{
            if(net.getResponseCode()!=200)throw new Offline("The download site answered "+net.getResponseCode()+". Try again later.");
            long all=net.getContentLength();
            try(InputStream in=new FilterInputStream(net.getInputStream()){
                long got,told;
                @Override public int read(byte[] b,int o,int l) throws IOException {
                    int n=super.read(b,o,l);
                    if(n>0 && (got+=n)-told>262144){told=got;progress.at(all>0?got*100/all+"%":(got>>10)+" KiB");}
                    return n;
                }
            }){choose(c,in,row);}
        }catch(java.net.UnknownHostException | java.net.ConnectException | java.net.SocketTimeoutException e){
            throw new Offline("No internet connection. The driver was not changed.");
        }finally{net.disconnect();}
    }
    static void system(Context c) throws IOException {
        Files.deleteIfExists(current(c).toPath());
        Files.deleteIfExists(pending(c).toPath());
    }
    static String kind(JSONObject row){return row.optBoolean("panvk")?"panvk":row.optBoolean("mali")?"mali":"adreno";}
    static boolean compatible(String kind,int api) {
        return api<=Build.VERSION.SDK_INT && (
            kind.equals("mali")?GpuChoice.gpu.matches("(?i).*Mali[- ]G(57|68|77|78|78AE|310|510|610|710|615|715|620|720)\\b.*"):
            kind.equals("panvk")?GpuChoice.gpu.matches("(?i).*(Mali|Immortalis)[- ]G(31|51|52|57|68|71|72|76|77|78|610|615|710|715|720|925|1-Ultra)\\b.*"):
            GpuChoice.adreno()>0);
    }
    static String choose(Context c, InputStream src, JSONObject bundled) throws Exception {
        if(src==null) throw new IOException("No file");
        GpuChoice.detect();
        File base=home(c);
        Files.createDirectories(base.toPath());
        File tmp=Files.createTempDirectory(base.toPath(),"stage-").toFile();
        File zip=new File(tmp,"driver.zip");
        try {
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            try(OutputStream out=new DigestOutputStream(new FileOutputStream(zip),hash)){
                DriverZip.copy(src,out,128L<<20);
            }
            StringBuilder hex=new StringBuilder();
            for(byte b:hash.digest()) hex.append(String.format(Locale.ROOT,"%02x",b&255));
            String id=hex.toString();
            if(bundled!=null && !id.equals(bundled.getString("sha"))) throw new IOException("Driver mismatch");
            File libs=new File(tmp,"libs");
            Files.createDirectory(libs.toPath());
            JSONObject row=new JSONObject();
            String main=DriverZip.extract(zip,libs,json->{
                JSONObject meta=new JSONObject(json);
                String lib=meta.getString("libraryName");
                boolean mali=lib.equalsIgnoreCase("libvulkan_malisx2.so") ||
                        meta.optString("name").toLowerCase(Locale.ROOT).contains("malisx2");
                boolean panvk=lib.equalsIgnoreCase("libvulkan_panfrost.so") ||
                        meta.optString("name").toLowerCase(Locale.ROOT).contains("panvk");
                row.put("mali",mali).put("panvk",panvk);
                int api=meta.optInt("minApi",0);
                if(!compatible(kind(row),api)) throw new IllegalArgumentException("Incompatible GPU or Android version");
                row.put("api",api);
                row.put("name",bundled!=null?bundled.getString("name"):panvk?"Imported PanVK":mali?"Imported MaliSX2":"Imported Adreno");
                return lib;
            });
            File dest=new File(base,id);
            if(!dest.exists()) Files.move(libs.toPath(),dest.toPath(),StandardCopyOption.ATOMIC_MOVE);
            row.put("dir",id).put("lib",main);
            Files.write(details(c,id).toPath(),row.toString().getBytes(StandardCharsets.UTF_8));
            File entry=new File(tmp,"selected.json");
            Files.write(entry.toPath(),row.toString().getBytes(StandardCharsets.UTF_8));
            Files.move(entry.toPath(),current(c).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            Files.deleteIfExists(pending(c).toPath());
            return row.getString("name");
        } finally {Pack.clean(tmp);}
    }
    // Called only inside the isolated game process. A successful first custom
    // presentation clears the marker in MikuXAndroid. A crash leaves System active.
    static void prepare(Context c) {
        if(!current(c).isFile() || pending(c).exists()) return;
        try {
            JSONObject row=selection(c);
            GpuChoice.detect();
            if(!compatible(kind(row),row.getInt("api"))) return;
            String id=row.getString("dir"), lib=row.getString("lib");
            if(!id.matches("[a-f0-9]{64}") || !lib.matches("[A-Za-z0-9_][A-Za-z0-9_.-]{0,119}\\.so")) return;
            File dir=new File(home(c),id);
            if(!new File(dir,lib).isFile() || !pending(c).createNewFile()) return;
            Os.setenv("MIKUX_DRIVER_PENDING",pending(c).getAbsolutePath(),true);
            Os.setenv("MIKUX_DRIVER_DIR",dir.getAbsolutePath()+"/",true);
            Os.setenv("DM_VK_DRIVER",lib,true);
        } catch(Exception e){android.util.Log.i("SignallesTest","Driver preparation failed. Using system GPU driver.");}
    }
}
