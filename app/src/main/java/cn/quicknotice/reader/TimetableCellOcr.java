package cn.quicknotice.reader;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.FloatBuffer;
import java.util.Collections;

/** PP-OCRv4 reads a single text line. Cell bounds come from the timetable grid. */
final class TimetableCellOcr implements AutoCloseable {
    private static final int HEIGHT=48, MIN_WIDTH=320;
    private static final int MAX_WIDTH=1024;
    private final OrtEnvironment runtime=OrtEnvironment.getEnvironment();
    private final OrtSession session;
    private final String[] symbols;
    private final String input;

    TimetableCellOcr(Context context)throws IOException,OrtException{
        try(InputStream source=context.getAssets().open("timetable/ch_PP-OCRv4_rec_infer.onnx");
            ByteArrayOutputStream buffer=new ByteArrayOutputStream();
            OrtSession.SessionOptions options=new OrtSession.SessionOptions()){
            byte[] chunk=new byte[65536];
            int n;
            while((n=source.read(chunk))!=-1)buffer.write(chunk,0,n);
            options.setIntraOpNumThreads(2);
            options.setInterOpNumThreads(1);
            session=runtime.createSession(buffer.toByteArray(),options);
        }
        try{
            symbols=session.getMetadata().getCustomMetadataValue("character")
                    .orElseThrow(()->new IllegalStateException("Missing PP-OCR character table")).split("\\R");
            input=session.getInputNames().iterator().next();
        }catch(OrtException | RuntimeException error){
            session.close();
            throw error;
        }
    }

    String read(Bitmap bitmap,Rect cell,boolean gray)throws OrtException,IOException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
        int width=cell.width(),height=cell.height();
        int[] pixels=new int[width*height];
        bitmap.getPixels(pixels,0,width,cell.left,cell.top,width,height);
        // Remove horizontal margins only. Keep the vertical image of every glyph.
        int left=width,right=-1;
        for(int y=0;y<height;y++)for(int x=0;x<width;x++){
            int rgb=pixels[y*width+x];
            if(Math.max(Color.red(rgb),Color.green(rgb))<150){
                left=Math.min(left,x);right=Math.max(right,x);
            }
        }
        if(right<left)return "";
        left=Math.max(0,left-4);
        right=Math.min(width,right+5);
        int textWidth=(int)Math.ceil((right-left)*HEIGHT/(double)height);
        if(textWidth>MAX_WIDTH)return "";
        int paddedWidth=Math.max(MIN_WIDTH,textWidth);
        Bitmap crop=Bitmap.createBitmap(bitmap,cell.left+left,cell.top,right-left,height);
        Bitmap scaled=crop;
        float[] data=new float[3*HEIGHT*paddedWidth];
        try{
            scaled=Bitmap.createScaledBitmap(crop,textWidth,HEIGHT,true);
            int[] resized=new int[textWidth*HEIGHT];
            scaled.getPixels(resized,0,textWidth,0,0,textWidth,HEIGHT);
            int plane=paddedWidth*HEIGHT;
            for(int y=0;y<HEIGHT;y++)for(int x=0;x<textWidth;x++){
                int rgb=resized[y*textWidth+x],position=y*paddedWidth+x;
                int red=Color.red(rgb);
                data[position]=normalize(gray?red:Color.blue(rgb));
                data[plane+position]=normalize(gray?red:Color.green(rgb));
                data[2*plane+position]=normalize(red);
            }
        }finally{
            if(scaled!=crop)scaled.recycle();
            if(crop!=bitmap)crop.recycle();
        }
        try(OnnxTensor tensor=OnnxTensor.createTensor(runtime,FloatBuffer.wrap(data),new long[]{1,3,HEIGHT,paddedWidth});
            OrtSession.Result prediction=session.run(Collections.singletonMap(input,tensor))){
            return decode(((float[][][])prediction.get(0).getValue())[0]);
        }
    }

    private static float normalize(int channel){return channel/127.5f-1f;}

    private String decode(float[][] scores){
        StringBuilder text=new StringBuilder();
        int previous=0,count=0;
        float total=0;
        for(float[] step:scores){
            int best=0;
            for(int c=1;c<step.length;c++)if(step[c]>step[best])best=c;
            if(best!=0 && best!=previous){
                if(best>symbols.length+1)return "";
                text.append(best==symbols.length+1?" ":symbols[best-1]);
                total+=step[best];
                count++;
            }
            previous=best;
        }
        return count>0 && total/count>=.88f?text.toString():"";
    }

    @Override public void close()throws OrtException{session.close();}
}
