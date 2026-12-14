package com.veloria.vcamera;

import android.app.*;
import android.graphics.*;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.*;
import androidx.media3.effect.Presentation;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import java.util.*;
import java.util.concurrent.*;

@UnstableApi
final class StudioEditor {
    final MainActivity a; final Uri source;
    ExoPlayer player; PlayerView playerView; LinearLayout page,clipRow,tools;
    Timeline timeline; TextView timeLabel,playButton,info;
    long duration=0,start=0,end=0,position=0;
    int rotation=0,height=0,filter=0; float brightness=0,contrast=0,crop=0;
    boolean mirror=false,mute=false,released=false,dragging=false,selectionPlayback=false;
    final ArrayList<MainActivity.Segment> clips=new ArrayList<>();
    final ArrayDeque<ArrayList<MainActivity.Segment>> undo=new ArrayDeque<>();
    final ExecutorService thumbnails=Executors.newSingleThreadExecutor();
    final ArrayList<Bitmap> frames=new ArrayList<>();
    final Handler handler=new Handler(Looper.getMainLooper());
    final Runnable clock=new Runnable(){public void run(){
        if(released||player==null)return;
        if(!dragging){position=player.getCurrentPosition();if(selectionPlayback&&position>=end){player.pause();selectionPlayback=false;}update();}
        handler.postDelayed(this,100);
    }};
    StudioEditor(MainActivity activity,Uri uri){a=activity;source=uri;}
    int dp(float n){return a.dp(n);}
    void build(FrameLayout root){
        page=a.column();page.setPadding(dp(12),dp(6),dp(12),dp(8));root.addView(page,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout head=a.row();head.addView(a.button("‹",()->a.showGallery(false)));TextView title=a.text("Studio",22);title.setTypeface(null,Typeface.BOLD);
        head.addView(title,new LinearLayout.LayoutParams(0,dp(48),1));head.addView(a.button("Kopya kaydet",this::export));a.add(page,head);
        player=new ExoPlayer.Builder(a).build();playerView=new PlayerView(a);playerView.setUseController(false);playerView.setPlayer(player);page.addView(playerView,new LinearLayout.LayoutParams(-1,0,1));
        player.setMediaItem(MediaItem.fromUri(source));player.addListener(new Player.Listener(){
            @Override public void onPlaybackStateChanged(int state){if(state==Player.STATE_READY&&duration==0){long d=player.getDuration();if(d>0){duration=d;end=d;update();loadFrames();}}}
            @Override public void onIsPlayingChanged(boolean playing){if(playButton!=null)playButton.setText(playing?"Ⅱ":"▶");}
            @Override public void onPlayerError(PlaybackException e){a.toast("Video oynatılamadı: "+e.getErrorCodeName());}
        });player.prepare();
        LinearLayout playback=a.row();playButton=a.button("▶",()->{if(player.isPlaying()){player.pause();selectionPlayback=false;}else{if(position<start||position>=end)seek(start);selectionPlayback=true;player.play();}});playback.addView(playButton);
        timeLabel=a.text("00:00 / 00:00",13);playback.addView(timeLabel,new LinearLayout.LayoutParams(0,dp(42),1));playback.addView(a.button("↶",this::undo));a.add(page,playback);
        timeline=new Timeline();page.addView(timeline,new LinearLayout.LayoutParams(-1,dp(82)));
        info=a.text("Sınırları sürükleyerek kırp",12);a.add(page,info);
        LinearLayout trim=a.row();a.cell(trim,a.button("Başlangıç",()->precise(true)));a.cell(trim,a.button("Bitiş",()->precise(false)));a.cell(trim,a.button("Böl",this::split));a.add(page,trim);
        HorizontalScrollView sc=new HorizontalScrollView(a);sc.setHorizontalScrollBarEnabled(false);clipRow=a.row();sc.addView(clipRow);page.addView(sc,new LinearLayout.LayoutParams(-1,dp(50)));renderClips();
        HorizontalScrollView toolScroll=new HorizontalScrollView(a);toolScroll.setHorizontalScrollBarEnabled(false);tools=a.row();toolScroll.addView(tools);page.addView(toolScroll,new LinearLayout.LayoutParams(-1,dp(54)));
        tool("＋ Parça",this::addClip);tool("Döndür",()->{rotation=(rotation+90)%360;applyEffects();});tool("Ayna",()->{mirror=!mirror;applyEffects();});
        tool("Oran",()->a.choose("Kadraj",new String[]{"Orijinal","9:16","1:1","16:9","4:5","3:4"},0,i->{crop=new float[]{0,9f/16,1,16f/9,4f/5,3f/4}[i];applyEffects();}));
        tool("Renk",this::color);tool("Filtre",()->a.choose("Filtre",new String[]{"Orijinal","Siyah beyaz","Negatif"},filter,i->{filter=i;applyEffects();}));
        tool("Ses",()->{mute=!mute;player.setVolume(mute?0:1);a.toast(mute?"Ses kapalı":"Ses açık");});
        tool("Kalite",()->a.choose("Çıktı yüksekliği",new String[]{"Orijinal","480p","720p","1080p","2160p"},0,i->{height=new int[]{0,480,720,1080,2160}[i];a.toast(height==0?"Orijinal çözünürlük":height+"p");}));
        handler.post(clock);a.enter(page,12,260);
    }
    void tool(String text,Runnable run){TextView b=a.button(text,run);b.setTextSize(13);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,dp(44));p.setMargins(dp(3),0,dp(3),0);tools.addView(b,p);}
    void seek(long p){if(player==null||duration<=0)return;position=Math.max(0,Math.min(duration,p));player.seekTo(position);update();}
    void update(){if(timeLabel==null)return;timeLabel.setText(MainActivity.format(position)+" / "+MainActivity.format(duration));info.setText(MainActivity.format(start)+" – "+MainActivity.format(end)+"  •  "+MainActivity.format(Math.max(0,end-start)));if(timeline!=null)timeline.invalidate();}
    void precise(boolean isStart){
        if(duration<=0)return;EditText input=new EditText(a);input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);input.setText(String.format(Locale.US,"%.3f",(isStart?start:end)/1000.0));input.setSelectAllOnFocus(true);
        input.setTextColor(0xffffffff);input.setBackground(a.bg(0xff252525,14));input.setPadding(dp(12),dp(10),dp(12),dp(10));a.customDialog((isStart?"Başlangıç":"Bitiş")+" (saniye)",null,input,"İptal",null,"Uygula",()->{try{long p=Math.round(Double.parseDouble(input.getText().toString().replace(',','.'))*1000);if(isStart)start=Math.max(0,Math.min(end-1,p));else end=Math.max(start+1,Math.min(duration,p));seek(isStart?start:end);}catch(Exception e){a.toast("Geçerli süre gir.");}});
    }
    void snapshot(){ArrayList<MainActivity.Segment> copy=new ArrayList<>();for(MainActivity.Segment c:clips)copy.add(new MainActivity.Segment(c.start,c.end));undo.push(copy);if(undo.size()>30)undo.removeLast();}
    void undo(){if(undo.isEmpty()){a.toast("Geri alınacak parça işlemi yok.");return;}clips.clear();clips.addAll(undo.pop());renderClips();}
    void addClip(){if(end<=start||duration<=0)return;snapshot();clips.add(new MainActivity.Segment(start,end));renderClips();}
    void split(){if(position<=start||position>=end){a.toast("Oynatma çizgisini kesilecek noktaya getir.");return;}snapshot();int index=-1;for(int i=0;i<clips.size();i++){MainActivity.Segment c=clips.get(i);if(c.start==start&&c.end==end){index=i;break;}}if(index>=0)clips.remove(index);else index=clips.size();clips.add(index,new MainActivity.Segment(start,position));clips.add(index+1,new MainActivity.Segment(position,end));start=position;renderClips();update();}
    void renderClips(){
        clipRow.removeAllViews();if(clips.isEmpty()){clipRow.addView(a.text("Parça ekle veya Böl ile seçimi projeye ekle",12));return;}
        for(int i=0;i<clips.size();i++){final int index=i;MainActivity.Segment c=clips.get(i);TextView b=a.button((i+1)+" · "+MainActivity.format(c.end-c.start),()->clipMenu(index));b.setTextSize(12);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,dp(43));lp.setMargins(0,0,dp(5),0);clipRow.addView(b,lp);}
    }
    void clipMenu(int i){
        if(i>=clips.size())return;
        a.choose("Parça "+(i+1),new String[]{"Seç ve önizle","Sola taşı","Sağa taşı","Çoğalt","Sil","Kopya olarak kaydet"},-1,k->{
            if(i>=clips.size())return;MainActivity.Segment c=clips.get(i);
            if(k==0){start=c.start;end=c.end;player.pause();seek(start);return;}
            if(k==5){pause();a.export(source,Collections.singletonList(new MainActivity.Segment(c.start,c.end)),effects(true),mute,height);return;}
            if((k==1&&i==0)||(k==2&&i==clips.size()-1))return;snapshot();
            if(k==1)Collections.swap(clips,i,i-1);if(k==2)Collections.swap(clips,i,i+1);if(k==3)clips.add(i+1,new MainActivity.Segment(c.start,c.end));if(k==4)clips.remove(i);renderClips();
        });
    }
    List<Effect> effects(boolean output){
        List<Effect> list=new ArrayList<>();
        if(rotation!=0||mirror)list.add(new ScaleAndRotateTransformation.Builder().setRotationDegrees(rotation).setScale(mirror?-1f:1f,1f).build());
        if(filter==1)list.add(RgbFilter.createGrayscaleFilter());if(filter==2)list.add(RgbFilter.createInvertedFilter());
        if(brightness!=0)list.add(new Brightness(brightness));if(contrast!=0)list.add(new Contrast(contrast));
        if(crop>0)list.add(Presentation.createForAspectRatio(crop,Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP));
        if(output&&height>0)list.add(Presentation.createForHeight(height));return list;
    }
    void applyEffects(){if(player==null)return;try{player.setVideoEffects(effects(false));}catch(Exception e){a.toast("Önizleme efekti desteklenmiyor; dışa aktarırken uygulanacak.");}}
    void color(){
        LinearLayout panel=a.column();panel.setPadding(dp(18),dp(12),dp(18),dp(12));
        for(int i=0;i<2;i++){final int kind=i;TextView label=a.text(i==0?"Parlaklık":"Kontrast",14);a.add(panel,label);SeekBar bar=new SeekBar(a);bar.setMax(200);bar.setProgress(100+Math.round(100*(i==0?brightness:contrast)));a.add(panel,bar);bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int p,boolean from){if(from){float value=(p-100)/100f;if(kind==0)brightness=value;else contrast=value;}}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){applyEffects();}});}
        a.customDialog("Renk düzenle",null,panel,"Sıfırla",()->{brightness=contrast=0;applyEffects();},"Tamam",this::applyEffects);
    }
    void export(){if(duration<=0||end<=start)return;pause();ArrayList<MainActivity.Segment> out=new ArrayList<>();for(MainActivity.Segment c:clips)out.add(new MainActivity.Segment(c.start,c.end));if(out.isEmpty()){a.export(source,Collections.singletonList(new MainActivity.Segment(start,end)),effects(true),mute,height);return;}a.choose("Kopya olarak kaydet",new String[]{"Seçili aralığı kaydet","Parçaları birleştir","Her parçayı ayrı video olarak kaydet"},-1,k->{if(k==0)a.export(source,Collections.singletonList(new MainActivity.Segment(start,end)),effects(true),mute,height);if(k==1)a.export(source,out,effects(true),mute,height);if(k==2)a.exportSeparate(source,out,effects(true),mute,height);});}
    void loadFrames(){
        final long d=duration;thumbnails.execute(()->{MediaMetadataRetriever r=new MediaMetadataRetriever();ArrayList<Bitmap> got=new ArrayList<>();try{r.setDataSource(a,source);for(int i=0;i<10&&!released;i++){Bitmap b=r.getScaledFrameAtTime((long)((i+.5)*d/10)*1000,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,128,96);if(b!=null)got.add(b);}}catch(Exception ignored){}finally{try{r.release();}catch(Exception ignored){}}handler.post(()->{if(released){for(Bitmap b:got)b.recycle();return;}frames.addAll(got);timeline.invalidate();});});
    }
    void pause(){if(player!=null)player.pause();}
    void release(){released=true;handler.removeCallbacksAndMessages(null);thumbnails.shutdownNow();if(player!=null){playerView.setPlayer(null);player.release();player=null;}for(Bitmap b:frames)b.recycle();frames.clear();}
    final class Timeline extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);int drag=0;
        Timeline(){super(a);setContentDescription("Video zaman çizelgesi, başlangıç ve bitiş tutamaçları");}
        float x(long ms){return dp(12)+(getWidth()-dp(24))*ms/Math.max(1f,duration);}
        long value(float x){return Math.max(0,Math.min(duration,Math.round((x-dp(12))*duration/Math.max(1f,getWidth()-dp(24)))));}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);float l=dp(12),r=getWidth()-dp(12),top=dp(12),bottom=getHeight()-dp(12);
            paint.setColor(0xff242424);c.drawRoundRect(l,top,r,bottom,dp(5),dp(5),paint);
            if(!frames.isEmpty()){float width=(r-l)/frames.size();for(int i=0;i<frames.size();i++)c.drawBitmap(frames.get(i),null,new RectF(l+i*width,top,l+(i+1)*width,bottom),paint);}
            float sx=x(start),ex=x(end);paint.setColor(0xaa000000);c.drawRect(l,top,sx,bottom,paint);c.drawRect(ex,top,r,bottom,paint);
            paint.setColor(Color.WHITE);c.drawRect(sx,top,ex,top+dp(3),paint);c.drawRect(sx,bottom-dp(3),ex,bottom,paint);
            c.drawRoundRect(sx-dp(6),top,sx+dp(6),bottom,dp(4),dp(4),paint);c.drawRoundRect(ex-dp(6),top,ex+dp(6),bottom,dp(4),dp(4),paint);
            paint.setColor(Color.BLACK);c.drawRect(sx-dp(1),top+dp(14),sx+dp(1),bottom-dp(14),paint);c.drawRect(ex-dp(1),top+dp(14),ex+dp(1),bottom-dp(14),paint);
            paint.setColor(Color.WHITE);paint.setStrokeWidth(dp(2));float px=x(position);c.drawLine(px,dp(3),px,getHeight()-dp(3),paint);
        }
        @Override public boolean onTouchEvent(android.view.MotionEvent e){
            if(duration<=0)return true;float px=e.getX();int act=e.getActionMasked();
            if(act==MotionEvent.ACTION_DOWN){dragging=true;pause();selectionPlayback=false;float ds=Math.abs(px-x(start)),de=Math.abs(px-x(end));drag=ds<dp(22)&&ds<=de?1:de<dp(22)?2:3;}
            if(act==MotionEvent.ACTION_DOWN||act==MotionEvent.ACTION_MOVE){long p=value(px);if(drag==1){start=Math.min(end-1,p);seek(start);}else if(drag==2){end=Math.max(start+1,p);seek(end);}else seek(p);return true;}
            if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL){dragging=false;drag=0;performClick();return true;}return true;
        }
        @Override public boolean performClick(){super.performClick();return true;}
    }
}
