package cn.quicknotice.reader;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public final class ScheduleActivity extends LanguageActivity {
    private static final String XLSX="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final String XLS="application/vnd.ms-excel";
    private static final String DOCX="application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private static final int GREEN=0xff145d56,INK=0xff162f2d,PAPER=0xfff5f7f3;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final LinkedHashMap<Uri,String> files=new LinkedHashMap<>();
    private EditText input;
    private LinearLayout column,output;
    private TextView status;
    private Button query,append;
    private boolean busy;
    private TextExport exporter;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        exporter=new TextExport(this,worker,state,getString(R.string.schedule_saved));
        getWindow().setStatusBarColor(PAPER);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(PAPER);
        column=stack();column.setPadding(dp(20),dp(24),dp(20),dp(24));scroll.addView(column);setContentView(scroll);
        label(column,getString(R.string.schedules),29,true);
        status=label(column,"",14,false);
        append=button(column,getString(R.string.add_files),false,this::pick);
        input=new EditText(this);input.setSingleLine();input.setHint(getString(R.string.query_hint));input.setTextSize(17);
        if(android.os.Build.VERSION.SDK_INT>=26)input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        column.addView(input);
        query=button(column,getString(R.string.query),true,this::lookup);
        output=stack();column.addView(output);
        if(state!=null){
            ArrayList<Uri> saved=state.getParcelableArrayList("files");
            if(saved!=null)for(Uri u:saved)include(u);
            input.setText(state.getString("name",""));
        }else receive(getIntent());
        refreshFiles();
    }
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);exporter.saveState(b);b.putParcelableArrayList("files",new ArrayList<>(files.keySet()));b.putString("name",input.getText().toString());
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout stack(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private TextView label(LinearLayout l,String s,int size,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(INK);t.setPadding(0,dp(6),0,dp(5));
        if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);l.addView(t);return t;
    }
    private GradientDrawable background(int color){GradientDrawable g=new GradientDrawable();g.setCornerRadius(dp(12));g.setColor(color);return g;}
    private Button button(LinearLayout l,String s,boolean primary,Runnable action){
        Button b=new Button(this);b.setText(s);b.setTextColor(primary?-1:GREEN);b.setBackground(background(primary?GREEN:0xffe4f2ed));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(8);l.addView(b,lp);b.setOnClickListener(v->action.run());return b;
    }
    private void include(Uri u){
        if(u==null || !"content".equals(u.getScheme()) || files.containsKey(u))return;
        String display=u.getLastPathSegment();
        try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null && c.moveToFirst() && !c.isNull(0))display=c.getString(0);
        }catch(RuntimeException ignored){}
        files.put(u,display==null?getString(R.string.office):display);
    }
    private void receive(Intent i){
        if(Intent.ACTION_SEND_MULTIPLE.equals(i.getAction())){
            ArrayList<Uri> uris=i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if(uris!=null)for(Uri u:uris)include(u);
        }else if(Intent.ACTION_SEND.equals(i.getAction()))include(i.getParcelableExtra(Intent.EXTRA_STREAM));
        if(i.getClipData()!=null)for(int n=0;n<i.getClipData().getItemCount();n++)include(i.getClipData().getItemAt(n).getUri());
        include(i.getData());
    }
    private void refreshFiles(){status.setText(files.isEmpty()?getString(R.string.arrangement_formats):PersonalSchedule.join("\n",files.values().toArray(new String[0])));}
    private void pick(){
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{XLS,XLSX,DOCX,"image/*"});
        startActivityForResult(i,1);
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(req==TextExport.REQUEST){exporter.result(result,data);return;}
        if(req==1 && result==RESULT_OK && data!=null){receive(data);output.removeAllViews();refreshFiles();}
    }
    private void working(boolean on){busy=on;query.setEnabled(!on);append.setEnabled(!on);input.setEnabled(!on);}
    private void lookup(){
        String name=input.getText().toString().trim();
        if(name.isEmpty()){input.setError(getString(R.string.query_error));return;}
        if(files.isEmpty()){pick();return;}
        if(busy)return;
        Map<Uri,String> pictures=new LinkedHashMap<>(),office=new LinkedHashMap<>();
        for(Map.Entry<Uri,String> file:files.entrySet()){
            String type=null;
            try{type=getContentResolver().getType(file.getKey());}catch(RuntimeException ignored){}
            boolean image=(type!=null && type.startsWith("image/")) ||
                    file.getValue().toLowerCase(Locale.ROOT).matches(".*\\.(png|jpe?g|webp|bmp|heic|heif|gif)$");
            (image?pictures:office).put(file.getKey(),file.getValue());
        }
        if(!pictures.isEmpty()){
            if(office.isEmpty())lookupPictures(name,pictures);
            else new AlertDialog.Builder(this).setTitle(R.string.arrangement_source)
                    .setItems(new String[]{getString(R.string.arrangement_images),getString(R.string.office)},
                        (dialog,index)->{if(index==0)lookupPictures(name,pictures);else lookupOffice(name,office);})
                    .show();
            return;
        }
        lookupOffice(name,office);
    }
    private void lookupOffice(String name,Map<Uri,String> office){
        output.removeAllViews();working(true);label(output,getString(R.string.checking),15,false);
        worker.submit(()->{
            try{
                List<OfficeTables> books=new ArrayList<>();
                for(Map.Entry<Uri,String> f:office.entrySet())books.add(read(f.getKey(),f.getValue()));
                List<PersonalSchedule.Person> choices=PersonalSchedule.candidates(books,name);
                if(!choices.isEmpty())ui(()->choose(books,choices));
                else {
                    ArrangementLookup lookup=new ArrangementLookup(books);
                    boolean byClass=ArrangementLookup.classQuery(name);
                    List<String> classes=byClass?lookup.classes(name,true):Collections.emptyList();
                    if(classes.size()>1)ui(()->chooseClass(lookup,classes));
                    else {
                        String term=classes.isEmpty()?name:classes.get(0);
                        List<ArrangementLookup.Hit> hits=lookup.search(term,byClass);
                        List<ArrangementLookup.Reminder> reminders=lookup.reminders(hits);
                        ui(()->renderMatches(term,byClass,hits,reminders));
                    }
                }
            }catch(Exception | OutOfMemoryError e){failure(e);}
        });
    }
    private OfficeTables read(Uri uri,String name)throws Exception{
        File tmp=File.createTempFile("schedule-",".office",getCacheDir());
        try{
            snapshot(uri,tmp);
            return new OfficeTables(tmp,name);
        }catch(Exception e){throw new IOException(name+getString(R.string.office_error),e);}
        finally{tmp.delete();}
    }
    private void snapshot(Uri uri,File tmp)throws IOException{
        try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(tmp)){
            if(in==null)throw new IOException(getString(R.string.bad_file));
            byte[] buf=new byte[32768];int n;long total=0;
            while((n=in.read(buf))!=-1){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if((total+=n)>100L*1024*1024)throw new IOException(getString(R.string.large_file));
                out.write(buf,0,n);
            }
        }
    }
    private void lookupPictures(String name,Map<Uri,String> pictures){
        String group=ScheduleImage.groupKey(name);
        if(group.isEmpty()){input.setError(getString(R.string.image_group_query));return;}
        output.removeAllViews();working(true);label(output,getString(R.string.ocr_progress),15,false);
        worker.submit(()->{
            List<PictureResult> results=new ArrayList<>();
            for(Map.Entry<Uri,String> source:pictures.entrySet()){
                if(Thread.currentThread().isInterrupted())return;
                PictureResult result=new PictureResult(source.getValue());
                results.add(result);
                try{
                    File tmp=File.createTempFile("schedule-",".image",getCacheDir());
                    try{
                        snapshot(source.getKey(),tmp);
                        Bitmap bitmap=ScheduleImage.preview(tmp);
                        try{
                            result.rows=ScheduleImage.read(this,bitmap,group);
                            for(ScheduleImage.Row row:result.rows.matches)result.crops.put(row.number,clipRow(bitmap,row.bounds));
                            for(ScheduleImage.Row row:result.rows.unreadable.values())
                                result.crops.put(row.number,clipRow(bitmap,row.bounds));
                        }finally{bitmap.recycle();}
                    }finally{tmp.delete();}
                }catch(Exception | OutOfMemoryError e){result.rows=null;}
            }
            ui(()->renderPictures(group,results));
        });
    }
    private static final class PictureResult{
        final String name;
        final Map<Integer,byte[]> crops=new LinkedHashMap<>();
        ScheduleImage rows;
        PictureResult(String name){this.name=name;}
    }
    private static byte[] clipRow(Bitmap image,Rect bounds){
        int top=Math.max(0,bounds.top-2), bottom=Math.min(image.getHeight(),bounds.bottom+2);
        Bitmap crop=Bitmap.createBitmap(image,bounds.left,top,bounds.width(),bottom-top);
        try{
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            crop.compress(Bitmap.CompressFormat.PNG,100,bytes);
            return bytes.toByteArray();
        }finally{if(crop!=image)crop.recycle();}
    }
    private void renderPictures(String group,List<PictureResult> pictures){
        output.removeAllViews();working(false);
        String title=getString(R.string.image_schedule_title,group);
        label(output,title,19,true);
        List<String> warnings=new ArrayList<>();
        List<Runnable> reviewButtons=new ArrayList<>();
        label(output,getString(R.string.image_review),14,false);
        int count=0,pending=0,scanned=0;
        for(PictureResult picture:pictures){
            if(picture.rows==null || !picture.rows.gridRecognized){
                String warning=getString(R.string.image_grid_unknown,picture.name);
                warnings.add(warning);
                label(output,warning,15,true);
                continue;
            }
            count+=picture.rows.matches.size();
            scanned+=picture.rows.rowCount;
            pending+=picture.rows.unreadable.size();
            if(!picture.rows.unreadable.isEmpty()){
                List<Integer> rows=new ArrayList<>(picture.rows.unreadable.keySet());
                Collections.sort(rows);
                String[] choices=new String[rows.size()];
                warnings.add(picture.name);
                for(int i=0;i<choices.length;i++){
                    choices[i]=reviewText(picture.rows.unreadable.get(rows.get(i)),picture.rows);
                    warnings.add(choices[i]);
                }
                String buttonLabel=getString(R.string.image_review_rows_button,picture.name,rows.size());
                reviewButtons.add(()->button(output,buttonLabel,false,()->new AlertDialog.Builder(this).setTitle(R.string.check_source)
                        .setItems(choices,(dialog,index)->showImageRow(choices[index],picture.crops.get(rows.get(index))))
                        .show()));
            }
        }
        String coverage=getString(R.string.image_coverage,scanned,count,pending);
        label(output,coverage,14,false);
        if(count==0)label(output,getString(R.string.image_no_match),16,false);
        if(count>0 || !warnings.isEmpty())
            resultActions(getString(R.string.copy_results),title,pictureText(title,coverage,pictures,warnings));
        for(PictureResult picture:pictures)if(picture.rows!=null)for(ScheduleImage.Row row:picture.rows.matches){
            String source=getString(R.string.image_row,picture.name,row.number);
            LinearLayout card=resultCard();
            label(card,row.date+" · "+row.week+" · "+row.day,17,true);
            label(card,row.period+" · "+row.group,16,false);
            label(card,source,13,false);
            card.setOnClickListener(v->showImageRow(source,picture.crops.get(row.number)));
        }
        for(Runnable show:reviewButtons)show.run();
    }
    private String reviewText(ScheduleImage.Row row,ScheduleImage image){
        String[] data={row.date,row.week,row.day,row.period,row.group};
        int[] names={R.string.image_field_date,R.string.image_field_week,R.string.image_field_day,
                R.string.image_field_period,R.string.image_field_group};
        List<String> known=new ArrayList<>(), missing=new ArrayList<>();
        for(int i=0;i<data.length;i++){
            if(data[i].isEmpty())missing.add(getString(names[i]));
            else known.add(i==3?row.periodLabel():data[i]);
        }
        if(image.openBottom && row.number==image.rowCount)missing.add(getString(R.string.image_open_bottom));
        String details=android.text.TextUtils.join(" · ",known);
        if(!details.isEmpty())details+=" · ";
        return getString(R.string.image_review_line,row.number,details,
                android.text.TextUtils.join(getString(R.string.image_period_separator),missing));
    }
    private String pictureText(String title,String coverage,List<PictureResult> pictures,List<String> warnings){
        List<ScheduleImage.Row> rows=new ArrayList<>();
        for(PictureResult picture:pictures)if(picture.rows!=null)rows.addAll(picture.rows.matches);
        Collections.sort(rows,Comparator.comparingInt(ScheduleImage::dateOrder)
                .thenComparing(row->row.week).thenComparing(row->row.day)
                .thenComparingInt(ScheduleImage::periodOrder));
        Map<String,Set<String>> dates=new LinkedHashMap<>();
        for(ScheduleImage.Row row:rows)dates.computeIfAbsent(row.dateLine(),date->new LinkedHashSet<>()).add(row.periodLabel());

        StringBuilder value=new StringBuilder(title).append('\n').append(coverage).append('\n');
        for(Map.Entry<String,Set<String>> date:dates.entrySet())
            value.append('\n').append(date.getKey()).append('\n')
                    .append(PersonalSchedule.join(getString(R.string.image_period_separator),date.getValue().toArray(new String[0]))).append('\n');
        if(!rows.isEmpty())value.append('\n').append(getString(R.string.image_source_heading)).append('\n');
        for(PictureResult picture:pictures)if(picture.rows!=null && !picture.rows.matches.isEmpty()){
            List<String> numbers=new ArrayList<>();
            for(ScheduleImage.Row row:picture.rows.matches)numbers.add(Integer.toString(row.number));
            value.append(getString(R.string.image_source_rows,picture.name,android.text.TextUtils.join(", ",numbers))).append('\n');
        }
        if(!warnings.isEmpty()){
            value.append('\n').append(getString(R.string.image_review_heading)).append('\n');
            for(String warning:warnings)value.append(warning).append('\n');
        }
        return value.toString();
    }
    private void showImageRow(String source,byte[] crop){
        ImageView image=new ImageView(this);
        image.setAdjustViewBounds(true);
        image.setImageBitmap(BitmapFactory.decodeByteArray(crop,0,crop.length));
        HorizontalScrollView panel=new HorizontalScrollView(this);
        panel.addView(image,new android.view.ViewGroup.LayoutParams(dp(800),-2));
        new AlertDialog.Builder(this).setTitle(source).setView(panel)
                .setPositiveButton(R.string.close,null).show();
    }
    private void ui(Runnable r){runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())r.run();});}
    private void failure(Throwable e){ui(()->{working(false);output.removeAllViews();label(output,e instanceof IOException?e.getMessage():getString(R.string.batch_error),16,false);});}
    private void choose(List<OfficeTables> books,List<PersonalSchedule.Person> choices){
        output.removeAllViews();
        if(choices.size()==1){show(books,choices.get(0));return;}
        String[] names=new String[choices.size()];
        for(int n=0;n<names.length;n++){PersonalSchedule.Person p=choices.get(n);names[n]=p.description()+"\n"+p.source;}
        new AlertDialog.Builder(this).setTitle(getString(R.string.pick_name)).setItems(names,(dialog,n)->show(books,choices.get(n)))
                .setNegativeButton(getString(R.string.cancel),(d,w)->working(false)).setOnCancelListener(d->working(false)).show();
    }
    private void show(List<OfficeTables> books,PersonalSchedule.Person p){
        worker.submit(()->{
            try{PersonalSchedule result=new PersonalSchedule(books,p);result.run();ui(()->render(result));}
            catch(Exception | OutOfMemoryError e){failure(e);}
        });
    }
    private void evidence(String s){new AlertDialog.Builder(this).setTitle(getString(R.string.evidence)).setMessage(s).setPositiveButton(getString(R.string.close),null).show();}
    private void chooseClass(ArrangementLookup lookup,List<String> classes){
        output.removeAllViews();
        new AlertDialog.Builder(this).setTitle(getString(R.string.pick_class))
                .setItems(classes.toArray(new String[0]),(dialog,i)->worker.submit(()->{
                    try {
                        String name=classes.get(i);
                        List<ArrangementLookup.Hit> hits=lookup.search(name,true);
                        List<ArrangementLookup.Reminder> reminders=lookup.reminders(hits);
                        ui(()->renderMatches(name,true,hits,reminders));
                    }catch(Exception | OutOfMemoryError e){failure(e);}
                }))
                .setNegativeButton(getString(R.string.cancel),(d,w)->working(false))
                .setOnCancelListener(d->working(false)).show();
    }
    private void renderMatches(String term,boolean byClass,List<ArrangementLookup.Hit> hits,List<ArrangementLookup.Reminder> reminders){
        output.removeAllViews();working(false);
        if(hits.isEmpty()){label(output,byClass?getString(R.string.no_class):getString(R.string.no_key),16,false);return;}
        boolean exams=true;
        for(ArrangementLookup.Hit hit:hits)if(!hit.exam){exams=false;break;}
        String title=byClass?term+(exams?" · 班级相关考试":" · 班级相关安排"):"关键词 · "+term;
        label(output,getString(byClass?(exams?R.string.class_exams:R.string.class_schedule):R.string.keyword_heading,term),19,true);
        label(output,hits.size()+getString(R.string.results_count),14,false);
        StringBuilder value=new StringBuilder(title);
        for(ArrangementLookup.Hit hit:hits)value.append("\n\n").append(hit.title).append("\n").append(hit.text);
        for(ArrangementLookup.Reminder reminder:reminders)value.append("\n\n").append(reminder.text);
        resultActions(getString(R.string.copy_results),title,value.toString());
        for(ArrangementLookup.Reminder reminder:reminders)
            label(output,reminder.text,15,false).setOnClickListener(v->evidence(reminder.source));
        addMatches(hits,0);
    }
    private void resultActions(String copyLabel,String title,String value){
        LinearLayout row=new LinearLayout(this);
        output.addView(row);
        Button copy=button(row,copyLabel,true,()->{
            ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText(title,value));
            Toast.makeText(this,getString(R.string.results_copied),Toast.LENGTH_SHORT).show();
        });
        Button save=button(row,getString(R.string.save_txt),false,()->{});
        save.setOnClickListener(v->exporter.save(save,TextExport.exportName(title,""),value));
        LinearLayout.LayoutParams first=new LinearLayout.LayoutParams(0,-2,1);
        first.topMargin=dp(8);
        copy.setLayoutParams(first);
        LinearLayout.LayoutParams second=new LinearLayout.LayoutParams(first);
        second.weight=1;
        second.leftMargin=dp(8);
        save.setLayoutParams(second);
    }
    private void addMatches(List<ArrangementLookup.Hit> hits,int start){
        int end=Math.min(start+24,hits.size());
        for(ArrangementLookup.Hit hit:hits.subList(start,end)){
            LinearLayout card=resultCard();
            label(card,hit.title,17,true);label(card,hit.text,16,false);
            card.setOnClickListener(v->evidence(hit.source));
        }
        if(end<hits.size()){
            Button more=button(output,getString(R.string.more_results),false,()->{});
            more.setOnClickListener(v->{output.removeView(more);addMatches(hits,end);});
        }
    }
    private LinearLayout resultCard(){
        LinearLayout card=stack();
        card.setBackground(background(-1));card.setPadding(dp(14),dp(6),dp(14),dp(8));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(8);output.addView(card,lp);
        return card;
    }
    private void render(PersonalSchedule s){
        output.removeAllViews();working(false);
        label(output,s.person.description(),19,true).setOnClickListener(v->evidence(PersonalSchedule.plainNotes(s.identitySources)));
        if(s.days.isEmpty()){label(output,getString(R.string.no_dates),16,false);return;}
        if(!s.hours.values.isEmpty())label(output,getString(R.string.class_time)+s.hours.show(),16,false).setOnClickListener(v->evidence(PersonalSchedule.plainNotes(s.hoursSources)));
        label(output,s.days.size()+getString(R.string.days),14,false);
        resultActions(getString(R.string.copy_schedule),s.person.name+"的个人日程",s.plain());
        for(PersonalSchedule.Day d:s.days.values()){
            LinearLayout card=resultCard();
            label(card,d.date,17,true);label(card,d.body(),16,false);
            card.setOnClickListener(v->evidence(PersonalSchedule.plainNotes(d.sources)));
        }
        for(String note:s.notes){
            TextView t=label(output,note,15,false);
            if(s.noteSources.containsKey(note))t.setOnClickListener(v->evidence(s.noteSources.get(note)));
        }
    }
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}
}
