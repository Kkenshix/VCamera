package com.veloria.vcamera;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.concurrent.*;
import org.json.*;

final class UpdateManager {
    static final String API="https://api.github.com/repos/Kkenshix/VCamera/releases/latest";
    static final String ASSETS="https://github.com/Kkenshix/VCamera/releases/download/";
    final MainActivity a;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    final android.content.SharedPreferences prefs;
    boolean checking=false,downloading=false,closed=false,permissionPending=false,checkedThisLaunch=false;
    long lastCheck=0;
    File apk;
    UpdateManager(MainActivity activity){a=activity;prefs=a.getSharedPreferences("updates",0);lastCheck=prefs.getLong("lastCheck",0);apk=new File(a.getCacheDir(),"updates/VCamera.apk");}
    void toast(String s){if(!closed)Toast.makeText(a,s,Toast.LENGTH_LONG).show();}
    void onResume(){
        if(closed)return;
        if(permissionPending&&a.getPackageManager().canRequestPackageInstalls()){permissionPending=false;install();return;}
        if(!checkedThisLaunch||System.currentTimeMillis()-lastCheck>60*1000L){checkedThisLaunch=true;check(false);}
    }
    long installedCode(){try{return a.getPackageManager().getPackageInfo(a.getPackageName(),0).getLongVersionCode();}catch(Exception e){return 0;}}
    String installedVersion(){try{return a.getPackageManager().getPackageInfo(a.getPackageName(),0).versionName;}catch(Exception e){return "0";}}
    static boolean newer(String x,String y){
        try{String[] xs=x.replaceFirst("^v","").split("\\."),ys=y.replaceFirst("^v","").split("\\.");for(int i=0;i<Math.max(xs.length,ys.length);i++){int m=i<xs.length?Integer.parseInt(xs[i]):0,n=i<ys.length?Integer.parseInt(ys[i]):0;if(m!=n)return m>n;}return false;}catch(Exception e){return false;}
    }
    HttpURLConnection connection(String url)throws Exception{
        URL u=new URL(url);if(!"https".equals(u.getProtocol()))throw new IOException("HTTPS required");
        HttpURLConnection c=(HttpURLConnection)u.openConnection();c.setConnectTimeout(15000);c.setReadTimeout(30000);c.setRequestProperty("User-Agent","VCamera Android Updater");c.setUseCaches(false);return c;
    }
    void check(boolean manual){
        if(closed||checking||downloading)return;checking=true;
        if(manual)toast("Güncelleme kontrol ediliyor…");
        worker.execute(()->{
            String tag=null,url=null,digest=null;String error=null;
            try{
                HttpURLConnection c=connection(API);c.setRequestProperty("Accept","application/vnd.github+json");try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){out.write(b,0,n);if(out.size()>1000000)throw new IOException("response too large");}JSONObject release=new JSONObject(out.toString("UTF-8"));String t=release.getString("tag_name");if(newer(t,installedVersion())&&!release.optBoolean("draft")&&!release.optBoolean("prerelease")){JSONArray arr=release.getJSONArray("assets");for(int i=0;i<arr.length();i++){JSONObject item=arr.getJSONObject(i);String u=item.optString("browser_download_url");if(item.optString("name").equals("VCamera-"+t+".apk")&&u.equals(ASSETS+t+"/VCamera-"+t+".apk")){tag=t;url=u;digest=item.optString("digest","");break;}}}}finally{c.disconnect();}
            }catch(Exception e){error=e.getMessage();}
            final String t=tag,u=url,d=digest,err=error;
            a.runOnUiThread(()->{checking=false;if(closed||a.isFinishing())return;if(err!=null){if(manual)toast("Güncelleme kontrolü başarısız.");return;}lastCheck=System.currentTimeMillis();prefs.edit().putLong("lastCheck",lastCheck).apply();if(t==null){if(manual)toast("Yeni sürüm bulunamadı.");return;}new AlertDialog.Builder(a).setTitle("VCamera "+t).setMessage("Yeni sürüm hazır. Mevcut uygulamayı silmeden güncellemek ister misin?").setNegativeButton("Sonra",null).setPositiveButton("Güncelle",(dlg,w)->download(u,d)).show();});
        });
    }
    void download(String url,String digest){
        if(closed||downloading)return;downloading=true;toast("Güncelleme indiriliyor…");
        worker.execute(()->{String error=null;try{
            File dir=apk.getParentFile();if(!dir.exists()&&!dir.mkdirs())throw new IOException("cache");
            File tmp=new File(dir,"download.tmp.apk");HttpURLConnection c=connection(url);
            MessageDigest sha=MessageDigest.getInstance("SHA-256");
            try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(tmp)){byte[] b=new byte[65536];int n;long total=0;while((n=in.read(b))!=-1){total+=n;if(total>200L*1024*1024)throw new IOException("APK too large");out.write(b,0,n);sha.update(b,0,n);}}finally{c.disconnect();}
            if(digest!=null&&digest.startsWith("sha256:")){StringBuilder hex=new StringBuilder();for(byte b:sha.digest())hex.append(String.format(java.util.Locale.US,"%02x",b&255));if(!digest.substring(7).equalsIgnoreCase(hex.toString()))throw new IOException("checksum mismatch");}
            PackageInfo p=a.getPackageManager().getPackageArchiveInfo(tmp.getAbsolutePath(),PackageManager.GET_SIGNING_CERTIFICATES);
            PackageInfo installed=a.getPackageManager().getPackageInfo(a.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES);
            if(p==null||!a.getPackageName().equals(p.packageName)||p.getLongVersionCode()<=installedCode())throw new IOException("Geçersiz APK sürümü");
            if(p.signingInfo==null||installed.signingInfo==null||!java.util.Arrays.equals(p.signingInfo.getApkContentsSigners(),installed.signingInfo.getApkContentsSigners()))throw new IOException("APK imzası mevcut uygulamayla uyuşmuyor.");
            if(apk.exists())apk.delete();if(!tmp.renameTo(apk))throw new IOException("cache move");
        }catch(Exception e){error=e.getMessage();}
        final String err=error;a.runOnUiThread(()->{downloading=false;if(closed||a.isFinishing())return;if(err!=null){toast("Güncelleme yüklenemedi: "+err);return;}install();});});
    }
    void install(){
        if(closed||!apk.exists())return;
        if(!a.getPackageManager().canRequestPackageInstalls()){
            new AlertDialog.Builder(a).setTitle("Kurulum izni").setMessage("Android'in güncellemeyi kurabilmesi için VCamera'ya bu kaynaktan uygulama yükleme izni ver.").setNegativeButton("İptal",null).setPositiveButton("Ayarlara git",(d,w)->{permissionPending=true;try{a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));}catch(Exception e){permissionPending=false;toast("Kurulum ayarı açılamadı.");}}).show();return;
        }
        try{Uri uri=FileProvider.getUriForFile(a,a.getPackageName()+".updates",apk);Intent intent=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);a.startActivity(intent);}catch(Exception e){toast("Android kurulum ekranı açılamadı.");}
    }
    void close(){closed=true;worker.shutdownNow();}
}
