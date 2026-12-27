package com.yagay.YFloat;

import android.content.Context;
import android.graphics.*;
import android.net.Uri;
import android.view.MotionEvent;
import android.view.View;
import java.util.concurrent.*;

/** Native fit-center crop selection using the original bitmap coordinate math. */
final class RegionPicker extends View implements AutoCloseable {
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private Bitmap preview;
    private final RectF image=new RectF(),selection=new RectF(0,0,1,1);
    private float startX,startY;
    private String uri;
    private boolean dragging,closed;
    private int generation;
    RegionPicker(Context c){super(c);setContentDescription("OCR image region selection");setVisibility(GONE);setLayerType(View.LAYER_TYPE_SOFTWARE,null);}
    void load(String value,java.util.function.Consumer<String> result){
        int revision=++generation;uri=null;
        if(preview!=null){preview.recycle();preview=null;}invalidate();
        io.execute(()->{
            Bitmap bitmap=null;
            try{
                Uri u=Uri.parse(value);if(!"content".equals(u.getScheme()))throw new IllegalArgumentException();
                var resolver=getContext().getContentResolver();
                BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
                try(var input=resolver.openInputStream(u)){BitmapFactory.decodeStream(input,null,bounds);}
                if(bounds.outWidth<=0||bounds.outHeight<=0)throw new IllegalArgumentException();
                int factor=1;while(bounds.outWidth/factor>1600||bounds.outHeight/factor>1600)factor*=2;
                BitmapFactory.Options opts=new BitmapFactory.Options();opts.inSampleSize=factor;
                try(var input=resolver.openInputStream(u)){bitmap=BitmapFactory.decodeStream(input,null,opts);}
                if(bitmap==null)throw new IllegalArgumentException();
                Bitmap decoded=bitmap;
                post(()->{if(closed||revision!=generation){decoded.recycle();return;}preview=decoded;uri=value;selection.set(0,0,1,1);setVisibility(VISIBLE);invalidate();result.accept("拖动框选识别区域");});
            }catch(Exception e){if(bitmap!=null)bitmap.recycle();post(()->{if(!closed&&revision==generation)result.accept("图片预览失败");});}
        });
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);if(preview==null||getWidth()<=0||getHeight()<=0)return;
        float scale=Math.min(getWidth()/(float)preview.getWidth(),getHeight()/(float)preview.getHeight());
        float w=preview.getWidth()*scale,h=preview.getHeight()*scale;image.set((getWidth()-w)/2,(getHeight()-h)/2,(getWidth()+w)/2,(getHeight()+h)/2);
        c.drawBitmap(preview,null,image,paint);
        RectF region=new RectF(image.left+selection.left*w,image.top+selection.top*h,image.left+selection.right*w,image.top+selection.bottom*h);
        paint.setColor(0xff00a5ff);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(3);c.drawRect(region,paint);paint.setStyle(Paint.Style.FILL);
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(preview==null||image.width()<=0||image.height()<=0)return false;
        float x=Math.max(0,Math.min(1,(e.getX()-image.left)/image.width())),y=Math.max(0,Math.min(1,(e.getY()-image.top)/image.height()));
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:startX=x;startY=y;dragging=true;getParent().requestDisallowInterceptTouchEvent(true);return true;
            case MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP:
                if(!dragging)return false;selection.set(Math.min(startX,x),Math.min(startY,y),Math.max(startX,x),Math.max(startY,y));
                if(e.getActionMasked()==MotionEvent.ACTION_UP){dragging=false;getParent().requestDisallowInterceptTouchEvent(false);if(selection.width()<0.01f||selection.height()<0.01f)selection.set(0,0,1,1);performClick();}
                invalidate();return true;
            case MotionEvent.ACTION_CANCEL:dragging=false;getParent().requestDisallowInterceptTouchEvent(false);return true;
            default:return false;
        }
    }
    @Override public boolean performClick(){super.performClick();return true;}
    void reset(){selection.set(0,0,1,1);invalidate();}
    void recognize(LocalPaddlePort.Callback callback){
        if(uri==null){callback.result(false,"请先选择图片");return;}
        LocalPaddlePort.recognizeRegion(getContext(),uri,selection.left,selection.top,selection.right,selection.bottom,callback);
    }
    @Override public void close(){closed=true;generation++;io.shutdownNow();if(preview!=null){preview.recycle();preview=null;}uri=null;}
}
