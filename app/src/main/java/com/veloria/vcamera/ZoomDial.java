package com.veloria.vcamera;
import android.graphics.*;
import android.view.*;
import java.util.Locale;
final class ZoomDial extends View {
    final MainActivity a; final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); boolean dragging=false; float lastX;
    ZoomDial(MainActivity a){super(a);this.a=a;setContentDescription("Yakınlaştırma kadranı. Sağa sola sürükle.");}
    float dp(float n){return a.dp(n);}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);float w=getWidth(),h=getHeight(),cx=w/2,radius=Math.max(w*.64f,dp(190)),cy=radius+dp(5);
        RectF rect=new RectF(cx-radius,cy-radius,cx+radius,cy+radius);
        p.setStyle(Paint.Style.FILL);p.setColor(0x451a1a1a);c.drawArc(rect,180,180,true,p);
        float center=(float)Math.log(Math.max(.1f,a.zoom)),min=(float)Math.log(Math.max(.1f,a.widestZoom())),max=(float)Math.log(Math.max(1f,a.maximumZoom()));
        p.setStrokeCap(Paint.Cap.ROUND);
        for(int i=(int)Math.ceil(min/.035f);i<=(int)Math.floor(max/.035f);i++){float value=i*.035f;double angle=Math.toRadians(-90+(value-center)/.035f*3.0);if(Math.abs(Math.toDegrees(angle)+90)>85)continue;float x1=cx+(float)Math.cos(angle)*(radius-dp(4)),y1=cy+(float)Math.sin(angle)*(radius-dp(4));float len=i%5==0?dp(13):dp(6);float x2=cx+(float)Math.cos(angle)*(radius-dp(4)-len),y2=cy+(float)Math.sin(angle)*(radius-dp(4)-len);p.setColor(i%5==0?Color.WHITE:0xaaffffff);p.setStrokeWidth(dp(i%5==0?2:1));c.drawLine(x1,y1,x2,y2,p);}
        p.setColor(Color.WHITE);p.setStrokeWidth(dp(3));c.drawLine(cx,dp(5),cx,dp(24),p);p.setTextAlign(Paint.Align.CENTER);p.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));p.setTextSize(dp(23));c.drawText(String.format(Locale.US,"%.1f×",a.zoom),cx,dp(48),p);
        p.setTextSize(dp(12));p.setColor(0xbbffffff);for(float v:new float[]{.5f,1f,2f,3f,5f,10f,20f,30f,50f,100f}){if(v<a.widestZoom()-.04f||v>a.maximumZoom()+.04f||Math.abs(v-a.zoom)<.12f)continue;double angle=Math.toRadians(-90+(Math.log(v)-center)/.035*3);if(Math.abs(Math.toDegrees(angle)+90)>70)continue;float rr=radius-dp(27),xx=cx+(float)Math.cos(angle)*rr,yy=cy+(float)Math.sin(angle)*rr;if(Math.abs(xx-cx)>dp(37)&&yy<h-dp(5))c.drawText(String.format(Locale.US,v<1?"%.1f":"%.0f",v),xx,yy,p);}
    }
    @Override public boolean onTouchEvent(MotionEvent e){switch(e.getActionMasked()){case MotionEvent.ACTION_DOWN:dragging=true;lastX=e.getX();a.handler.removeCallbacks(a.hideDial);return true;case MotionEvent.ACTION_MOVE:float x=e.getX();a.dialDrag(x-lastX);lastX=x;return true;case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:dragging=false;a.showDial();performClick();return true;}return true;}
    @Override public boolean performClick(){super.performClick();return true;}
}
