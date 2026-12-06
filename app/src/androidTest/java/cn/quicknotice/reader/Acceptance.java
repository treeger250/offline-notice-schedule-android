package cn.quicknotice.reader;

import android.app.Activity;
import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import java.io.InputStream;
import java.util.Collections;

/** Public smoke test using fictional fixtures only. */
public final class Acceptance extends Instrumentation {
    @Override public void onCreate(Bundle arguments){
        super.onCreate(arguments);
        start();
    }

    @Override public void onStart(){
        Bundle status=new Bundle();
        boolean notice=runTest("fictionalNotice",1,this::verifyNotice);
        boolean timetable=runTest("fictionalTimetable",2,this::verifyTimetable);
        status.putString("stream",notice && timetable?"\nOK (2 tests)\n":"\nFAILURES!!!\n");
        finish(Activity.RESULT_OK,status);
    }

    private interface Check {void run()throws Exception;}

    private boolean runTest(String name,int index,Check check){
        Bundle status=new Bundle();
        status.putString("id","NoticeReader");
        status.putInt("numtests",2);
        status.putInt("current",index);
        status.putString("class",getClass().getName());
        status.putString("test",name);
        sendStatus(1,new Bundle(status));
        try{
            check.run();
            sendStatus(0,status);
            return true;
        }catch(Throwable failure){
            status.putString("stack",android.util.Log.getStackTraceString(failure));
            sendStatus(-2,status);
            return false;
        }
    }

    private void verifyNotice(){
        String text="天穹资料馆设备交接通知\n值班员须在周三15:00前提交投影设备清单。\n已在线提交的值班员无需交纸质清单。";
        String summary=Summary.extract(Collections.singletonList(new Summary.Page(1,text,false,""))).plainText();
        if(!summary.contains("周三15:00") || !summary.contains("无需交纸质清单"))
            throw new AssertionError("The notice deadline or exemption is missing: "+summary);
    }

    private void verifyTimetable()throws Exception{
        try(InputStream file=getContext().getAssets().open("demo-timetable.png")){
            Bitmap bitmap=BitmapFactory.decodeStream(file);
            if(bitmap==null)throw new AssertionError("Unable to decode demo timetable");
            try{
                ScheduleImage result=ScheduleImage.read(getTargetContext(),bitmap,ScheduleImage.groupKey("27星图2班1组"));
                if(!result.gridRecognized || result.rowCount!=3 || result.matches.size()!=2 || !result.unreadable.isEmpty())
                    throw new AssertionError("Unexpected timetable readings: "+result.rowCount+" rows, "
                            +result.matches.size()+" matches, "+result.unreadable.size()+" pending");
                checkRow(result.matches.get(0),1,"4月6日","星期二","第5周","2–3节");
                checkRow(result.matches.get(1),3,"4月8日","星期四","第5周","7节");
            }finally{bitmap.recycle();}
        }
    }

    private static void checkRow(ScheduleImage.Row row,int position,String date,String day,String week,String period){
        if(row.number!=position || !date.equals(row.date) || !day.equals(row.day)
                || !week.equals(row.week) || !period.equals(row.period) || !"27星图2班1组".equals(row.group))
            throw new AssertionError("Unexpected match at row "+row.number+": "+row.dateLine()+" / "+row.period);
    }
}
