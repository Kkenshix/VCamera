package com.veloria.vcamera;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.util.*;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.camera.core.*;
import androidx.camera.camera2.interop.Camera2CameraInfo;
import androidx.camera.camera2.interop.Camera2Interop;
import android.animation.ValueAnimator;
import androidx.camera.core.resolutionselector.*;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.*;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import androidx.media3.common.MediaItem;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.transformer.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

@UnstableApi
public class MainActivity extends ComponentActivity {
    final int BLACK=Color.BLACK, WHITE=Color.WHITE, GRAY=0xff202020;
    final Handler handler=new Handler(Looper.getMainLooper());
    final ExecutorService io=Executors.newSingleThreadExecutor();
    final ExecutorService photoIo=Executors.newFixedThreadPool(2);
    Executor main;
    FrameLayout root, previewFrame;
    LinearLayout controls, tools, modes;
    View focusMark; boolean recordControlsHidden=false; final Runnable hideRecordingControls=()->setRecordingControlsHidden(true); final Runnable hideFocus=()->{if(focusMark!=null)focusMark.setVisibility(View.GONE);};
    TextView shutter, flash, indicator, zoomLabel, zoomHud, menu, flip, galleryButton, photoMode, videoMode, wideButton, normalButton, teleButton;
    LinearLayout topBar, lensBar;
    CameraInfo wideInfo; String widePhysicalId,wideParentId; String lensError=""; final Set<String> rejectedWide=new HashSet<>(); float wideBase=1f, pendingZoom=1f, mainMin=1f, mainMax=8f; boolean wideFailed=false;
    ZoomDial zoomDial; boolean dialOpening=false; final Runnable hideDial=()->dismissDial();
    List<Media> galleryItems=new ArrayList<>(); int photoIndex=-1; FrameLayout photoStage; ImageView photoImage; TextView photoCount; boolean photoMoving=false; boolean wideActive=false, preserveZoom=false;
    ValueAnimator zoomAnimator; boolean hudAnimatingIn=false;
    final Map<View,Boolean> visibilityTargets=new WeakHashMap<>();
    final Runnable hideZoom=()->hideZoomHud();
    PreviewView preview, aux;
    ProcessCameraProvider provider;
    androidx.camera.core.Camera camera, torchCamera;
    ImageCapture photo;
    VideoCapture<Recorder> video;
    Recording recording;
    CameraManager manager;
    String ledId;
    boolean front=false, movie=false, torch=false, desiredTorch=false, minimal=false, expanded=false, cameraScreen=false, busy=false, counting=false, finalizing=false, exporting=false;
    boolean concurrent=false, stabilize=false, sound=true, frontFlashCompatibility=false, forceConcurrent=false;
    int timer=0, fps=30, quality=1, bindGeneration=0, countdownToken=0;
    // 0 = performance, 1 = balanced, 2 = night. Settings are retained across launches.
    int performanceProfile=1;
    boolean hdrRequested=false, physicalInterop=false;
    boolean mirrorFrontPhotos=true;
    String physicalInteropKey="";
    static final String[] PROFILE_NAMES={"Performans","Dengeli","Gece"};
    Preview activePreview;
    volatile CameraTelemetry telemetry=new CameraTelemetry();
    String cameraPlan="Henüz kamera açılmadı", lowLightStatus="Kapalı", lastVideoStats="Henüz kayıt yok";
    String activeResolution="—";
    int requestedBitrate=0;
    Range<Integer> appliedFps=null;
    boolean actualHdr=false;
    String ratio="3:4";
    float zoom=1f;
    long recordStart=0;
    VideoView player;
    StudioEditor studio;
    int screen=0; // 0 camera, 1 gallery, 2 photo, 3 editor
    final LinkedHashMap<Uri,Media> recentMedia=new LinkedHashMap<>();
    UpdateManager updater;
    Transformer transformer;
    File exportFile;
    volatile long galleryGeneration=0;
    ActivityResultLauncher<String[]> cameraPermission, galleryPermission;
    ActivityResultLauncher<String[]> pickVideo;
    ActivityResultLauncher<String> micPermission;
    ActivityResultLauncher<androidx.activity.result.IntentSenderRequest> deletePermission;
    final LinkedHashSet<Uri> selectedMedia=new LinkedHashSet<>();
    final ArrayDeque<Uri> legacyDeletes=new ArrayDeque<>();
    final ArrayList<Uri> pendingDeletes=new ArrayList<>();
    Uri legacyPending; int deletedCount=0; boolean deleting=false, selectionMode=false;
    float photoScale=1f,photoX=0f,photoY=0f;
    final ArrayDeque<Segment> splitExports=new ArrayDeque<>(); int splitTotal=0,splitSaved=0;
    final CameraManager.TorchCallback torchCallback=new CameraManager.TorchCallback(){
        @Override public void onTorchModeChanged(String id,boolean enabled){
            if(id.equals(ledId)){torch=enabled; if(cameraScreen) refreshFlash();}
        }
        @Override public void onTorchModeUnavailable(String id){
            if(id.equals(ledId)){torch=false; if(cameraScreen) refreshFlash();}
        }
    };

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        main=ContextCompat.getMainExecutor(this);
        manager=(CameraManager)getSystemService(CAMERA_SERVICE);
        cameraPermission=registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),r->{
            if(granted(Manifest.permission.CAMERA)) showCamera(); else {showGallery(false);toast("Kamera izni gerekli.");}
        });
        galleryPermission=registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(),r->{if(screen==1)showGallery(false);});
        deletePermission=registerForActivityResult(new ActivityResultContracts.StartIntentSenderForResult(),r->onDeleteResult(r.getResultCode()==RESULT_OK));
        micPermission=registerForActivityResult(new ActivityResultContracts.RequestPermission(),r->{if(cameraScreen && movie && !busy) startCountdown();});
        pickVideo=registerForActivityResult(new ActivityResultContracts.OpenDocument(),u->{if(u!=null) openEditor(u);});
        android.content.SharedPreferences settings=getSharedPreferences("camera-performance",MODE_PRIVATE);
        performanceProfile=Math.max(0,Math.min(2,settings.getInt("profile",1)));
        fps=settings.getInt("fps",30);if(fps!=24&&fps!=30&&fps!=60)fps=30;
        quality=Math.max(0,Math.min(2,settings.getInt("quality",1)));hdrRequested=settings.getBoolean("hdr",false);
        mirrorFrontPhotos=settings.getBoolean("mirrorFrontPhotos",true);
        findLed(); restoreRecent(); updater=new UpdateManager(this);
        if(state!=null&&state.getBoolean("deleting")){deleting=true;ArrayList<String> pending=state.getStringArrayList("pendingDeletes");if(pending!=null)for(String u:pending)pendingDeletes.add(Uri.parse(u));ArrayList<String> legacy=state.getStringArrayList("legacyDeletes");if(legacy!=null)for(String u:legacy)legacyDeletes.add(Uri.parse(u));String lp=state.getString("legacyPending");legacyPending=lp==null?null:Uri.parse(lp);deletedCount=state.getInt("deletedCount");showGallery(false);}else requestCamera();
    }
    boolean granted(String p){return ContextCompat.checkSelfPermission(this,p)==PackageManager.PERMISSION_GRANTED;}
    void findLed(){
        try{
            for(String id:manager.getCameraIdList()){
                CameraCharacteristics c=manager.getCameraCharacteristics(id);
                if(Boolean.TRUE.equals(c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)) &&
                    Objects.equals(c.get(CameraCharacteristics.LENS_FACING),CameraCharacteristics.LENS_FACING_BACK)){ledId=id;break;}
            }
            manager.registerTorchCallback(torchCallback,handler);
        }catch(Exception ignored){}
    }
    int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    GradientDrawable bg(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    TextView text(String s,int size){TextView t=new TextView(this);t.setText(s);t.setTextColor(WHITE);t.setTextSize(size);t.setGravity(Gravity.CENTER);return t;}
    TextView button(String s,Runnable r){TextView t=text(s,16);t.setBackground(bg(GRAY,24));t.setPadding(dp(14),dp(12),dp(14),dp(12));t.setOnClickListener(v->r.run());pressMotion(t);return t;}
    void pressMotion(View v){
        v.setOnTouchListener((view,e)->{
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){view.animate().cancel();view.animate().scaleX(.92f).scaleY(.92f).setDuration(95).start();}
            else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){view.animate().cancel();view.animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(new android.view.animation.OvershootInterpolator(.8f)).start();}
            return false;
        });
    }
    void enter(View v,float offset,long duration){
        v.setAlpha(0f);v.setTranslationY(dp(offset));v.animate().alpha(1f).translationY(0f).setDuration(duration).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }
    void animateVisibility(View v,boolean show,boolean slide){
        if(v==null)return;Boolean prev=visibilityTargets.put(v,show);
        if(prev!=null&&prev==show)return;
        v.animate().cancel();
        if(show){
            if(v.getVisibility()!=View.VISIBLE){v.setAlpha(0f);v.setTranslationX(slide?dp(18):0);v.setTranslationY(slide?0:dp(8));v.setVisibility(View.VISIBLE);}
            v.animate().alpha(1f).translationX(0).translationY(0).setDuration(220).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }else{
            if(v.getVisibility()!=View.VISIBLE||prev==null){v.setVisibility((v==flip||v==galleryButton)?View.INVISIBLE:View.GONE);return;}
            v.animate().alpha(0f).translationX(slide?dp(18):0).translationY(slide?0:dp(8)).setDuration(160).withEndAction(()->{
                if(Boolean.FALSE.equals(visibilityTargets.get(v)))v.setVisibility((v==flip||v==galleryButton)?View.INVISIBLE:View.GONE);
            }).start();
        }
    }
    void pulse(View v){
        if(v==null)return;v.animate().cancel();v.setScaleX(.88f);v.setScaleY(.88f);
        v.animate().scaleX(1).scaleY(1).setDuration(210).setInterpolator(new android.view.animation.OvershootInterpolator(.8f)).start();
    }
    void hideZoomHud(){
        TextView hud=zoomHud;if(hud==null)return;hudAnimatingIn=false;hud.animate().cancel();
        hud.animate().alpha(0f).translationY(dp(4)).setDuration(180).withEndAction(()->{if(hud==zoomHud&&hud.getAlpha()==0f)hud.setVisibility(View.INVISIBLE);}).start();
    }
    void resetZoomHud(){
        handler.removeCallbacks(hideZoom);hudAnimatingIn=false;if(zoomHud!=null){zoomHud.animate().cancel();zoomHud.setAlpha(0f);zoomHud.setVisibility(View.GONE);}
    }
    void showZoomHud(){
        if(!cameraScreen||zoomHud==null)return;
        TextView hud=zoomHud;handler.removeCallbacks(hideZoom);if(hud.getVisibility()!=View.VISIBLE)hud.animate().cancel();
        hud.setText(String.format(Locale.US,"%.1f×",zoom));
        hud.setContentDescription(String.format(Locale.US,"Yakınlaştırma %.1f kat, %d yüzde",zoom,Math.round(zoom*100)));
        if(hud.getVisibility()!=View.VISIBLE){hud.setAlpha(0f);hud.setTranslationY(dp(4));hud.setVisibility(View.VISIBLE);}
        if(hud.getAlpha()<.99f&&!hudAnimatingIn){hudAnimatingIn=true;hud.animate().alpha(1f).translationY(0f).setDuration(140).withEndAction(()->hudAnimatingIn=false).start();}else if(hud.getAlpha()>=.99f)hud.setTranslationY(0f);
        handler.postDelayed(hideZoom,Math.abs(zoom-1f)<.05f?1000:3000);
    }
    LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    void add(LinearLayout l,View v){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(0,dp(5),0,dp(5));l.addView(v,p);}
    void cell(LinearLayout l,View v){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.setMargins(dp(4),0,dp(4),0);l.addView(v,p);}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    void fullscreen(boolean cameraMode){
        Window window=getWindow();
        if(Build.VERSION.SDK_INT>=28){WindowManager.LayoutParams lp=window.getAttributes();lp.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER;window.setAttributes(lp);}
        window.getDecorView().setSystemUiVisibility(cameraMode?View.SYSTEM_UI_FLAG_FULLSCREEN:0);
        window.setStatusBarColor(BLACK);window.setNavigationBarColor(BLACK);
        if(Build.VERSION.SDK_INT>=30){
            window.setDecorFitsSystemWindows(false);
            WindowInsetsController controller=window.getInsetsController();
            if(controller!=null){controller.show(WindowInsets.Type.navigationBars());if(cameraMode)controller.hide(WindowInsets.Type.statusBars());else controller.show(WindowInsets.Type.statusBars());}
        }else window.getDecorView().setSystemUiVisibility(cameraMode?View.SYSTEM_UI_FLAG_FULLSCREEN:0);
    }
    void base(boolean cameraMode){
        fullscreen(cameraMode);root=new FrameLayout(this);root.setBackgroundColor(BLACK);
        if(Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener((v,i)->{
            android.graphics.Insets a=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            android.graphics.Insets cut=i.getInsetsIgnoringVisibility(WindowInsets.Type.displayCutout());
            int top=Math.max(a.top,cut.top);
            if(cameraMode)top=Math.max(top,Math.max(dp(26),i.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top));
            v.setPadding(Math.max(a.left,cut.left),top,Math.max(a.right,cut.right),Math.max(a.bottom,cut.bottom));return i;
        });
        setContentView(root);root.requestApplyInsets();enter(root,6,240);
    }
    void requestCamera(){
        if(exporting)return;
        if(granted(Manifest.permission.CAMERA))showCamera();
        else cameraPermission.launch(new String[]{Manifest.permission.CAMERA});
    }
    void askGallery(){
        if(Build.VERSION.SDK_INT>=34)galleryPermission.launch(new String[]{Manifest.permission.READ_MEDIA_IMAGES,Manifest.permission.READ_MEDIA_VIDEO,Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED});
        else if(Build.VERSION.SDK_INT>=33)galleryPermission.launch(new String[]{Manifest.permission.READ_MEDIA_IMAGES,Manifest.permission.READ_MEDIA_VIDEO});
        else galleryPermission.launch(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE});
    }
    static class Media {Uri uri;String name;boolean video;long date;Media(Uri u,String n,boolean v,long d){uri=u;name=n;video=v;date=d;}}
    boolean hasGalleryAccess(){
        return Build.VERSION.SDK_INT>=33?granted(Manifest.permission.READ_MEDIA_IMAGES)&&granted(Manifest.permission.READ_MEDIA_VIDEO):granted(Manifest.permission.READ_EXTERNAL_STORAGE);
    }
    void restoreRecent(){
        try{org.json.JSONArray a=new org.json.JSONArray(getPreferences(0).getString("recentMedia","[]"));for(int i=0;i<a.length();i++){org.json.JSONObject m=a.getJSONObject(i);Uri u=Uri.parse(m.getString("uri"));recentMedia.put(u,new Media(u,m.optString("name","VCamera"),m.getBoolean("video"),m.getLong("date")));}}catch(Exception ignored){}
    }
    void rememberMedia(Uri uri,boolean video){
        if(uri==null||uri.equals(Uri.EMPTY))return;
        recentMedia.put(uri,new Media(uri,"VCamera",video,System.currentTimeMillis()));
        while(recentMedia.size()>250)recentMedia.remove(recentMedia.keySet().iterator().next());
        persistRecent();
        if(cameraScreen&&galleryButton!=null)loadGalleryThumbnail(galleryButton);
    }
    void persistRecent(){
        org.json.JSONArray a=new org.json.JSONArray();for(Media m:recentMedia.values())try{a.put(new org.json.JSONObject().put("uri",m.uri.toString()).put("name",m.name).put("video",m.video).put("date",m.date));}catch(Exception ignored){}
        getPreferences(0).edit().putString("recentMedia",a.toString()).apply();
    }
    List<Media> queryMedia(List<Media> saved){
        Map<Uri,Media> found=new HashMap<>();
        for(Media m:saved){try(android.os.ParcelFileDescriptor fd=getContentResolver().openFileDescriptor(m.uri,"r")){if(fd!=null)found.put(m.uri,m);}catch(Exception ignored){}}
        for(boolean video:new boolean[]{true,false}){
            Uri collection=video?MediaStore.Video.Media.EXTERNAL_CONTENT_URI:MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            try(Cursor c=getContentResolver().query(collection,new String[]{"_id","_display_name","date_added",MediaStore.MediaColumns.VOLUME_NAME},"is_pending=0",null,"date_added DESC")){
                if(c!=null){int count=0;while(c.moveToNext()&&count++<250){long id=c.getLong(0);String volume=c.getString(3);Uri specific=volume==null?collection:(video?MediaStore.Video.Media.getContentUri(volume):MediaStore.Images.Media.getContentUri(volume));Uri uri=ContentUris.withAppendedId(specific,id);found.remove(ContentUris.withAppendedId(collection,id));found.put(uri,new Media(uri,c.getString(1),video,c.getLong(2)*1000L));}}
            }catch(Exception ignored){}
        }
        List<Media> items=new ArrayList<>(found.values());items.sort((a,b)->Long.compare(b.date,a.date));return items;
    }
    void closeStudio(){if(studio!=null){studio.release();studio=null;}}
    void showGallery(boolean first){
        if(exporting)return;closeStudio();stopCamera();stopPlayer();screen=1;base(false);
        selectedMedia.clear();selectionMode=false;galleryItems=new ArrayList<>();
        long gen=++galleryGeneration;
        LinearLayout page=column();page.setPadding(dp(16),dp(14),dp(16),dp(14));root.addView(page,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout head=row();TextView title=text("VCamera",26);title.setTypeface(null,Typeface.BOLD);title.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        head.addView(button("‹",this::requestCamera));head.addView(title,new LinearLayout.LayoutParams(0,dp(54),1));head.addView(button("Kamera",this::requestCamera));add(page,head);
        LinearLayout actions=row();cell(actions,button("Video seç",()->pickVideo.launch(new String[]{"video/*"})));if(!hasGalleryAccess())cell(actions,button("Medya izni",this::askGallery));add(page,actions);
        LinearLayout selection=row();TextView label=text("Galeri",18);label.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);selection.addView(label,new LinearLayout.LayoutParams(0,dp(48),1));
        TextView select=button("Seç",()->{}),all=button("Tümü",()->{}),remove=button("Sil",()->{});selection.addView(select);selection.addView(all);selection.addView(remove);add(page,selection);
        final Map<Uri,FrameLayout> tiles=new LinkedHashMap<>();final Map<Uri,TextView> marks=new LinkedHashMap<>();
        Runnable refresh=()->{
            label.setText(selectionMode?selectedMedia.size()+" seçildi":"Galeri");select.setText(selectionMode?"İptal":"Seç");
            all.setVisibility(selectionMode?View.VISIBLE:View.GONE);remove.setVisibility(selectionMode?View.VISIBLE:View.GONE);
            remove.setEnabled(!selectedMedia.isEmpty()&&!deleting);remove.setAlpha(remove.isEnabled()?1f:.45f);
            all.setText(!galleryItems.isEmpty()&&selectedMedia.size()==galleryItems.size()?"Temizle":"Tümü");
            for(Map.Entry<Uri,FrameLayout> entry:tiles.entrySet()){
                boolean checked=selectedMedia.contains(entry.getKey());TextView mark=marks.get(entry.getKey());
                mark.setVisibility(selectionMode?View.VISIBLE:View.GONE);mark.setText(checked?"✓":"○");mark.setBackground(bg(checked?0xff3978cf:0xaa161616,18));
                entry.getValue().setSelected(checked);
            }
        };
        select.setOnClickListener(v->{if(deleting)return;selectionMode=!selectionMode;selectedMedia.clear();refresh.run();});
        all.setOnClickListener(v->{if(deleting)return;if(selectedMedia.size()==galleryItems.size())selectedMedia.clear();else for(Media m:galleryItems)selectedMedia.add(m.uri);refresh.run();});
        remove.setOnClickListener(v->confirmDelete(new ArrayList<>(selectedMedia)));refresh.run();
        ScrollView scroll=new ScrollView(this);LinearLayout grid=column();scroll.addView(grid);page.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        add(grid,text("Yükleniyor…",15));List<Media> saved=new ArrayList<>(recentMedia.values());
        io.execute(()->{
            List<Media> items=queryMedia(saved);
            main.execute(()->{
                if(gen!=galleryGeneration||cameraScreen||isFinishing())return;
                grid.removeAllViews();galleryItems=new ArrayList<>(items);
                if(items.isEmpty()){add(grid,text("Henüz medya yok. Kamera ile çek veya Video seç.",16));refresh.run();return;}
                LinearLayout line=null;
                for(int i=0;i<items.size();i++){
                    Media m=items.get(i);if(i%3==0){line=row();add(grid,line);}
                    FrameLayout tile=new FrameLayout(this);tile.setBackground(bg(GRAY,10));tile.setClipToOutline(true);
                    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(122),1);lp.setMargins(dp(3),dp(3),dp(3),dp(3));line.addView(tile,lp);
                    ImageView image=new ImageView(this);image.setScaleType(ImageView.ScaleType.CENTER_CROP);tile.addView(image,new FrameLayout.LayoutParams(-1,-1));
                    View tag=new MediaGlyph(m.video);tag.setBackground(bg(0xaa000000,12));tile.addView(tag,new FrameLayout.LayoutParams(dp(32),dp(32),Gravity.BOTTOM|Gravity.RIGHT));
                    TextView mark=text("○",20);FrameLayout.LayoutParams mp=new FrameLayout.LayoutParams(dp(34),dp(34),Gravity.TOP|Gravity.RIGHT);mp.setMargins(0,dp(5),dp(5),0);tile.addView(mark,mp);tiles.put(m.uri,tile);marks.put(m.uri,mark);
                    tile.setContentDescription(m.name);pressMotion(tile);
                    Runnable toggle=()->{if(!selectedMedia.add(m.uri))selectedMedia.remove(m.uri);refresh.run();};
                    tile.setOnClickListener(v->{if(deleting)return;if(selectionMode)toggle.run();else if(m.video)openEditor(m.uri);else openPhoto(m.uri);});
                    tile.setOnLongClickListener(v->{if(!deleting){selectionMode=true;selectedMedia.add(m.uri);refresh.run();}return true;});
                    io.execute(()->{if(gen!=galleryGeneration)return;try{android.graphics.Bitmap bitmap=getContentResolver().loadThumbnail(m.uri,new Size(320,320),null);main.execute(()->{if(gen==galleryGeneration)image.setImageBitmap(bitmap);});}catch(Exception ignored){}});
                }
                if(items.size()%3!=0)for(int i=items.size()%3;i<3;i++){View spacer=new View(this);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(122),1);lp.setMargins(dp(3),dp(3),dp(3),dp(3));line.addView(spacer,lp);}
                refresh.run();
            });
        });
        if(first&&!hasGalleryAccess()&&!getPreferences(0).getBoolean("galleryAsked",false)){getPreferences(0).edit().putBoolean("galleryAsked",true).apply();askGallery();}
    }
    void confirmDelete(List<Uri> uris){
        if(deleting||exporting||uris.isEmpty())return;
        if(Build.VERSION.SDK_INT>=30){
            deleting=true;pendingDeletes.clear();pendingDeletes.addAll(new LinkedHashSet<>(uris));
            try{android.app.PendingIntent request=MediaStore.createDeleteRequest(getContentResolver(),pendingDeletes);deletePermission.launch(new androidx.activity.result.IntentSenderRequest.Builder(request.getIntentSender()).build());}
            catch(Exception e){deleting=false;pendingDeletes.clear();toast("Silme isteği başlatılamadı.");}
        }else customDialog("Medya sil",uris.size()+" dosya cihazdan kalıcı olarak silinecek.",null,"İptal",null,"Sil",()->{
            deleting=true;deletedCount=0;legacyDeletes.clear();legacyDeletes.addAll(new LinkedHashSet<>(uris));continueLegacyDelete();
        });
    }
    void continueLegacyDelete(){
        while(!legacyDeletes.isEmpty()){
            Uri u=legacyDeletes.removeFirst();
            try{if(getContentResolver().delete(u,null,null)>0){recentMedia.remove(u);deletedCount++;}}
            catch(android.app.RecoverableSecurityException e){
                legacyPending=u;try{deletePermission.launch(new androidx.activity.result.IntentSenderRequest.Builder(e.getUserAction().getActionIntent().getIntentSender()).build());return;}catch(Exception ignored){legacyPending=null;}
            }catch(Exception ignored){}
        }
        finishDelete(deletedCount);
    }
    void onDeleteResult(boolean approved){
        if(!deleting)return;
        if(Build.VERSION.SDK_INT>=30){
            int n=approved?pendingDeletes.size():0;if(approved)for(Uri u:pendingDeletes)recentMedia.remove(u);pendingDeletes.clear();finishDelete(n);
        }else{
            Uri u=legacyPending;legacyPending=null;if(approved&&u!=null)try{if(getContentResolver().delete(u,null,null)>0){recentMedia.remove(u);deletedCount++;}}catch(Exception ignored){}
            continueLegacyDelete();
        }
    }
    void finishDelete(int n){deleting=false;persistRecent();toast(n>0?n+" dosya silindi.":"Dosya silinmedi.");if(n>0||screen==1)showGallery(false);}
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);out.putBoolean("deleting",deleting);if(deleting){ArrayList<String> pending=new ArrayList<>(),legacy=new ArrayList<>();for(Uri u:pendingDeletes)pending.add(u.toString());for(Uri u:legacyDeletes)legacy.add(u.toString());out.putStringArrayList("pendingDeletes",pending);out.putStringArrayList("legacyDeletes",legacy);out.putString("legacyPending",legacyPending==null?null:legacyPending.toString());out.putInt("deletedCount",deletedCount);}
    }
    void openPhoto(Uri u){
        closeStudio();++galleryGeneration;stopCamera();screen=2;base(false);photoMoving=false;photoIndex=-1;photoScale=1f;photoX=photoY=0f;
        for(int i=0;i<galleryItems.size();i++)if(galleryItems.get(i).uri.equals(u)){photoIndex=i;break;}
        if(photoIndex<0){galleryItems=new ArrayList<>(Collections.singletonList(new Media(u,"Fotoğraf",false,0)));photoIndex=0;}
        photoStage=new FrameLayout(this);root.addView(photoStage,new FrameLayout.LayoutParams(-1,-1));
        photoImage=makePhoto(galleryItems.get(photoIndex).uri);photoStage.addView(photoImage,new FrameLayout.LayoutParams(-1,-1));
        photoCount=text("",13);FrameLayout.LayoutParams counter=new FrameLayout.LayoutParams(-2,dp(40),Gravity.TOP|Gravity.CENTER_HORIZONTAL);photoCount.setBackground(bg(0xaa161616,20));photoCount.setPadding(dp(12),0,dp(12),0);photoStage.addView(photoCount,counter);
        updatePhotoCount();place(root,button("‹",()->showGallery(false)),Gravity.TOP|Gravity.LEFT,12,8);
        LinearLayout footer=row();cell(footer,button("Kırp",()->{if(!photoMoving&&!deleting)openPhotoCrop(galleryItems.get(photoIndex).uri);}));cell(footer,button("Sil",()->{if(!photoMoving)confirmDelete(Collections.singletonList(galleryItems.get(photoIndex).uri));}));
        FrameLayout.LayoutParams fp=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);fp.setMargins(dp(12),0,dp(12),dp(12));root.addView(footer,fp);
        ScaleGestureDetector pinch=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector d){if(!photoMoving)zoomPhoto(photoScale*d.getScaleFactor(),d.getFocusX(),d.getFocusY());return true;}
        });
        pinch.setQuickScaleEnabled(false);
        GestureDetector taps=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onDoubleTap(MotionEvent e){if(!photoMoving)zoomPhoto(photoScale>1.01f?1f:2.5f,e.getX(),e.getY());return true;}
        });
        photoStage.setOnTouchListener(new View.OnTouchListener(){
            float downX,downY,lastX,lastY;boolean horizontal,multi;
            public boolean onTouch(View v,MotionEvent e){
                pinch.onTouchEvent(e);taps.onTouchEvent(e);
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:downX=lastX=e.getX();downY=lastY=e.getY();horizontal=false;multi=false;return true;
                    case MotionEvent.ACTION_POINTER_DOWN:multi=true;horizontal=false;if(!photoMoving)applyPhotoTransform();return true;
                    case MotionEvent.ACTION_POINTER_UP:multi=true;return true;
                    case MotionEvent.ACTION_MOVE:
                        if(photoMoving||multi||pinch.isInProgress())return true;
                        float x=e.getX(),y=e.getY();if(photoScale>1.01f){photoX+=x-lastX;photoY+=y-lastY;applyPhotoTransform();}
                        else{float dx=x-downX;if(Math.abs(dx)>dp(10)&&Math.abs(dx)>Math.abs(y-downY))horizontal=true;if(horizontal)photoImage.setTranslationX(dx*.85f);}
                        lastX=x;lastY=y;return true;
                    case MotionEvent.ACTION_UP:
                        if(!photoMoving&&photoScale<=1.01f&&!multi&&horizontal&&Math.abs(e.getX()-downX)>dp(45))slidePhoto(e.getX()<downX?1:-1);
                        else if(!photoMoving)applyPhotoTransform();return true;
                    case MotionEvent.ACTION_CANCEL:if(!photoMoving)applyPhotoTransform();return true;
                }return true;
            }
        });
    }
    void zoomPhoto(float next,float x,float y){
        next=Math.max(1f,Math.min(5f,next));float factor=next/photoScale;
        float cx=x-photoStage.getWidth()/2f,cy=y-photoStage.getHeight()/2f;
        photoX=cx-(cx-photoX)*factor;photoY=cy-(cy-photoY)*factor;photoScale=next;applyPhotoTransform();
    }
    void applyPhotoTransform(){
        if(photoImage==null)return;float w=photoStage.getWidth(),h=photoStage.getHeight(),iw=w,ih=h;
        android.graphics.drawable.Drawable d=photoImage.getDrawable();if(d!=null&&d.getIntrinsicWidth()>0&&d.getIntrinsicHeight()>0){float fit=Math.min(w/d.getIntrinsicWidth(),h/d.getIntrinsicHeight());iw=d.getIntrinsicWidth()*fit;ih=d.getIntrinsicHeight()*fit;}
        float mx=Math.max(0,(iw*photoScale-w)/2),my=Math.max(0,(ih*photoScale-h)/2);
        photoX=Math.max(-mx,Math.min(mx,photoX));photoY=Math.max(-my,Math.min(my,photoY));photoImage.animate().cancel();photoImage.setScaleX(photoScale);photoImage.setScaleY(photoScale);photoImage.setTranslationX(photoX);photoImage.setTranslationY(photoY);
    }
    void openPhotoCrop(Uri u){if(exporting)return;++galleryGeneration;screen=4;base(false);new PhotoCropEditor(this,u).build(root);}
    ImageView makePhoto(Uri uri){
        ImageView image=new ImageView(this);image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        photoIo.execute(()->{try{android.graphics.Bitmap bm=android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(getContentResolver(),uri),(decoder,info,source)->{int w=info.getSize().getWidth(),h=info.getSize().getHeight();float scale=Math.min(1f,3200f/Math.max(w,h));decoder.setTargetSize(Math.max(1,Math.round(w*scale)),Math.max(1,Math.round(h*scale)));});main.execute(()->{if(screen==2)image.setImageBitmap(bm);});}catch(Exception ignored){}});
        return image;
    }
    void updatePhotoCount(){if(photoCount!=null){int current=0,total=0;for(int i=0;i<galleryItems.size();i++){if(!galleryItems.get(i).video){total++;if(i<=photoIndex)current++;}}photoCount.setText(current+" / "+total);}}
    void slidePhoto(int direction){
        int next=photoIndex+direction;while(next>=0&&next<galleryItems.size()&&galleryItems.get(next).video)next+=direction;
        if(next<0||next>=galleryItems.size()){photoImage.animate().translationX(0).setDuration(200).start();return;}
        photoScale=1f;photoX=photoY=0f;photoMoving=true;ImageView old=photoImage, incoming=makePhoto(galleryItems.get(next).uri);FrameLayout stage=photoStage;float width=Math.max(stage.getWidth(),dp(300));
        incoming.setTranslationX(direction*width);stage.addView(incoming,0,new FrameLayout.LayoutParams(-1,-1));photoIndex=next;photoImage=incoming;updatePhotoCount();
        old.animate().translationX(-direction*width).alpha(.6f).setDuration(240).withEndAction(()->stage.removeView(old)).start();
        incoming.animate().translationX(0).setDuration(240).setInterpolator(new android.view.animation.DecelerateInterpolator()).withEndAction(()->photoMoving=false).start();
    }
    void place(FrameLayout parent,View v,int gravity,int x,int y){FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(-2,-2,gravity);p.setMargins(dp(x),dp(y),dp(x),dp(y));parent.addView(v,p);}
    void showCamera(){
        closeStudio();++galleryGeneration;stopPlayer();screen=0;cameraScreen=true;minimal=false;expanded=false;recordControlsHidden=false;handler.removeCallbacks(hideRecordingControls);base(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        previewFrame=new FrameLayout(this);root.addView(previewFrame,new FrameLayout.LayoutParams(-1,-1));layoutPreviewArea();
        preview=new PreviewView(this);preview.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);preview.setScaleType(PreviewView.ScaleType.FILL_CENTER);
        previewFrame.addView(preview,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        aux=new PreviewView(this);aux.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        FrameLayout.LayoutParams ap=new FrameLayout.LayoutParams(dp(2),dp(2),Gravity.TOP|Gravity.LEFT);previewFrame.addView(aux,ap);aux.setAlpha(0.01f);
        previewFrame.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(r-l!=or-ol||b-t!=ob-ot)sizePreview();});
        ScaleGestureDetector pinch=new ScaleGestureDetector(this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){@Override public boolean onScale(ScaleGestureDetector d){if(camera!=null&&!busy){if(recording!=null)revealRecordingControls();if(zoomAnimator!=null)zoomAnimator.cancel();setZoom(zoom*d.getScaleFactor());showDial();}return true;}});
        
        GestureDetector restore=new GestureDetector(this,new GestureDetector.SimpleOnGestureListener(){@Override public boolean onDown(MotionEvent e){return true;}@Override public boolean onDoubleTap(MotionEvent e){if(minimal){minimal=false;updateControls();return true;}return false;}
            @Override public boolean onSingleTapUp(MotionEvent e){
                if(recording!=null)revealRecordingControls();
                if(camera!=null)focusAt(e.getX(),e.getY());
                return true;
            }});
        preview.setOnTouchListener((v,e)->{pinch.onTouchEvent(e);if(!pinch.isInProgress())restore.onTouchEvent(e);return true;});
        focusMark=new View(this);focusMark.setVisibility(View.GONE);GradientDrawable focusBg=bg(Color.TRANSPARENT,8);focusBg.setStroke(dp(2),0xffffd54f);focusMark.setBackground(focusBg);
        previewFrame.addView(focusMark,new FrameLayout.LayoutParams(dp(54),dp(54),Gravity.TOP|Gravity.LEFT));
        indicator=text("",20);indicator.setTypeface(null,Typeface.BOLD);place(root,indicator,Gravity.TOP|Gravity.CENTER_HORIZONTAL,12,22);
        controls=column();controls.setGravity(Gravity.CENTER);FrameLayout.LayoutParams cp=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);cp.setMargins(0,0,0,0);root.addView(controls,cp);controls.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(b-t!=ob-ot)layoutPreviewArea();});
        controls.setBackgroundColor(Color.TRANSPARENT);controls.setPadding(0,dp(2),0,0);controls.setClipChildren(false);controls.setClipToPadding(false);
        topBar=row();topBar.setGravity(Gravity.CENTER_VERTICAL);topBar.setBackgroundColor(BLACK);
        FrameLayout.LayoutParams topParams=new FrameLayout.LayoutParams(-1,dp(48),Gravity.TOP);root.addView(topBar,topParams);topBar.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(b-t!=ob-ot)layoutPreviewArea();});
        TextView timerButton=iconButton("◷","Geri sayım",this::chooseTimer);addTopIcon(timerButton);topBar.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
        TextView aspectButton=iconButton("▣","Çekim oranı",this::chooseRatio);addTopIcon(aspectButton);topBar.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
        menu=iconButton("⋯","Kontrolleri genişlet",()->{expanded=!expanded;updateControls();});addTopIcon(menu);topBar.setPadding(dp(14),0,dp(14),0);
        lensBar=row();lensBar.setGravity(Gravity.CENTER);lensBar.setBackground(bg(0x55000000,24));
        wideButton=iconButton("0.5×","Ultra geniş kamera",this::requestWide);normalButton=iconButton("1×","Normal kamera",()->smoothZoom(1f));teleButton=iconButton("2×","2 kat yakınlaştır",()->smoothZoom(2f));
        for(TextView v:new TextView[]{wideButton,normalButton,teleButton}){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(36),dp(34));lp.setMargins(dp(0),0,dp(0),0);lensBar.addView(v,lp);v.setOnLongClickListener(view->{showDial();return true;});v.setOnTouchListener(new View.OnTouchListener(){float x;boolean drag=false;public boolean onTouch(View view,MotionEvent e){if(e.getActionMasked()==MotionEvent.ACTION_DOWN){x=e.getRawX();drag=false;return false;}if(e.getActionMasked()==MotionEvent.ACTION_MOVE&&Math.abs(e.getRawX()-x)>dp(7)){drag=true;view.cancelLongPress();showDial();dialDrag(e.getRawX()-x);x=e.getRawX();return true;}if(e.getActionMasked()==MotionEvent.ACTION_UP&&drag){view.setPressed(false);showDial();return true;}return false;}});}
        LinearLayout.LayoutParams lensParams=new LinearLayout.LayoutParams(-2,dp(38));lensParams.gravity=Gravity.CENTER_HORIZONTAL;lensParams.bottomMargin=dp(8);controls.addView(lensBar,lensParams);
        zoomHud=text("",18);zoomHud.setTypeface(null,Typeface.BOLD);zoomHud.setIncludeFontPadding(false);
        zoomHud.setBackground(bg(0xbb151515,20));zoomHud.setPadding(dp(14),0,dp(14),0);
        LinearLayout.LayoutParams zp=new LinearLayout.LayoutParams(-2,dp(25));zp.gravity=Gravity.CENTER_HORIZONTAL;controls.addView(zoomHud,zp);
        zoomHud.setVisibility(View.GONE);zoomHud.setAlpha(0f);
        LinearLayout bottom=row();bottom.setGravity(Gravity.CENTER);
        galleryButton=iconButton("","Galeri",()->{if(!locked())showGallery(true);});bottom.setPadding(dp(12),0,dp(12),0);LinearLayout leftControls=row();leftControls.setGravity(Gravity.CENTER_VERTICAL|Gravity.LEFT);
        leftControls.addView(galleryButton,new LinearLayout.LayoutParams(dp(48),dp(48)));bottom.addView(leftControls,new LinearLayout.LayoutParams(dp(92),dp(48)));bottom.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));loadGalleryThumbnail(galleryButton);
        shutter=text("",42);shutter.setContentDescription("Çek / durdur");shutter.setOnClickListener(v->capture());pressMotion(shutter);shutter.setOnLongClickListener(v->{minimal=!minimal;updateControls();return true;});
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(dp(72),dp(72));bottom.addView(shutter,sp);bottom.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
        flip=iconButton("↻","Ön arka kamera değiştir",()->{if(!locked()){front=!front;forceConcurrent=false;wideFailed=false;rejectedWide.clear();lensError="";physicalInterop=false;physicalInteropKey="";wideActive=false;preserveZoom=false;rebind();}});LinearLayout rightControls=row();rightControls.setGravity(Gravity.CENTER_VERTICAL|Gravity.RIGHT);
        flash=iconButton("ϟ","Fiziksel flaş",this::toggleTorch);flash.setTextSize(23);rightControls.addView(flash,new LinearLayout.LayoutParams(dp(40),dp(40)));View flashGap=new View(this);rightControls.addView(flashGap,new LinearLayout.LayoutParams(dp(4),1));rightControls.addView(flip,new LinearLayout.LayoutParams(dp(48),dp(48)));bottom.addView(rightControls,new LinearLayout.LayoutParams(dp(92),dp(48)));
        add(controls,bottom);
        modes=row();modes.setGravity(Gravity.CENTER);modes.setBackgroundColor(BLACK);
        photoMode=text("FOTOĞRAF",15);videoMode=text("VİDEO",15);
        for(TextView v:new TextView[]{photoMode,videoMode}){v.setTypeface(null,Typeface.BOLD);v.setPadding(dp(18),dp(8),dp(18),dp(8));pressMotion(v);modes.addView(v);}
        photoMode.setOnClickListener(v->setMode(false));videoMode.setOnClickListener(v->setMode(true));controls.addView(modes,new LinearLayout.LayoutParams(-1,dp(46)));
        tools=column();tools.setBackground(bg(0xee151515,26));tools.setPadding(dp(5),dp(5),dp(5),dp(5));
        add(tools,button("⚙",this::settings));add(tools,button("◷",()->chooseTimer()));add(tools,button("▣",()->chooseRatio()));
        zoomLabel=button("1×",this::chooseZoom);add(tools,zoomLabel);add(tools,button("⛶",()->{minimal=true;expanded=false;updateControls();toast("Kontroller için ekrana çift dokun veya çekim tuşuna uzun bas.");}));
        place(root,tools,Gravity.RIGHT|Gravity.CENTER_VERTICAL,12,0);
        dialOpening=false;zoomDial=new ZoomDial(this);FrameLayout.LayoutParams dialParams=new FrameLayout.LayoutParams(-1,dp(126),Gravity.BOTTOM);dialParams.bottomMargin=dp(184);root.addView(zoomDial,dialParams);controls.bringToFront();zoomDial.setVisibility(View.GONE);
        updateControls();enter(controls,12,240);
        com.google.common.util.concurrent.ListenableFuture<ProcessCameraProvider> f=ProcessCameraProvider.getInstance(this);
        f.addListener(()->{try{provider=f.get();if(cameraScreen)rebind();}catch(Exception e){toast("Kamera başlatılamadı: "+e.getMessage());}},main);
    }
    boolean locked(){return recording!=null||counting||busy||finalizing;}
    TextView iconButton(String glyph,String desc,Runnable action){
        TextView t=button(glyph,action);t.setTextSize(24);t.setPadding(0,0,0,0);t.setContentDescription(desc);return t;
    }
    void addTopIcon(TextView t){
        t.setTextSize(19);t.setBackground(bg(0x55111111,20));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(dp(36),dp(36));p.setMargins(dp(7),0,dp(7),0);topBar.addView(t,p);
    }
    void loadGalleryThumbnail(TextView tile){
        List<Media> saved=new ArrayList<>(recentMedia.values());
        io.execute(()->{
            for(Media m:queryMedia(saved)){
                try{
                    android.graphics.Bitmap bm=getContentResolver().loadThumbnail(m.uri,new Size(144,144),null);
                    main.execute(()->{if(tile!=galleryButton||!cameraScreen)return;androidx.core.graphics.drawable.RoundedBitmapDrawable image=androidx.core.graphics.drawable.RoundedBitmapDrawableFactory.create(getResources(),bm);image.setCircular(true);tile.setBackground(image);tile.setText("");});break;
                }catch(Exception ignored){}
            }
        });
    }
    final class MediaGlyph extends View {
        final boolean isVideo;final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        MediaGlyph(boolean video){super(MainActivity.this);isVideo=video;setContentDescription(video?"Video":"Fotoğraf");}
        @Override protected void onDraw(android.graphics.Canvas c){super.onDraw(c);c.save();c.translate(getWidth()/2f,getHeight()/2f);float u=dp(1);c.scale(u,u);paint.setColor(WHITE);paint.setStyle(android.graphics.Paint.Style.FILL);
            if(isVideo){android.graphics.Path p=new android.graphics.Path();p.moveTo(-5,-8);p.lineTo(8,0);p.lineTo(-5,8);p.close();c.drawPath(p,paint);}
            else {paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeWidth(1.6f);c.drawRoundRect(-9,-6,9,7,2,2,paint);c.drawCircle(0,0,3.5f,paint);c.drawLine(-4,-6,-2,-9,paint);c.drawLine(-2,-9,3,-9,paint);c.drawLine(3,-9,5,-6,paint);}c.restore();
        }
    }
    void focusAt(float x,float y){
        if(camera==null||preview==null||focusMark==null)return;
        try{
            MeteringPoint p=preview.getMeteringPointFactory().createPoint(x,y);
            FocusMeteringAction action=new FocusMeteringAction.Builder(p,FocusMeteringAction.FLAG_AF|FocusMeteringAction.FLAG_AE|FocusMeteringAction.FLAG_AWB).setAutoCancelDuration(3,TimeUnit.SECONDS).build();
            if(!camera.getCameraInfo().isFocusMeteringSupported(action))return;
            View mark=focusMark;handler.removeCallbacks(hideFocus);mark.animate().cancel();
            mark.setX(preview.getX()+x-dp(27));mark.setY(preview.getY()+y-dp(27));mark.setVisibility(View.VISIBLE);mark.setAlpha(1);mark.setScaleX(1.25f);mark.setScaleY(1.25f);mark.animate().scaleX(1).scaleY(1).setDuration(120).start();
            camera.getCameraControl().startFocusAndMetering(action);handler.postDelayed(hideFocus,1400);
        }catch(Exception ignored){}
    }
    void revealRecordingControls(){
        if(recording==null)return;setRecordingControlsHidden(false);handler.removeCallbacks(hideRecordingControls);handler.postDelayed(hideRecordingControls,1500);
    }
    void setRecordingControlsHidden(boolean hide){
        if(!cameraScreen||controls==null)return;
        if(hide&&recording==null)return;
        recordControlsHidden=hide;
        if(hide){handler.removeCallbacks(hideDial);dismissDial();resetZoomHud();}
        for(View v:new View[]{lensBar,modes,flip,galleryButton,flash}){
            if(v==null)continue;v.animate().cancel();v.setClickable(!hide);
            if(!hide){if(v.getVisibility()!=View.VISIBLE){v.setTranslationY(dp(36));v.setAlpha(0);v.setVisibility(View.VISIBLE);}v.animate().translationY(0).alpha(1).setDuration(180).start();}
            else v.animate().translationY(dp(52)).alpha(0).setDuration(210).withEndAction(()->{if(recordControlsHidden){v.setVisibility(View.INVISIBLE);}}).start();
        }
    }
    void layoutPreviewArea(){
        if(previewFrame==null)return;FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)previewFrame.getLayoutParams();
        int top=dp(48),bottom=movie?dp(46):(controls==null||controls.getHeight()==0?dp(180):controls.getHeight());
        if(minimal){top=0;bottom=0;}
        if(p.topMargin!=top||p.bottomMargin!=bottom){p.topMargin=top;p.bottomMargin=bottom;previewFrame.setLayoutParams(p);}
    }
    void updateControls(){
        if(recording==null){handler.removeCallbacks(hideRecordingControls);if(recordControlsHidden)setRecordingControlsHidden(false);}
        if(!recordControlsHidden){animateVisibility(modes,!minimal,false);animateVisibility(flip,!minimal,false);animateVisibility(galleryButton,!minimal,false);animateVisibility(lensBar,!minimal,false);}
        animateVisibility(topBar,true,false);animateVisibility(menu,!minimal,true);animateVisibility(tools,!minimal&&expanded&&recording==null,true);
        if(topBar!=null){for(int i=0;i<topBar.getChildCount();i++){View v=topBar.getChildAt(i);if(v instanceof TextView&&v!=flash&&v!=menu)animateVisibility(v,!minimal,true);}}
        if(controls!=null)controls.setBackgroundColor(Color.TRANSPARENT);
        if(topBar!=null)topBar.setBackgroundColor(minimal?Color.TRANSPARENT:BLACK);
        layoutPreviewArea();sizePreview();
        if(photoMode!=null){photoMode.setTextColor(movie?0xff858585:WHITE);videoMode.setTextColor(movie?WHITE:0xff858585);}
        String symbol=recording!=null?"■":movie?"●":"";
        if(!symbol.contentEquals(shutter.getText())){shutter.setText(symbol);pulse(shutter);}
        GradientDrawable ring=bg(0xfffafafa,100);ring.setStroke(dp(2),WHITE);shutter.setTextColor(movie?0xfff45442:WHITE);shutter.setTextSize(recording!=null?33:42);shutter.setBackground(ring);
        refreshLensButtons();refreshFlash();
    }
    void sizePreview(){
        if(previewFrame==null||preview==null)return;
        int w=previewFrame.getWidth(),h=previewFrame.getHeight();if(w<=0||h<=0)return;
        float r=aspect().floatValue();int pw=w,ph=Math.round(w/r);if(ph>h){ph=h;pw=Math.round(h*r);}
        FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)preview.getLayoutParams();
        int gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;if(p.width!=pw||p.height!=ph||p.gravity!=gravity||p.topMargin!=0){p.width=pw;p.height=ph;p.gravity=gravity;p.topMargin=0;preview.setLayoutParams(p);}
    }
    Rational aspect(){
        if(ratio.equals("Tam ekran")){int w=previewFrame==null?0:previewFrame.getWidth(),h=previewFrame==null?0:previewFrame.getHeight();return w>0&&h>0?new Rational(w,h):new Rational(9,20);}
        String[] s=ratio.split(":");return new Rational(Integer.parseInt(s[0]),Integer.parseInt(s[1]));
    }
    void setMode(boolean v){if(!locked()&&movie!=v){wideFailed=false;rejectedWide.clear();lensError="";physicalInterop=false;physicalInteropKey="";movie=v;if(movie&&ratio.equals("3:4"))ratio="9:16";else if(!movie&&ratio.equals("9:16"))ratio="3:4";preserveZoom=true;pendingZoom=zoom;rebind();updateControls();}}
    void rebind(){
        if(!cameraScreen||provider==null)return;
        int gen=++bindGeneration;busy=true;sizePreview();indicator.setText("…");preview.animate().cancel();preview.animate().alpha(.18f).setDuration(90).start();
        preview.post(()->{
            if(gen!=bindGeneration||!cameraScreen)return;
            try{
                disableTorchHardware();if(camera!=null)camera.getCameraInfo().getZoomState().removeObservers(this);provider.unbindAll();camera=null;torchCamera=null;concurrent=false;
                discoverWide();if(wideActive&&wideInfo==null&&widePhysicalId==null)wideActive=false;
                CameraSelector selector=front?CameraSelector.DEFAULT_FRONT_CAMERA:wideActive?wideSelector():CameraSelector.DEFAULT_BACK_CAMERA;
                cameraPlan="Özel ayarlar";lowLightStatus="Kapalı";
                UseCaseGroup group=makeGroup(true,selector,true);
                if(front&&(frontFlashCompatibility||forceConcurrent)&&supportsConcurrent()){
                    try{bindConcurrent(group); }catch(Exception e){provider.unbindAll();camera=null;torchCamera=null;concurrent=false;group=makeGroup(false,selector,true);}
                }
                if(camera==null){
                    try{camera=provider.bindToLifecycle(this,selector,group);}
                    catch(Exception highResError){
                        provider.unbindAll();
                        cameraPlan="Uyumlu çözünürlük / özel ayarlar";
                        try{camera=provider.bindToLifecycle(this,selector,makeGroup(false,selector,true));}
                        catch(Exception tunedError){
                            provider.unbindAll();cameraPlan="Güvenli varsayılan (özel ayarlar kapalı)";
                            camera=provider.bindToLifecycle(this,selector,makeGroup(false,selector,false));
                        }
                    }
                }
                updatePerformanceDetails();
                float requested=preserveZoom?pendingZoom:(wideActive?wideBase:1f);boolean show=preserveZoom;preserveZoom=false;busy=false;indicator.setText("");if(!wideActive&&!front){ZoomState nativeState=camera.getCameraInfo().getZoomState().getValue();if(nativeState!=null){mainMin=nativeState.getMinZoomRatio();mainMax=nativeState.getMaxZoomRatio();}}applyZoom(requested,show);if(!show)resetZoomHud();refreshLensButtons();
                androidx.camera.core.Camera bound=camera;bound.getCameraInfo().getZoomState().observe(this,state->{if(camera!=bound||state==null)return;if(!front&&!wideActive){mainMin=state.getMinZoomRatio();mainMax=state.getMaxZoomRatio();}refreshLensButtons();});
                if(desiredTorch)applyTorch(true,false);preview.animate().alpha(1f).setDuration(250).start();
            }catch(Exception e){preview.animate().alpha(1f).setDuration(180).start();busy=false;if(wideActive){lensError=e.getClass().getSimpleName()+": "+String.valueOf(e.getMessage());
                    if(widePhysicalId!=null&&!physicalInterop){physicalInterop=true;physicalInteropKey=wideKey();pendingZoom=wideBase;preserveZoom=true;rebind();return;}
                    physicalInterop=false;physicalInteropKey="";rejectedWide.add(wideKey());discoverWide();if(separateWide()){pendingZoom=wideBase;preserveZoom=true;rebind();return;}wideFailed=true;wideActive=false;preserveZoom=false;toast("Ultra geniş lens açılamadı. Lens uyumluluğu raporunu kontrol et.");rebind();return;}indicator.setText("Kamera açılamadı");toast("Bu ayar kombinasyonu desteklenmiyor. Çözünürlük/FPS ayarını değiştir.");}
        });
    }
    void savePerformanceSettings(){
        getSharedPreferences("camera-performance",MODE_PRIVATE).edit().putInt("profile",performanceProfile)
            .putInt("fps",fps).putInt("quality",quality).putBoolean("hdr",hdrRequested).apply();
    }
    CameraInfo selectedInfo(CameraSelector selector){
        try{List<CameraInfo> choices=selector.filter(provider.getAvailableCameraInfos());if(!choices.isEmpty())return choices.get(0);}catch(Exception ignored){}
        try{List<CameraInfo> choices=(front?CameraSelector.DEFAULT_FRONT_CAMERA:CameraSelector.DEFAULT_BACK_CAMERA).filter(provider.getAvailableCameraInfos());return choices.isEmpty()?null:choices.get(0);}catch(Exception ignored){return null;}
    }
    CameraCharacteristics selectedCharacteristics(CameraInfo info){
        try{return manager.getCameraCharacteristics(wideActive&&widePhysicalId!=null?widePhysicalId:Camera2CameraInfo.from(info).getCameraId());}
        catch(Exception ignored){try{return manager.getCameraCharacteristics(Camera2CameraInfo.from(info).getCameraId());}catch(Exception e){return null;}}
    }
    Range<Integer> chooseFps(CameraCharacteristics c,int wanted,boolean night){
        if(c==null)return null;Range<Integer>[] ranges=c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
        if(ranges==null)return null;
        Range<Integer> best=null;long bestScore=Long.MAX_VALUE;
        // Never request an unsupported range. Prefer the requested maximum or the nearest lower maximum.
        for(Range<Integer> r:ranges){
            if(r.getLower()<=0||r.getUpper()<=0)continue;
            if(night&&r.getUpper()>30)continue;
            long score=1000L*Math.abs(r.getUpper()-wanted)+(r.getUpper()>wanted?500:0);
            score+=night?r.getLower():100-r.getLower();
            if(score<bestScore){bestScore=score;best=r;}
        }
        return best;
    }
    <T> void configureProcessing(Camera2Interop.Extender<T> ext,CameraCharacteristics c){
        if(c==null)return;
        List<CaptureRequest.Key<?>> keys=c.getAvailableCaptureRequestKeys();
        if(keys==null)return;
        int[] noise=c.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES);
        int nr=performanceProfile==2?CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY:CaptureRequest.NOISE_REDUCTION_MODE_FAST;
        if(keys.contains(CaptureRequest.NOISE_REDUCTION_MODE)&&containsMode(noise,nr))ext.setCaptureRequestOption(CaptureRequest.NOISE_REDUCTION_MODE,nr);
        int[] edges=c.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES);
        int edge=performanceProfile==2?CaptureRequest.EDGE_MODE_HIGH_QUALITY:CaptureRequest.EDGE_MODE_FAST;
        if(keys.contains(CaptureRequest.EDGE_MODE)&&containsMode(edges,edge))ext.setCaptureRequestOption(CaptureRequest.EDGE_MODE,edge);
    }
    boolean containsMode(int[] modes,int wanted){if(modes!=null)for(int m:modes)if(m==wanted)return true;return false;}
    boolean usePhysicalInterop(){return wideActive&&widePhysicalId!=null&&physicalInterop&&wideKey().equals(physicalInteropKey);}
    UseCaseGroup makeGroup(boolean highResolution,CameraSelector selector,boolean tuned){
        int rot=preview.getDisplay()==null?Surface.ROTATION_0:preview.getDisplay().getRotation();
        CameraInfo info=selectedInfo(selector);
        CameraCharacteristics characteristics=selectedCharacteristics(info);
        boolean dual=front&&(frontFlashCompatibility||forceConcurrent)&&supportsConcurrent();
        int wanted=movie?fps:(performanceProfile==0?60:30);
        if(performanceProfile==2||dual)wanted=Math.min(wanted,30);
        appliedFps=tuned?chooseFps(characteristics,wanted,performanceProfile==2):null;
        boolean allowHdr=tuned&&hdrRequested&&performanceProfile!=0&&!dual&&(appliedFps==null||appliedFps.getUpper()<=30);
        actualHdr=false;requestedBitrate=0;
        Preview.Builder pb=new Preview.Builder().setTargetRotation(rot);
        if(highResolution){
            Size preferred=performanceProfile==0?new Size(1280,720):(movie?new Size(1920,1080):new Size(1440,1080));
            pb.setResolutionSelector(new ResolutionSelector.Builder()
                .setAspectRatioStrategy(movie?AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY:AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(new ResolutionStrategy(preferred,ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build());
        }
        if(appliedFps!=null)pb.setTargetFrameRate(appliedFps);
        CameraTelemetry monitor=new CameraTelemetry();telemetry=monitor;
        Camera2Interop.Extender<Preview> pe=new Camera2Interop.Extender<>(pb);
        pe.setSessionCaptureCallback(new CameraCaptureSession.CaptureCallback(){
            @Override public void onCaptureCompleted(CameraCaptureSession session,CaptureRequest request,TotalCaptureResult result){monitor.accept(result);}
        });
        if(tuned){
            configureProcessing(pe,characteristics);
            if(appliedFps!=null&&performanceProfile!=2&&characteristics!=null){
                List<CaptureRequest.Key<?>> keys=characteristics.getAvailableCaptureRequestKeys();
                if(keys!=null&&keys.contains(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE))
                    pe.setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,appliedFps);
            }
        }
        if(usePhysicalInterop())pe.setPhysicalCameraId(widePhysicalId);
        Preview p=pb.build();activePreview=p;p.setSurfaceProvider(preview.getSurfaceProvider());
        UseCaseGroup.Builder b=new UseCaseGroup.Builder().addUseCase(p)
            .setViewPort(new ViewPort.Builder(aspect(),rot).setScaleType(ViewPort.FILL_CENTER).build());
        photo=null;video=null;
        if(movie){
            Quality q=quality==0?Quality.HD:quality==2?Quality.UHD:Quality.FHD;
            DynamicRange dynamic=DynamicRange.SDR;
            if(info!=null){
                try{
                    VideoCapabilities caps=Recorder.getVideoCapabilities(info);
                    if(allowHdr&&caps.getSupportedDynamicRanges().contains(DynamicRange.HLG_10_BIT)&&!caps.getSupportedQualities(DynamicRange.HLG_10_BIT).isEmpty())dynamic=DynamicRange.HLG_10_BIT;
                    List<Quality> supported=caps.getSupportedQualities(dynamic);
                    if(!supported.contains(q)){
                        Quality[] choices=quality==2?new Quality[]{Quality.FHD,Quality.HD,Quality.SD}:quality==1?new Quality[]{Quality.HD,Quality.SD,Quality.UHD}:new Quality[]{Quality.SD,Quality.FHD,Quality.UHD};
                        for(Quality candidate:choices)if(supported.contains(candidate)){q=candidate;break;}
                    }
                }catch(Exception ignored){dynamic=DynamicRange.SDR;}
            }
            // At 60 fps a smaller stream is often necessary; the safe retry also lowers resolution.
            if((!highResolution||performanceProfile==0)&&q==Quality.UHD)q=Quality.FHD;
            if(!highResolution&&q==Quality.FHD)q=Quality.HD;
            Recorder.Builder rb=new Recorder.Builder().setQualitySelector(QualitySelector.from(q,FallbackStrategy.lowerQualityOrHigherThan(q)));
            if(tuned){
                int baseRate=q==Quality.UHD?45000000:q==Quality.FHD?16000000:q==Quality.HD?8000000:4000000;
                requestedBitrate=(appliedFps!=null&&appliedFps.getUpper()>30)?baseRate*3/2:baseRate;
                rb.setTargetVideoEncodingBitRate(requestedBitrate);
            }
            VideoCapture.Builder<Recorder> vb=new VideoCapture.Builder<>(rb.build()).setTargetRotation(rot).setDynamicRange(dynamic);
            actualHdr=!dynamic.equals(DynamicRange.SDR);
            if(appliedFps!=null)vb.setTargetFrameRate(appliedFps);
            if(stabilize&&tuned&&performanceProfile!=0)vb.setVideoStabilizationEnabled(true);
            if(usePhysicalInterop())new Camera2Interop.Extender<>(vb).setPhysicalCameraId(widePhysicalId);
            video=vb.build();b.addUseCase(video);
        }else{
            ImageCapture.Builder ib=new ImageCapture.Builder().setCaptureMode(performanceProfile==0?ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY:ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).setTargetRotation(rot).setFlashMode(ImageCapture.FLASH_MODE_OFF);
            if(highResolution)ib.setResolutionSelector(new ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).setResolutionStrategy(performanceProfile==0?new ResolutionStrategy(new Size(1920,1440),ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER):ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY).build());
            if(allowHdr&&info!=null){
                try{if(ImageCapture.getImageCaptureCapabilities(info).getSupportedOutputFormats().contains(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR)){ib.setOutputFormat(ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR);actualHdr=true;}}catch(Exception ignored){}
            }
            if(tuned)ib.setJpegQuality(performanceProfile==0?95:100);
            if(usePhysicalInterop())new Camera2Interop.Extender<>(ib).setPhysicalCameraId(widePhysicalId);
            photo=ib.build();b.addUseCase(photo);
        }
        return b.build();
    }
    void updatePerformanceDetails(){
        try{
            ResolutionInfo pr=activePreview==null?null:activePreview.getResolutionInfo();
            ResolutionInfo capture=movie?(video==null?null:video.getResolutionInfo()):(photo==null?null:photo.getResolutionInfo());
            activeResolution="Önizleme "+(pr==null?"?":pr.getResolution())+" / "+(movie?"video ":"fotoğraf ")+(capture==null?"?":capture.getResolution());
        }catch(Exception e){activeResolution="Okunamadı";}
        if(performanceProfile!=2||camera==null||actualHdr||concurrent||desiredTorch||cameraPlan.startsWith("Güvenli"))return;
        try{
            if(camera.getCameraInfo().isLowLightBoostSupported()){
                lowLightStatus="Etkinleştiriliyor";
                androidx.camera.core.Camera bound=camera;
                com.google.common.util.concurrent.ListenableFuture<Void> f=bound.getCameraControl().enableLowLightBoostAsync(true);
                f.addListener(()->{if(camera!=bound)return;try{f.get();lowLightStatus="Etkin (ışığa göre)";}catch(Exception e){lowLightStatus="Bu oturumda kullanılamıyor";}},main);
            }else lowLightStatus="Donanım desteklemiyor";
        }catch(Exception e){lowLightStatus="Kullanılamıyor";}
    }
    static final class CameraTelemetry {
        private long firstNs=0,lastNs=0;
        private int intervals=0;
        private double measuredFps=0;
        private Integer iso=null;
        private Long exposure=null,frameDuration=null;
        private Float focal=null;
        private String physical=null;
        private Range<Integer> ae=null;
        private long updated=0;
        synchronized void accept(TotalCaptureResult r){
            Long t=r.get(CaptureResult.SENSOR_TIMESTAMP);
            if(t!=null&&t>lastNs){
                if(firstNs==0||t-lastNs>2000000000L){firstNs=t;intervals=0;measuredFps=0;}
                else intervals++;
                lastNs=t;
                if(t-firstNs>=1000000000L){measuredFps=intervals*1e9/(t-firstNs);firstNs=t;intervals=0;}
            }
            iso=r.get(CaptureResult.SENSOR_SENSITIVITY);exposure=r.get(CaptureResult.SENSOR_EXPOSURE_TIME);frameDuration=r.get(CaptureResult.SENSOR_FRAME_DURATION);
            focal=r.get(CaptureResult.LENS_FOCAL_LENGTH);physical=r.get(CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID);
            ae=r.get(CaptureResult.CONTROL_AE_TARGET_FPS_RANGE);updated=SystemClock.elapsedRealtime();
        }
        synchronized String report(){
            boolean fresh=updated>0&&SystemClock.elapsedRealtime()-updated<2000;
            return "Sensör FPS: "+(fresh&&measuredFps>0?String.format(Locale.US,"%.1f",measuredFps):"ölçülüyor / veri yok")+
                "\nISO: "+(iso==null?"?":iso)+" | Pozlama: "+ms(exposure)+" | Kare süresi: "+ms(frameDuration)+
                "\nAktif fiziksel ID: "+(physical==null?"bildirilmedi":physical)+" | Odak: "+(focal==null?"?":focal+" mm")+
                "\nGerçek AE FPS aralığı: "+(ae==null?"?":ae);
        }
        static String ms(Long n){return n==null?"?":String.format(Locale.US,"%.2f ms",n/1e6);}
    }
    void inspectSavedVideo(Uri uri){
        if(uri==null)return;
        io.execute(()->{
            android.media.MediaMetadataRetriever retriever=new android.media.MediaMetadataRetriever();
            try{
                retriever.setDataSource(this,uri);
                String bitrate=retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_BITRATE);
                String count=retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT);
                String duration=retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION);
                String size=retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)+"x"+retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
                String avg=count!=null&&duration!=null&&Long.parseLong(duration)>0?String.format(Locale.US,"%.1f FPS",Double.parseDouble(count)*1000/Long.parseLong(duration)):"FPS bilinmiyor";
                String report=size+" | "+avg+" | "+(bitrate==null?"bitrate bilinmiyor":String.format(Locale.US,"%.1f Mbit/sn",Double.parseDouble(bitrate)/1e6));
                main.execute(()->lastVideoStats=report);
            }catch(Exception ignored){}finally{try{retriever.release();}catch(Exception ignored){}}
        });
    }
    boolean supportsConcurrent(){
        try{return !provider.getAvailableConcurrentCameraInfos().isEmpty();}catch(Exception e){return false;}
    }
    void bindConcurrent(UseCaseGroup group){
        Preview back=new Preview.Builder().setResolutionSelector(new ResolutionSelector.Builder().setResolutionStrategy(new ResolutionStrategy(new Size(640,480),ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build()).build();back.setSurfaceProvider(aux.getSurfaceProvider());
        UseCaseGroup secondary=new UseCaseGroup.Builder().addUseCase(back).build();
        ConcurrentCamera both=provider.bindToLifecycle(Arrays.asList(
            new ConcurrentCamera.SingleCameraConfig(CameraSelector.DEFAULT_FRONT_CAMERA,group,this),
            new ConcurrentCamera.SingleCameraConfig(CameraSelector.DEFAULT_BACK_CAMERA,secondary,this)));
        camera=both.getCameras().get(0);torchCamera=both.getCameras().get(1);concurrent=true;
    }
    void refreshFlash(){if(flash==null)return;flash.setText("ϟ");flash.setContentDescription(torch?"Flaş açık":"Flaş kapalı");flash.setTextColor(torch?BLACK:WHITE);flash.setBackground(bg(torch?WHITE:Color.TRANSPARENT,20));}
    void toggleTorch(){
        if(!cameraScreen||camera==null||busy){toast("Kamera hazırlanıyor.");return;}
        desiredTorch=!desiredTorch;applyTorch(desiredTorch,true);
    }
    void applyTorch(boolean on,boolean allowRebind){
        if(camera==null)return;
        androidx.camera.core.Camera target=!front&&camera.getCameraInfo().hasFlashUnit()?camera:torchCamera;
        if(target!=null){
            com.google.common.util.concurrent.ListenableFuture<Void> f=target.getCameraControl().enableTorch(on);
            int gen=bindGeneration;
            f.addListener(()->{if(!cameraScreen||gen!=bindGeneration||desiredTorch!=on)return;try{f.get();torch=on;refreshFlash();}catch(Exception e){torch=false;desiredTorch=false;refreshFlash();toast("LED bu kamera modunda kullanılamıyor.");}},main);return;
        }
        try{
            if(ledId==null)throw new IllegalStateException("LED yok");
            manager.setTorchMode(ledId,on);torch=on;refreshFlash();
        }catch(Exception e){
            if(front&&on&&allowRebind&&!locked()&&supportsConcurrent()){forceConcurrent=true;rebind();return;}
            torch=false;desiredTorch=false;refreshFlash();toast(on&&recording!=null?"Kayıt sırasında LED açılamadı. Ön kamera flaş uyumluluğunu ayarlardan açıp tekrar dene.":"Telefon ön kamera ile fiziksel LED'i aynı anda açmaya izin vermedi.");
        }
    }
    void disableTorchHardware(){
        try{if(torchCamera!=null)torchCamera.getCameraControl().enableTorch(false);else if(camera!=null&&camera.getCameraInfo().hasFlashUnit())camera.getCameraControl().enableTorch(false);}catch(Exception ignored){}
        try{if(ledId!=null)manager.setTorchMode(ledId,false);}catch(Exception ignored){}
        torch=false;refreshFlash();
    }
    float lensMetric(CameraInfo info){
        try{return physicalMetric(Camera2CameraInfo.from(info).getCameraId());}catch(Exception e){return Float.NaN;}
    }
    float physicalMetric(String id){
        try{CameraCharacteristics c=manager.getCameraCharacteristics(id);float[] f=c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);SizeF size=c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);if(f==null||f.length==0||size==null)return Float.NaN;float focal=f[0];for(float v:f)if(v>0)focal=Math.min(focal,v);return (float)(focal/Math.hypot(size.getWidth(),size.getHeight()));}catch(Exception e){return Float.NaN;}
    }
    String wideKey(){return wideInfo!=null?"logical:"+Camera2CameraInfo.from(wideInfo).getCameraId():"physical:"+wideParentId+":"+widePhysicalId;}
    CameraSelector wideSelector(){
        final String id=wideInfo!=null?Camera2CameraInfo.from(wideInfo).getCameraId():wideParentId;
        CameraSelector.Builder b=new CameraSelector.Builder().requireLensFacing(CameraSelector.LENS_FACING_BACK).addCameraFilter(list->{List<CameraInfo> out=new ArrayList<>();for(CameraInfo info:list)if(Camera2CameraInfo.from(info).getCameraId().equals(id))out.add(info);return out;});
        if(wideInfo==null&&widePhysicalId!=null&&!usePhysicalInterop())b.setPhysicalCameraId(widePhysicalId);
        return b.build();
    }
    void discoverWide(){
        wideInfo=null;widePhysicalId=null;wideParentId=null;wideBase=1f;
        if(provider==null||front||wideFailed)return;
        try{
            List<CameraInfo> backs=CameraSelector.DEFAULT_BACK_CAMERA.filter(provider.getAvailableCameraInfos());if(backs.isEmpty())return;
            CameraInfo primary=backs.get(0);String primaryId=Camera2CameraInfo.from(primary).getCameraId();
            float normal=lensMetric(primary);
            // A logical camera may publish the focal length of its wide child rather than its main lens.
            // Its native zoom is preferred below; compare alternate lenses against the default focal length.
            if(!Float.isFinite(normal)||normal<=0)return;
            for(CameraInfo info:backs){
                String id=Camera2CameraInfo.from(info).getCameraId();if(id.equals(primaryId)||rejectedWide.contains("logical:"+id))continue;
                float scale=lensMetric(info)/normal;
                if(Float.isFinite(scale)&&scale>=.25f&&scale<.90f&&scale<wideBase){wideInfo=info;wideBase=scale;}
            }
            for(CameraInfo parent:backs){
                String id=Camera2CameraInfo.from(parent).getCameraId();
                for(String physical:manager.getCameraCharacteristics(id).getPhysicalCameraIds()){
                    if(rejectedWide.contains("physical:"+id+":"+physical))continue;
                    float scale=physicalMetric(physical)/normal;
                    if(Float.isFinite(scale)&&scale>=.25f&&scale<.90f&&scale<wideBase){wideInfo=null;wideParentId=id;widePhysicalId=physical;wideBase=scale;}
                }
            }
        }catch(Exception e){lensError=e.getClass().getSimpleName()+": "+String.valueOf(e.getMessage());}
    }
    boolean separateWide(){return wideInfo!=null||widePhysicalId!=null;}
    float nativeMin(){ZoomState z=camera==null?null:camera.getCameraInfo().getZoomState().getValue();return z==null?1f:z.getMinZoomRatio();}
    float widestZoom(){if(camera==null)return 1f;if(front)return nativeMin();return wideActive?wideBase:Math.min(nativeMin(),separateWide()?wideBase:1f);}
    void requestWide(){
        if(front||busy||camera==null)return;
        if(wideActive){applyZoom(wideBase,true);return;}
        if(nativeMin()<.95f){smoothZoom(nativeMin());return;}
        if(recording!=null){toast("Lens değiştirmek için kaydı durdur.");return;}
        if(wideFailed){wideFailed=false;rejectedWide.clear();physicalInterop=false;physicalInteropKey="";}
        discoverWide();if(separateWide()){wideActive=true;pendingZoom=wideBase;preserveZoom=true;rebind();return;}
        toast("Sistem erişilebilir bir ultra geniş sensör bildirmiyor. Lens raporunu kontrol et.");showLensInfo();
    }
    float maximumZoom(){ZoomState z=camera==null?null:camera.getCameraInfo().getZoomState().getValue();if(z==null)return 1f;return Math.min(100f,wideActive&&recording==null?Math.max(mainMax,z.getMaxZoomRatio()*wideBase):z.getMaxZoomRatio()*(wideActive?wideBase:1f));}
    void showDial(){
        if(zoomDial==null||!cameraScreen)return;handler.removeCallbacks(hideDial);
        if(zoomDial.getVisibility()!=View.VISIBLE||(!dialOpening&&zoomDial.getAlpha()<.99f)){ZoomDial dial=zoomDial;dial.animate().cancel();if(dial.getVisibility()!=View.VISIBLE){dial.setAlpha(0);dial.setTranslationY(dp(12));dial.setVisibility(View.VISIBLE);}dialOpening=true;dial.animate().alpha(1).translationY(0).setDuration(150).withEndAction(()->dialOpening=false).start();}
        zoomDial.invalidate();handler.postDelayed(hideDial,Math.abs(zoom-1f)<.05f?1000:3000);
    }
    void dismissDial(){
        if(zoomDial==null||zoomDial.dragging)return;dialOpening=false;ZoomDial dial=zoomDial;dial.animate().cancel();dial.animate().alpha(0).translationY(dp(10)).setDuration(180).withEndAction(()->{if(dial==zoomDial&&dial.getAlpha()<.01f)dial.setVisibility(View.GONE);}).start();
    }
    void dialDrag(float dx){if(camera==null||busy)return;if(zoomAnimator!=null)zoomAnimator.cancel();float value=(float)(zoom*Math.exp(-dx/dp(118)));setZoom(Math.max(widestZoom(),Math.min(maximumZoom(),value)));showDial();}
    void refreshLensButtons(){
        if(wideButton==null)return;float min=widestZoom();wideButton.setVisibility(!front?View.VISIBLE:View.GONE);
        wideButton.setText("0.5×");wideButton.setContentDescription(min<.95f?"Ultra geniş kamera":"Ultra geniş kamerayı dene; desteklenmiyorsa lens raporu");wideButton.setTextSize(15);
        normalButton.setTextSize(15);teleButton.setTextSize(15);
        for(TextView v:new TextView[]{wideButton,normalButton,teleButton}){boolean selected=v==wideButton?zoom<.95f:v==normalButton?zoom>=.95f&&zoom<1.5f:zoom>=1.5f;v.setTextColor(selected?BLACK:WHITE);v.setBackground(bg(selected?0xff555555:Color.TRANSPARENT,24));v.setTextColor(v==wideButton&&min>=.95f?0xff888888:WHITE);}
    }
    void smoothZoom(float target){
        if(camera==null||busy)return;
        if(!front&&separateWide()&&((!wideActive&&nativeMin()>=.95f&&target<nativeMin()-.04f)||(wideActive&&target>=1f))){setZoom(target);return;}
        if(zoomAnimator!=null)zoomAnimator.cancel();zoomAnimator=ValueAnimator.ofFloat(zoom,target);zoomAnimator.setDuration(300);zoomAnimator.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));zoomAnimator.addUpdateListener(a->setZoom((float)a.getAnimatedValue()));zoomAnimator.start();
    }
    void setZoom(float value){
        if(camera==null||busy)return;value=Math.min(100f,value);
        if(!front&&separateWide()&&!locked()){
            if(!wideActive&&nativeMin()>=.95f&&value<nativeMin()-.04f){wideActive=true;pendingZoom=Math.max(wideBase,value);preserveZoom=true;rebind();return;}
            if(wideActive&&value>=1f){wideActive=false;pendingZoom=value;preserveZoom=true;rebind();return;}
        }
        applyZoom(value,true);
    }
    void applyZoom(float value,boolean show){
        if(camera==null)return;ZoomState z=camera.getCameraInfo().getZoomState().getValue();if(z==null)return;
        float base=wideActive?wideBase:1f;float real=Math.max(z.getMinZoomRatio(),Math.min(z.getMaxZoomRatio(),value/base));
        if(Math.abs(real-1f)<.025f&&z.getMinZoomRatio()<=1f&&z.getMaxZoomRatio()>=1f)real=1f;
        zoom=real*base;camera.getCameraControl().setZoomRatio(real);
        if(zoomLabel!=null)zoomLabel.setText(String.format(Locale.US,"%.1f×",zoom));refreshLensButtons();if(show)showDial();
    }
    void chooseZoom(){
        if(camera==null)return;
        SeekBar seek=new SeekBar(this);seek.setMax(100);ZoomState z=camera.getCameraInfo().getZoomState().getValue();if(z==null)return;
        float low=widestZoom(),high=maximumZoom();seek.setProgress((int)(100*(zoom-low)/Math.max(.01f,high-low)));
        TextView value=text(String.format(Locale.US,"%.1f×",zoom),26);
        LinearLayout body=column();add(body,value);add(body,seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar s,int p,boolean u){if(u){setZoom(low+(high-low)*p/100f);value.setText(String.format(Locale.US,"%.1f×",zoom));}}public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}});
        customDialog("Yakınlaştırma",null,body,"1×",()->setZoom(1f),"Tamam",null);
    }
    interface Selection{void select(int index);}
    void showAnimatedDialog(android.app.Dialog d){Window w=d.getWindow();if(w!=null)w.setWindowAnimations(R.style.VCameraDialogAnimation);d.show();}
    LinearLayout dialogPanel(String heading){
        LinearLayout panel=column();panel.setPadding(dp(20),dp(20),dp(20),dp(16));
        GradientDrawable background=bg(0xff151515,28);background.setStroke(dp(1),0xff303030);panel.setBackground(background);
        TextView title=text(heading,21);title.setTypeface(null,Typeface.BOLD);title.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);title.setPadding(dp(4),0,dp(4),dp(10));add(panel,title);return panel;
    }
    void presentDialog(android.app.Dialog d,LinearLayout panel){
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(false);scroll.setVerticalScrollBarEnabled(false);scroll.addView(panel,new ScrollView.LayoutParams(-1,-2));
        d.setContentView(scroll);Window window=d.getWindow();if(window!=null){
            window.setBackgroundDrawableResource(android.R.color.transparent);window.setGravity(Gravity.CENTER);window.setWindowAnimations(R.style.VCameraDialogAnimation);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);window.setDimAmount(.60f);
        }
        d.show();if(window!=null){int width=Math.min(dp(420),getResources().getDisplayMetrics().widthPixels-dp(32));window.setLayout(width,-2);}
    }
    TextView dialogAction(String title,boolean primary,Runnable callback){
        TextView v=button(title,callback);v.setTextSize(15);v.setTypeface(null,Typeface.BOLD);v.setBackground(bg(primary?WHITE:0xff292929,18));v.setTextColor(primary?BLACK:WHITE);v.setMinHeight(dp(48));return v;
    }
    android.app.Dialog customDialog(String title,String message,View body,String secondary,Runnable secondaryAction,String primary,Runnable primaryAction){
        android.app.Dialog d=new android.app.Dialog(this);LinearLayout panel=dialogPanel(title);
        if(message!=null){TextView description=text(message,15);description.setGravity(Gravity.START);description.setTextColor(0xffcccccc);description.setPadding(dp(4),0,dp(4),dp(8));add(panel,description);}
        if(body!=null)add(panel,body);
        LinearLayout actions=row();if(secondary!=null)cell(actions,dialogAction(secondary,false,()->{d.dismiss();if(secondaryAction!=null)secondaryAction.run();}));
        if(primary!=null)cell(actions,dialogAction(primary,true,()->{d.dismiss();if(primaryAction!=null)primaryAction.run();}));add(panel,actions);
        presentDialog(d,panel);return d;
    }
    void choose(String title,String[] options,int selected,Selection action){
        android.app.Dialog d=new android.app.Dialog(this);LinearLayout panel=dialogPanel(title);
        for(int i=0;i<options.length;i++){
            final int index=i;boolean active=i==selected;LinearLayout item=row();item.setPadding(dp(14),0,dp(14),0);item.setMinimumHeight(dp(48));item.setBackground(bg(active?0xff393939:0xff202020,16));
            TextView name=text(options[i],16);name.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);item.addView(name,new LinearLayout.LayoutParams(0,dp(48),1));
            TextView check=text(active?"✓":"",17);check.setTypeface(null,Typeface.BOLD);item.addView(check,new LinearLayout.LayoutParams(dp(30),dp(48)));
            item.setContentDescription(options[i]+(active?", seçili":""));item.setOnClickListener(v->{d.dismiss();action.select(index);});pressMotion(item);add(panel,item);
        }
        add(panel,dialogAction("Kapat",false,d::dismiss));presentDialog(d,panel);
    }
    void chooseTimer(){if(!locked())choose("Geri sayım",new String[]{"Kapalı","3 sn","5 sn","10 sn","15 sn","30 sn"},Arrays.asList(0,3,5,10,15,30).indexOf(timer),i->timer=new int[]{0,3,5,10,15,30}[i]);}
    void chooseRatio(){if(locked())return;String[] opts={"9:16","1:1","16:9","3:4","4:3","4:5","2:3","21:9","Tam ekran"};choose("Çekim oranı",opts,Arrays.asList(opts).indexOf(ratio),i->{ratio=opts[i];rebind();});}
    void settings(){
        if(locked())return;android.app.Dialog d=new android.app.Dialog(this);LinearLayout panel=dialogPanel("Kamera ayarları");
        add(panel,button("Kamera profili · "+PROFILE_NAMES[performanceProfile],()->{d.dismiss();choose("Performans profili",new String[]{"Performans · 60 FPS hedefi","Dengeli · 30 FPS hedefi","Gece · düşük ışık"},performanceProfile,i->{performanceProfile=i;fps=i==0?60:30;savePerformanceSettings();rebind();});}));
        add(panel,button("HDR · "+(hdrRequested?"Açık (desteklenirse)":"Kapalı"),()->{d.dismiss();hdrRequested=!hdrRequested;savePerformanceSettings();rebind();}));
        add(panel,button("Çözünürlük · "+new String[]{"720p","1080p","4K"}[quality],()->{d.dismiss();choose("Çözünürlük",new String[]{"720p","1080p","4K"},quality,i->{quality=i;savePerformanceSettings();rebind();});}));
        add(panel,button("FPS · "+fps,()->{d.dismiss();choose("Kare hızı",new String[]{"24","30","60"},fps==24?0:fps==60?2:1,i->{fps=new int[]{24,30,60}[i];savePerformanceSettings();rebind();});}));
        add(panel,button("Sabitleme · "+(stabilize?"Açık":"Kapalı"),()->{d.dismiss();stabilize=!stabilize;rebind();}));
        add(panel,button("Ön kamera ayna efekti · "+(mirrorFrontPhotos?"Açık":"Kapalı"),()->{d.dismiss();choose("Ön kamera ayna efekti",new String[]{"Açık · önizleme ile aynı","Kapalı · aynasız fotoğraf"},mirrorFrontPhotos?0:1,i->{mirrorFrontPhotos=i==0;getSharedPreferences("camera-performance",MODE_PRIVATE).edit().putBoolean("mirrorFrontPhotos",mirrorFrontPhotos).apply();settings();});}));
        add(panel,button("Ön kamera flaş uyumluluğu · "+(frontFlashCompatibility?"Açık":"Kapalı"),()->{d.dismiss();frontFlashCompatibility=!frontFlashCompatibility;forceConcurrent=false;if(front)rebind();}));
        add(panel,button("Mikrofon · "+(sound?"Açık":"Kapalı"),()->{d.dismiss();sound=!sound;}));
        add(panel,button("Çekim oranı · "+ratio,()->{d.dismiss();chooseRatio();}));
        add(panel,button("Geri sayım · "+timer+" sn",()->{d.dismiss();chooseTimer();}));
        add(panel,button("Kamera / FPS teşhisi",()->{d.dismiss();showLensInfo();}));add(panel,button("Güncellemeleri kontrol et",()->{d.dismiss();updater.check(true);}));add(panel,dialogAction("Kapat",false,d::dismiss));presentDialog(d,panel);
    }
    void appendLens(StringBuilder info,String id,String prefix){
        try{CameraCharacteristics c=manager.getCameraCharacteristics(id);info.append(prefix).append(id).append(" | ").append(Arrays.toString(c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS))).append(" mm");
            info.append(" | sensör ").append(c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE));
            if(Build.VERSION.SDK_INT>=30)info.append(" | zoom ").append(c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE));
            info.append(" | facing ").append(c.get(CameraCharacteristics.LENS_FACING)).append("\n");
            info.append("  Fiziksel ID: ").append(c.getPhysicalCameraIds()).append(" | FPS: ").append(Arrays.toString(c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES))).append("\n");
        }catch(Exception e){info.append(prefix).append(id).append(" | ").append(e.getClass().getSimpleName()).append("\n");}
    }
    void showLensInfo(){
        StringBuilder info=new StringBuilder();info.append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append(" | Android ").append(Build.VERSION.RELEASE).append(" | VCamera ").append(updater.installedVersion()).append("\n\n");
        try{
            info.append("Camera2 lensleri:\n");
            for(String id:manager.getCameraIdList()){CameraCharacteristics c=manager.getCameraCharacteristics(id);appendLens(info,id,"ID ");for(String physical:c.getPhysicalCameraIds())appendLens(info,physical,"  fiziksel ");}
            info.append("\nCameraX lensleri:\n");if(provider!=null)for(CameraInfo ci:provider.getAvailableCameraInfos()){ZoomState z=ci.getZoomState().getValue();info.append(Camera2CameraInfo.from(ci).getCameraId()).append(" | zoom ").append(z==null?"?":z.getMinZoomRatio()+"–"+z.getMaxZoomRatio()).append("\n");}
        }catch(Exception e){info.append(e.getClass().getSimpleName()).append(": ").append(e.getMessage()).append("\n");}
        info.append("\nAktif minimum: ").append(nativeMin()).append("\nGeniş aday: ").append(separateWide()?wideKey()+" / "+wideBase:"yok").append("\nReddedilen: ").append(rejectedWide).append("\nHata: ").append(lensError);
        if(!separateWide()&&nativeMin()>=.95f)info.append("\nUltra geniş lens uygulamaya sunulmuyor olabilir.");
        info.append("\n\nKamera profili: ").append(PROFILE_NAMES[performanceProfile]).append("\nOturum: ").append(cameraPlan);
        info.append("\nSeçilen kamera ID: ").append(camera==null?"?":Camera2CameraInfo.from(camera.getCameraInfo()).getCameraId());
        info.append("\nLens yolu: ").append(usePhysicalInterop()?"Camera2 fiziksel çıkış":wideActive?"CameraX fiziksel/mantıksal": "CameraX varsayılan");
        info.append("\nİstenen FPS aralığı: ").append(appliedFps==null?"Otomatik":appliedFps);
        info.append("\n").append(activeResolution).append("\nHDR: ").append(actualHdr?"Etkin":hdrRequested?"Desteklenmedi / uyumlu oturum":"Kapalı");
        info.append("\nDüşük ışık boost: ").append(lowLightStatus);
        info.append("\nVideo hedef bitrate: ").append(requestedBitrate>0?String.format(Locale.US,"%.1f Mbit/sn",requestedBitrate/1e6):"Otomatik");
        info.append("\nSon video: ").append(lastVideoStats).append("\n");
        final String header=info.toString();
        LinearLayout body=column();TextView live=text("",15);live.setGravity(Gravity.START);add(body,live);
        Runnable refresh=()->live.setText(telemetry.report());
        refresh.run();
        android.app.Dialog dialog=customDialog("Kamera / FPS teşhisi",header,body,"Kopyala",()->{android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);clipboard.setPrimaryClip(ClipData.newPlainText("VCamera kamera raporu",header+"\n"+telemetry.report()));toast("Kamera raporu kopyalandı.");},"Kapat",null);
        Runnable ticker=new Runnable(){public void run(){if(dialog.isShowing()){refresh.run();handler.postDelayed(this,500);}}};
        handler.postDelayed(ticker,500);dialog.setOnDismissListener(d->handler.removeCallbacks(ticker));
    }
    void capture(){
        if(recording!=null){Recording r=recording;recording=null;finalizing=true;r.stop();setRecordingControlsHidden(false);updateControls();return;}
        if(counting){counting=false;countdownToken++;indicator.setText("");return;}
        if(locked()||camera==null)return;
        if(movie&&sound&&!granted(Manifest.permission.RECORD_AUDIO)){micPermission.launch(Manifest.permission.RECORD_AUDIO);return;}
        startCountdown();
    }
    void startCountdown(){if(timer==0){shoot();return;}counting=true;tickCountdown(timer,++countdownToken);}
    void tickCountdown(int remaining,int token){
        if(!cameraScreen||!counting||token!=countdownToken)return;
        if(remaining==0){counting=false;indicator.setText("");shoot();return;}
        indicator.setText(""+remaining);pulse(indicator);handler.postDelayed(()->tickCountdown(remaining-1,token),1000);
    }
    ContentValues mediaValues(boolean isVideo,String prefix){
        ContentValues c=new ContentValues();c.put(MediaStore.MediaColumns.DISPLAY_NAME,prefix+System.currentTimeMillis()+(isVideo?".mp4":".jpg"));
        c.put(MediaStore.MediaColumns.MIME_TYPE,isVideo?"video/mp4":"image/jpeg");c.put(MediaStore.MediaColumns.RELATIVE_PATH,isVideo?"Movies/VCamera":"Pictures/VCamera");return c;
    }
    @SuppressLint("MissingPermission")
    void shoot(){
        if(!cameraScreen||camera==null)return;
        if(!movie&&photo!=null){
            View blink=new View(this);blink.setBackgroundColor(WHITE);blink.setAlpha(.35f);previewFrame.addView(blink,new FrameLayout.LayoutParams(-1,-1));blink.animate().alpha(0f).setDuration(180).withEndAction(()->{if(blink.getParent() instanceof ViewGroup)((ViewGroup)blink.getParent()).removeView(blink);}).start();
            busy=true;
            ImageCapture.Metadata metadata=new ImageCapture.Metadata();
            metadata.setReversedHorizontal(front&&mirrorFrontPhotos);
            ImageCapture.OutputFileOptions opts=new ImageCapture.OutputFileOptions.Builder(getContentResolver(),MediaStore.Images.Media.EXTERNAL_CONTENT_URI,mediaValues(false,"VC_")).setMetadata(metadata).build();
            photo.takePicture(opts,main,new ImageCapture.OnImageSavedCallback(){public void onImageSaved(ImageCapture.OutputFileResults r){busy=false;rememberMedia(r.getSavedUri(),false);toast("Fotoğraf galeriye kaydedildi.");}public void onError(ImageCaptureException e){busy=false;toast("Fotoğraf kaydedilemedi.");}});
        }else if(movie&&video!=null){
            try{
                MediaStoreOutputOptions opts=new MediaStoreOutputOptions.Builder(getContentResolver(),MediaStore.Video.Media.EXTERNAL_CONTENT_URI).setContentValues(mediaValues(true,"VC_")).build();
                PendingRecording pending=video.getOutput().prepareRecording(this,opts);
                if(sound&&granted(Manifest.permission.RECORD_AUDIO))pending=pending.withAudioEnabled();
                recording=pending.start(main,event->{
                    if(event instanceof VideoRecordEvent.Start){recordStart=SystemClock.elapsedRealtime();updateControls();revealRecordingControls();}
                    else if(event instanceof VideoRecordEvent.Status){if(recording!=null)indicator.setText(format((SystemClock.elapsedRealtime()-recordStart)));}
                    else if(event instanceof VideoRecordEvent.Finalize){recording=null;finalizing=false;indicator.setText("");if(cameraScreen)updateControls();VideoRecordEvent.Finalize f=(VideoRecordEvent.Finalize)event;if(!f.hasError()){rememberMedia(f.getOutputResults().getOutputUri(),true);inspectSavedVideo(f.getOutputResults().getOutputUri());}toast(f.hasError()?"Kayıt hatası: "+f.getError():"Video galeriye kaydedildi.");}
                });updateControls();
            }catch(Exception e){recording=null;toast("Video başlatılamadı: "+e.getMessage());}
        }
    }
    void stopCamera(){
        cameraScreen=false;handler.removeCallbacks(hideRecordingControls);handler.removeCallbacks(hideFocus);recordControlsHidden=false;if(zoomAnimator!=null)zoomAnimator.cancel();handler.removeCallbacks(hideDial);if(zoomDial!=null){zoomDial.animate().cancel();zoomDial.setVisibility(View.GONE);}resetZoomHud();++bindGeneration;++countdownToken;counting=false;busy=false;
        if(recording!=null){recording.stop();recording=null;}disableTorchHardware();desiredTorch=false;forceConcurrent=false;
        if(camera!=null)camera.getCameraInfo().getZoomState().removeObservers(this);if(provider!=null)try{provider.unbindAll();}catch(Exception ignored){}
        camera=null;torchCamera=null;activePreview=null;telemetry=new CameraTelemetry();getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    void stopPlayer(){if(player!=null){player.stopPlayback();player=null;}}
    static String format(long ms){return String.format(Locale.US,"%02d:%02d.%01d",ms/60000,(ms/1000)%60,(ms%1000)/100);}
    static class Segment {long start,end;Segment(long a,long b){start=a;end=b;}}
    void openEditor(Uri u){
        if(exporting)return;closeStudio();++galleryGeneration;stopCamera();stopPlayer();screen=3;base(false);
        studio=new StudioEditor(this,u);studio.build(root);
    }
    void exportSeparate(Uri uri,List<Segment> pieces,List<androidx.media3.common.Effect> effects,boolean mute,int height){
        if(exporting||pieces.isEmpty())return;splitExports.clear();splitExports.addAll(pieces);splitTotal=pieces.size();splitSaved=0;export(uri,Collections.singletonList(splitExports.removeFirst()),effects,mute,height);
    }
    void clearSplit(){splitExports.clear();splitTotal=splitSaved=0;}
    void export(Uri uri,List<Segment> pieces,List<androidx.media3.common.Effect> effects,boolean mute,int height){
        if(exporting)return;exporting=true;
        ProgressBar progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);progress.setProgressTintList(ColorStateList.valueOf(WHITE));
        android.app.Dialog dialog=customDialog("Video dışa aktarılıyor",null,progress,"İptal",()->{if(transformer!=null){transformer.cancel();transformer=null;exporting=false;clearSplit();if(exportFile!=null)exportFile.delete();}},null,null);dialog.setCancelable(false);
        try{
            exportFile=new File(getCacheDir(),"export_"+System.currentTimeMillis()+".mp4");final File file=exportFile;
            List<EditedMediaItem> items=new ArrayList<>();
            for(Segment s:pieces){MediaItem item=new MediaItem.Builder().setUri(uri).setClippingConfiguration(new MediaItem.ClippingConfiguration.Builder().setStartPositionMs(s.start).setEndPositionMs(s.end).build()).build();items.add(new EditedMediaItem.Builder(item).setRemoveAudio(mute).setEffects(new Effects(java.util.Collections.emptyList(),effects)).build());}
            Composition composition=new Composition.Builder(new EditedMediaItemSequence.Builder(items).build()).build();
            transformer=new Transformer.Builder(this).addListener(new Transformer.Listener(){
                @Override public void onCompleted(Composition c,ExportResult r){
                    transformer=null;io.execute(()->{
                        Uri out=null;boolean ok=false;
                        try{
                            ContentValues values=mediaValues(true,"VC_EDIT_");values.put(MediaStore.MediaColumns.IS_PENDING,1);
                            out=getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,values);if(out==null)throw new IOException("insert");
                            try(InputStream in=new FileInputStream(file);OutputStream os=getContentResolver().openOutputStream(out)){if(os==null)throw new IOException("output");byte[] buf=new byte[65536];int n;while((n=in.read(buf))!=-1)os.write(buf,0,n);}
                            ContentValues done=new ContentValues();done.put(MediaStore.MediaColumns.IS_PENDING,0);if(getContentResolver().update(out,done,null,null)<=0)throw new IOException("publish");ok=true;
                        }catch(Exception e){if(out!=null)try{getContentResolver().delete(out,null,null);}catch(Exception ignored){}}finally{file.delete();}
                        boolean success=ok;Uri savedUri=out;main.execute(()->{exporting=false;dialog.dismiss();if(success)rememberMedia(savedUri,true);if(splitTotal>0){if(success)splitSaved++;if(success&&!splitExports.isEmpty()&&!isFinishing()){export(uri,Collections.singletonList(splitExports.removeFirst()),effects,mute,height);return;}toast(splitSaved+" / "+splitTotal+" video kopyası kaydedildi.");clearSplit();}else toast(success?"Video kopyası galeriye kaydedildi.":"Dışa aktarma başarısız.");if(success&&!isFinishing())showGallery(false);});
                    });
                }
                @Override public void onError(Composition c,ExportResult r,ExportException e){transformer=null;exporting=false;clearSplit();file.delete();dialog.dismiss();toast("Dışa aktarma hatası: "+e.getErrorCodeName());}
            }).build();transformer.start(composition,file.getAbsolutePath());final Transformer active=transformer;handler.post(new Runnable(){public void run(){if(transformer!=active||!exporting)return;ProgressHolder p=new ProgressHolder();int state=active.getProgress(p);if(state==Transformer.PROGRESS_STATE_AVAILABLE)progress.setProgress(p.progress);handler.postDelayed(this,250);}});
        }catch(Exception e){exporting=false;clearSplit();dialog.dismiss();toast("Dışa aktarma başlatılamadı: "+e.getMessage());}
    }
    @Override public void onBackPressed(){if(exporting||deleting)return;if(screen==4){openPhoto(galleryItems.get(photoIndex).uri);return;}if(screen==1&&selectionMode){showGallery(false);return;}if(cameraScreen&&locked()){capture();return;}if(screen==3||screen==2){showGallery(false);return;}if(screen==1){requestCamera();return;}if(cameraScreen&&minimal){minimal=false;updateControls();return;}if(cameraScreen&&expanded){expanded=false;updateControls();return;}super.onBackPressed();}
    @Override protected void onResume(){super.onResume();if(updater!=null)updater.onResume();}
    @Override protected void onStop(){super.onStop();if(cameraScreen){desiredTorch=false;disableTorchHardware();if(recording!=null){finalizing=true;recording.stop();recording=null;}counting=false;++countdownToken;updateControls();}if(player!=null)player.pause();if(studio!=null)studio.pause();}
    @Override protected void onDestroy(){if(updater!=null)updater.close();closeStudio();stopCamera();stopPlayer();if(transformer!=null)transformer.cancel();try{manager.unregisterTorchCallback(torchCallback);}catch(Exception ignored){}io.shutdown();photoIo.shutdownNow();super.onDestroy();}
}
