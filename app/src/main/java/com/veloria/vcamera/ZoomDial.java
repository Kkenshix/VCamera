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
        p.setStyle(Paint.Style.FILL);p.setColor(0xb81a1a1a);c.drawArc(rect,180,180,true,p);
        float center=(float)Math.log(Math.max(.1f,a.zoom)),min=(float)Math.log(Math.max(.1f,a.widestZoom())),max=(float)Math.log(Math.max(1f,a.maximumZoom()));
        p.setStrokeCap(Paint.Cap.ROUND);
        for(int i=-35;i<=35;i++){double angle=Math.toRadians(-90+i*3.0);float value=center+i*.035f;if(value<min-.01f||value>max+.01f)continue;float x1=cx+(float)Math.cos(angle)*(radius-dp(4)),y1=cy+(float)Math.sin(angle)*(radius-dp(4));float len=i%5==0?dp(13):dp(6);float x2=cx+(float)Math.cos(angle)*(radius-dp(4)-len),y2=cy+(float)Math.sin(angle)*(radius-dp(4)-len);p.setColor(i==0?Color.WHITE:0xaaffffff);p.setStrokeWidth(dp(i==0?3:1));c.drawLine(x1,y1,x2,y2,p);}
        p.setColor(Color.WHITE);p.setTextAlign(Paint.Align.CENTER);p.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));p.setTextSize(dp(23));c.drawText(String.format(Locale.US,"%.1f×",a.zoom),cx,dp(48),p);
        p.setTextSize(dp(11));p.setColor(0xbbffffff);c.drawText("‹  SÜRÜKLE  ›",cx,dp(67),p);
    }
    @Override public boolean onTouchEvent(MotionEvent e){switch(e.getActionMasked()){case MotionEvent.ACTION_DOWN:dragging=true;lastX=e.getX();a.handler.removeCallbacks(a.hideDial);return true;case MotionEvent.ACTION_MOVE:float x=e.getX();a.dialDrag(x-lastX);lastX=x;return true;case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:dragging=false;a.showDial();performClick();return true;}return true;}
    @Override public boolean performClick(){super.performClick();return true;}
}
