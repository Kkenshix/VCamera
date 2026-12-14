package com.veloria.vcamera;

import android.content.ContentValues;
import android.graphics.*;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import java.io.*;

@androidx.media3.common.util.UnstableApi
final class PhotoCropEditor {
    final MainActivity a; final Uri uri;
    final RectF crop=new RectF(0,0,1,1);
    CropView canvas; TextView save;
    Bitmap preview;
    boolean saving=false;
    PhotoCropEditor(MainActivity activity,Uri source){a=activity;uri=source;}
    void build(FrameLayout root){
        LinearLayout page=a.column();page.setPadding(a.dp(12),a.dp(8),a.dp(12),a.dp(12));root.addView(page,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout head=a.row();head.addView(a.button("‹",()->{if(!saving)a.openPhoto(uri);}));
        TextView title=a.text("Fotoğrafı kırp",20);head.addView(title,new LinearLayout.LayoutParams(0,a.dp(48),1));a.add(page,head);
        canvas=new CropView();page.addView(canvas,new LinearLayout.LayoutParams(-1,0,1));
        a.add(page,a.text("Kenarları veya köşeleri sürükle. Alanı taşımak için içinden tut.",13));
        LinearLayout controls=a.row();a.cell(controls,a.button("Sıfırla",()->{if(!saving){crop.set(0,0,1,1);canvas.invalidate();}}));
        a.cell(controls,a.button("Oran",()->{if(!saving&&preview!=null)a.choose("Kırpma oranı",new String[]{"Serbest","1:1","3:4","4:3","9:16","16:9"},-1,i->setRatio(new float[]{0,1,3f/4,4f/3,9f/16,16f/9}[i]));}));a.add(page,controls);
        save=a.button("Kopya olarak kaydet",this::save);save.setEnabled(false);save.setAlpha(.45f);a.add(page,save);
        a.photoIo.execute(()->{
            try{
                Bitmap bmp=ImageDecoder.decodeBitmap(ImageDecoder.createSource(a.getContentResolver(),uri),(decoder,info,source)->{
                    int w=info.getSize().getWidth(),h=info.getSize().getHeight();float scale=Math.min(1f,1800f/Math.max(w,h));
                    decoder.setTargetSize(Math.max(1,Math.round(w*scale)),Math.max(1,Math.round(h*scale)));decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                });
                a.main.execute(()->{if(!canvas.isAttachedToWindow()||a.isFinishing()){bmp.recycle();return;}preview=bmp;canvas.invalidate();save.setEnabled(true);save.setAlpha(1);});
            }catch(Exception e){a.main.execute(()->{if(canvas.isAttachedToWindow())a.toast("Fotoğraf açılamadı.");});}
        });
    }
    void setRatio(float ratio){
        if(preview==null)return;
        if(ratio<=0){crop.set(0,0,1,1);}else{
            float aspect=ratio*preview.getHeight()/preview.getWidth();
            float w=Math.min(1f,aspect),h=Math.min(1f,1f/aspect);crop.set((1-w)/2,(1-h)/2,(1+w)/2,(1+h)/2);
        }
        canvas.invalidate();
    }
    void save(){
        if(saving||preview==null)return;saving=true;a.exporting=true;save.setEnabled(false);save.setText("Kaydediliyor…");
        RectF selection=new RectF(crop);
        a.io.execute(()->{
            Uri out=null;Bitmap bitmap=null;boolean ok=false;
            try{
                bitmap=ImageDecoder.decodeBitmap(ImageDecoder.createSource(a.getContentResolver(),uri),(decoder,info,source)->{
                    int w=info.getSize().getWidth(),h=info.getSize().getHeight();
                    // Bound very large source images to avoid exhausting the process heap.
                    double scale=Math.min(1d,Math.sqrt(24000000d/((double)w*h)));
                    int tw=Math.max(1,(int)Math.round(w*scale)),th=Math.max(1,(int)Math.round(h*scale));
                    if(tw!=w||th!=h)decoder.setTargetSize(tw,th);
                    int left=Math.min(tw-1,Math.max(0,(int)Math.floor(selection.left*tw))),top=Math.min(th-1,Math.max(0,(int)Math.floor(selection.top*th)));
                    int right=Math.min(tw,Math.max(left+1,(int)Math.ceil(selection.right*tw))),bottom=Math.min(th,Math.max(top+1,(int)Math.ceil(selection.bottom*th)));
                    decoder.setCrop(new Rect(left,top,right,bottom));decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                });
                String mime=a.getContentResolver().getType(uri);boolean png=bitmap.hasAlpha()&&!"image/jpeg".equals(mime);
                ContentValues values=a.mediaValues(false,"VC_CROP_");
                if(png){values.put(MediaStore.MediaColumns.DISPLAY_NAME,"VC_CROP_"+System.currentTimeMillis()+".png");values.put(MediaStore.MediaColumns.MIME_TYPE,"image/png");}
                values.put(MediaStore.MediaColumns.IS_PENDING,1);out=a.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values);
                if(out==null)throw new IOException("insert");
                try(OutputStream stream=a.getContentResolver().openOutputStream(out)){if(stream==null||!bitmap.compress(png?Bitmap.CompressFormat.PNG:Bitmap.CompressFormat.JPEG,96,stream))throw new IOException("write");}
                ContentValues done=new ContentValues();done.put(MediaStore.MediaColumns.IS_PENDING,0);
                if(a.getContentResolver().update(out,done,null,null)<=0)throw new IOException("publish");ok=true;
            }catch(Exception|OutOfMemoryError e){if(out!=null)try{a.getContentResolver().delete(out,null,null);}catch(Exception ignored){}}
            finally{if(bitmap!=null)bitmap.recycle();}
            final boolean success=ok;final Uri saved=out;
            a.main.execute(()->{saving=false;a.exporting=false;if(a.isFinishing()||a.isDestroyed())return;if(success){a.rememberMedia(saved,false);a.toast("Fotoğraf kopyası kaydedildi.");a.showGallery(false);}else{save.setEnabled(true);save.setText("Kopya olarak kaydet");a.toast("Fotoğraf kaydedilemedi.");}});
        });
    }
    final class CropView extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        final RectF image=new RectF();int edges=0;float lastX,lastY;
        CropView(){super(a);setContentDescription("Sürüklenebilir fotoğraf kırpma alanı");}
        RectF bounds(){return new RectF(image.left+crop.left*image.width(),image.top+crop.top*image.height(),image.left+crop.right*image.width(),image.top+crop.bottom*image.height());}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);if(preview==null)return;
            float w=Math.max(1,getWidth()-a.dp(20)),h=Math.max(1,getHeight()-a.dp(20)),fit=Math.min(w/preview.getWidth(),h/preview.getHeight());
            float pw=preview.getWidth()*fit,ph=preview.getHeight()*fit;
            image.set((getWidth()-pw)/2,(getHeight()-ph)/2,(getWidth()+pw)/2,(getHeight()+ph)/2);
            paint.setColor(Color.WHITE);paint.setStyle(Paint.Style.FILL);c.drawBitmap(preview,null,image,paint);
            RectF r=bounds();paint.setColor(0x99000000);
            c.drawRect(image.left,image.top,image.right,r.top,paint);c.drawRect(image.left,r.bottom,image.right,image.bottom,paint);
            c.drawRect(image.left,r.top,r.left,r.bottom,paint);c.drawRect(r.right,r.top,image.right,r.bottom,paint);
            paint.setColor(Color.WHITE);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(a.dp(2));c.drawRect(r,paint);
            paint.setStrokeWidth(a.dp(1));paint.setColor(0x88ffffff);
            for(int i=1;i<3;i++){float x=r.left+r.width()*i/3,y=r.top+r.height()*i/3;c.drawLine(x,r.top,x,r.bottom,paint);c.drawLine(r.left,y,r.right,y,paint);}
            paint.setColor(Color.WHITE);paint.setStrokeWidth(a.dp(4));float n=a.dp(14);
            for(float x:new float[]{r.left,r.right})for(float y:new float[]{r.top,r.bottom}){c.drawLine(x,y,x+(x==r.left?n:-n),y,paint);c.drawLine(x,y,x,y+(y==r.top?n:-n),paint);}
            paint.setStyle(Paint.Style.FILL);
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            if(preview==null||saving||image.width()<=0||image.height()<=0)return true;
            float x=e.getX(),y=e.getY();RectF r=bounds();float margin=a.dp(24);
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    edges=0;
                    if(y>=r.top-margin&&y<=r.bottom+margin){float l=Math.abs(x-r.left),rr=Math.abs(x-r.right);if(Math.min(l,rr)<margin)edges|=l<=rr?1:2;}
                    if(x>=r.left-margin&&x<=r.right+margin){float t=Math.abs(y-r.top),b=Math.abs(y-r.bottom);if(Math.min(t,b)<margin)edges|=t<=b?4:8;}
                    if(edges==0&&r.contains(x,y))edges=16;lastX=x;lastY=y;return true;
                case MotionEvent.ACTION_MOVE:
                    float dx=(x-lastX)/image.width(),dy=(y-lastY)/image.height();lastX=x;lastY=y;
                    if(edges==16){crop.offset(Math.max(-crop.left,Math.min(1-crop.right,dx)),Math.max(-crop.top,Math.min(1-crop.bottom,dy)));}
                    else{
                        float minW=Math.min(.2f,a.dp(30)/image.width()),minH=Math.min(.2f,a.dp(30)/image.height());
                        if((edges&1)!=0)crop.left=Math.max(0,Math.min(crop.right-minW,crop.left+dx));
                        if((edges&2)!=0)crop.right=Math.min(1,Math.max(crop.left+minW,crop.right+dx));
                        if((edges&4)!=0)crop.top=Math.max(0,Math.min(crop.bottom-minH,crop.top+dy));
                        if((edges&8)!=0)crop.bottom=Math.min(1,Math.max(crop.top+minH,crop.bottom+dy));
                    }invalidate();return true;
                case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:edges=0;performClick();return true;
            }return true;
        }
        @Override public boolean performClick(){super.performClick();return true;}
    }
}
