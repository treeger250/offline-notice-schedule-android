package cn.quicknotice.reader;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.Toast;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executor;

final class TextExport {
    static final int REQUEST=11;
    private final Activity activity;
    private final Executor worker;
    private final String successMessage;
    private File pendingExport;

    TextExport(Activity activity,Executor worker,Bundle state,String successMessage){
        this.activity=activity;
        this.worker=worker;
        this.successMessage=successMessage;
        if(state!=null && state.containsKey("exportFile"))
            pendingExport=new File(activity.getCacheDir(),state.getString("exportFile"));
    }
    void saveState(Bundle state){
        if(pendingExport!=null)state.putString("exportFile",pendingExport.getName());
    }
    void result(int result,Intent data){
        File snapshot=pendingExport;
        pendingExport=null;
        if(result!=Activity.RESULT_OK){
            if(snapshot!=null)snapshot.delete();
            return;
        }
        Uri target=data==null?null:data.getData();
        if(snapshot==null || target==null || !"content".equals(target.getScheme())){
            if(snapshot!=null)snapshot.delete();
            message(activity.getString(R.string.save_error));
            return;
        }
        worker.execute(()->writeExport(snapshot,target));
    }
    private void message(String text){
        new AlertDialog.Builder(activity).setMessage(text).setPositiveButton(activity.getString(R.string.ok),null).show();
    }
    static String exportName(String title,String filename){
        String base=title.trim();
        if(base.matches("(?:通告要点|(?:关于)?(?:通知|通告|公告|安排|提醒|须知)|通告摘要)?")){
            base=filename.replaceFirst("\\.[^.]+$","").trim();
        }
        base=base.replaceAll("[\\p{Cntrl}\\\\/:*?\"<>|]","_").replaceFirst("[. ]+$","");
        if(base.isEmpty())base="通告摘要";
        while(base.getBytes(StandardCharsets.UTF_8).length>251)
            base=base.substring(0,base.offsetByCodePoints(base.length(),-1));
        return base+".txt";
    }

    void save(Button save,String filename,String text){
        if(pendingExport!=null)return;
        save.setEnabled(false);
        worker.execute(()->{
            File snapshot=null;
            try{
                snapshot=File.createTempFile("summary-", ".txt",activity.getCacheDir());
                try(OutputStream out=new FileOutputStream(snapshot)){
                    out.write(text.getBytes(StandardCharsets.UTF_8));
                }
                File ready=snapshot;
                activity.runOnUiThread(()->{
                    save.setEnabled(true);
                    if(activity.isDestroyed() || activity.isFinishing() || !save.isAttachedToWindow()){ready.delete();return;}
                    pendingExport=ready;
                    Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                            .setType("text/plain").putExtra(Intent.EXTRA_TITLE,filename);
                    try{activity.startActivityForResult(intent,REQUEST);}
                    catch(RuntimeException unavailable){pendingExport=null;ready.delete();message(activity.getString(R.string.picker_error));}
                });
            }catch(IOException | SecurityException failure){
                if(snapshot!=null)snapshot.delete();
                activity.runOnUiThread(()->{save.setEnabled(true);if(!activity.isDestroyed() && save.isAttachedToWindow())message(activity.getString(R.string.txt_error));});
            }
        });
    }
    private void writeExport(File snapshot,Uri target){
        boolean written=false;
        try(InputStream in=new FileInputStream(snapshot);
            OutputStream out=activity.getContentResolver().openOutputStream(target,"wt")){
            if(out==null)throw new IOException("No output stream");
            byte[] bytes=new byte[8192];
            for(int count;(count=in.read(bytes))!=-1;)out.write(bytes,0,count);
            written=true;
        }catch(IOException | RuntimeException failure){written=false;}
        finally{snapshot.delete();}
        final boolean success=written;
        activity.runOnUiThread(()->{
            if(activity.isFinishing() || activity.isDestroyed())return;
            if(success)Toast.makeText(activity,successMessage,Toast.LENGTH_SHORT).show();
            else message(activity.getString(R.string.write_error));
        });
    }
}
