package cn.quicknotice.reader;

import android.app.*;
import android.os.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

public final class ReaderActivity extends LanguageActivity {
    private static final int INK=0xff162f2d, GREEN=0xff145d56, SOFT=0xffe4f2ed,
            MUTED=0xff516965, PAPER=0xfff5f7f3, WHITE=0xffffffff, AMBER=0xff845412;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private LinearLayout column;
    private ScrollView scroll;
    private TextView status;
    private Documents active;
    private Future<?> job;
    private int generation;
    private boolean busy, finding;
    private String name="";
    private static final int PICK=10;
    private TextExport exporter;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        exporter=new TextExport(this,worker,state,getString(R.string.saved));
        getWindow().setStatusBarColor(PAPER); getWindow().setNavigationBarColor(GREEN);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        home();
        if (Intent.ACTION_SEND.equals(getIntent().getAction())) receive(getIntent());
    }
    private int dp(float n) { return (int)(getResources().getDisplayMetrics().density*n+.5f); }
    private GradientDrawable bg(int color,int radius) {
        GradientDrawable g=new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(radius)); return g;
    }
    private void screen() {
        scroll=new ScrollView(this); scroll.setFillViewport(true); scroll.setBackgroundColor(PAPER);
        column=new LinearLayout(this); column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(20),dp(26),dp(20),dp(28)); scroll.addView(column); setContentView(scroll);
    }
    private TextView text(LinearLayout parent,String value,int size,int color,boolean bold,int gap) {
        TextView t=new TextView(this); t.setText(value); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);
        t.setLineSpacing(dp(2),1);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2); lp.topMargin=dp(gap);
        parent.addView(t,lp); return t;
    }
    private Button button(LinearLayout parent,String value,boolean primary,Runnable action,int gap) {
        Button b=new Button(this); b.setText(value); b.setAllCaps(false); b.setTextSize(16);
        b.setTextColor(primary?WHITE:GREEN); b.setBackground(bg(primary?GREEN:SOFT,12));
        b.setPadding(dp(12),dp(10),dp(12),dp(10)); b.setMinHeight(dp(50));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2); lp.topMargin=dp(gap);
        parent.addView(b,lp); b.setOnClickListener(v->action.run()); return b;
    }
    private LinearLayout card(LinearLayout parent,int color) {
        LinearLayout c=new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(bg(color,16)); c.setPadding(dp(16),dp(14),dp(16),dp(14));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2); lp.topMargin=dp(10); parent.addView(c,lp);
        return c;
    }
    private void home() {
        screen(); busy=false;
        ImageView mark=new ImageView(this); mark.setImageResource(R.drawable.app_icon);
        column.addView(mark,new LinearLayout.LayoutParams(dp(48),dp(48)));
        text(column,getString(R.string.app_name),34,INK,true,20);
        text(column,getString(R.string.intro),16,MUTED,false,8);
        button(column,getString(R.string.paste),true,this::paste,32);
        button(column,getString(R.string.choose),false,this::pick,12);
        button(column,getString(R.string.schedules),false,()->startActivity(new Intent(this,ScheduleActivity.class)),12);
        text(column,getString(R.string.formats),14,MUTED,false,18);
        button(column,getString(R.string.language),false,this::chooseLanguage,12);
    }
    private void paste() {
        ClipboardManager cb=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
        ClipData clip=cb.getPrimaryClip();
        CharSequence s=clip!=null && clip.getItemCount()>0?clip.getItemAt(0).getText():null;
        if (s==null || s.toString().trim().isEmpty()) { message(getString(R.string.empty_clip)); return; }
        String body=s.toString();
        start(getString(R.string.clipboard),()->Documents.fromText(body));
    }
    private void pick() {
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
        i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/pdf","application/vnd.openxmlformats-officedocument.wordprocessingml.document","image/*","text/plain"});
        startActivityForResult(i,PICK);
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==TextExport.REQUEST){exporter.result(result,data);return;}
        if (request==PICK && result==RESULT_OK && data!=null && data.getData()!=null) open(data.getData(), "");
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        exporter.saveState(state);
    }

    private void receive(Intent i) {
        try {
            Uri uri=i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri==null && i.getClipData()!=null && i.getClipData().getItemCount()>0)
                uri=i.getClipData().getItemAt(0).getUri();
            if (uri!=null) { open(uri,i.getType()); return; }
            CharSequence text=i.getCharSequenceExtra(Intent.EXTRA_TEXT);
            if (text!=null) { String body=text.toString(); start(getString(R.string.shared_text),()->Documents.fromText(body)); }
            else message(getString(R.string.nothing));
        } catch (RuntimeException e) { message(getString(R.string.share_error)); }
    }
    private void open(Uri uri,String fallbackMime) {
        if (!"content".equals(uri.getScheme())) {message(getString(R.string.system_file));return;}
        String filename=getString(R.string.shared_file);
        try (Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)) {
            if (c!=null && c.moveToFirst() && !c.isNull(0)) filename=c.getString(0);
        } catch (RuntimeException ignored) {}
        final String title=filename;
        final int next=generation+1;
        start(title,()->{
            String mime=getContentResolver().getType(uri);
            if (mime==null || mime.equals("application/octet-stream")) mime=fallbackMime;
            return Documents.read(this,uri,mime==null?"":mime,title,
                    m->runOnUiThread(()->{if (next==generation && busy) status.setText(interfaceText(m));}));
        });
    }
    private void start(String title,Callable<Documents> work) {
        clear(); final int token=generation; name=title; busy=true; screen();
        text(column,title,24,INK,true,0);
        status=text(column,getString(R.string.processing),16,MUTED,false,16);
        ProgressBar bar=new ProgressBar(this); column.addView(bar,new LinearLayout.LayoutParams(-1,dp(52)));
        button(column,getString(R.string.cancel),false,()->{clear();home();},16);
        job=worker.submit(()->{
            try {
                Documents d=work.call(); runOnUiThread(()->{
                    if (token!=generation || isDestroyed()) {d.close();return;}
                    active=d; busy=false; result();
                });
            } catch (Exception | OutOfMemoryError e) {
                android.util.Log.w("NoticeReader","Read failed: "+e.getClass().getSimpleName());
                runOnUiThread(()->{
                    if (token!=generation || isDestroyed()) return;
                    home();
                    String msg=e instanceof IOException && e.getMessage()!=null && e.getMessage().matches("(?s).*[\\u4e00-\\u9fff].*")
                            ? e.getMessage() : getString(R.string.read_error);
                    message(interfaceText(msg));
                });
            }
        });
    }
    private void result() {
        screen();
        text(column,name,14,MUTED,false,0);
        text(column,active.summary.title,28,INK,true,8);
        Timeline timeline=active.summary.timeline;
        text(column,timeline==null?active.summary.items.size()+getString(R.string.points):
                (timeline.year.isEmpty()?"":timeline.year+" · ")+timeline.stages.size()+getString(R.string.events),14,MUTED,false,6);
        for (Summary.Page p:active.pages) if (!p.warning.isEmpty()) {
            TextView warn=text(column,getString(R.string.page_prefix)+p.number+getString(R.string.page_warning)+interfaceText(p.warning),14,AMBER,true,12);
            warn.setOnClickListener(v->source(p,""));
        }
        if (active.summary.items.isEmpty() && timeline==null && active.summary.unassignedTimes.isEmpty()) text(column,getString(R.string.empty_actions),16,INK,false,14);
        if (active.summary.archiveBoundaryUnknown)
            text(column,getString(R.string.archive_boundary),14,AMBER,true,10).setOnClickListener(v->allPages(0));
        if(timeline!=null)for(Timeline.Stage stage:timeline.stages)showStage(stage,timeline.year);
        for (Summary.Item item:active.summary.items) showItem(column,item);
        if(!active.summary.unassignedTimes.isEmpty()){
            List<Timeline.Ref> evidence=new ArrayList<>();
            for(Summary.Item i:active.summary.unassignedTimes)evidence.add(new Timeline.Ref(i.page,i.quote()));
            button(column,getString(R.string.unassigned)+evidence.size()+getString(R.string.unassigned_times),false,()->showEvidence(evidence),8);
        }
        LinearLayout actions=new LinearLayout(this);
        column.addView(actions,new LinearLayout.LayoutParams(-1,-2));
        Button copy=button(actions,getString(R.string.copy),true,()->{
            ((ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(
                    ClipData.newPlainText("通告摘要",active.summary.plainText()));
            Toast.makeText(this,getString(R.string.copied),Toast.LENGTH_SHORT).show();
        },12);
        Button save=button(actions,getString(R.string.save_txt),false,()->{},12);
        save.setOnClickListener(v->exporter.save(save,TextExport.exportName(active.summary.title,
                active.file!=null && !name.equals(getString(R.string.shared_file))?name:""),active.summary.plainText()));
        LinearLayout.LayoutParams half=new LinearLayout.LayoutParams(0,-2,1);
        half.topMargin=dp(12);copy.setLayoutParams(half);
        LinearLayout.LayoutParams other=new LinearLayout.LayoutParams(half);
        other.weight=1;other.leftMargin=dp(8);save.setLayoutParams(other);
        if (!active.summary.moreItems.isEmpty()) {
            LinearLayout details=new LinearLayout(this);
            details.setOrientation(LinearLayout.VERTICAL);
            column.addView(details);
            moreItems(details,0);
        }
        if(timeline!=null){
            for(Timeline.Ref note:timeline.notes)button(column,note.noteLabel+getString(R.string.attachment),false,()->source(note.page,note.raw),8);
            if(!timeline.contacts.isEmpty())button(column,getString(R.string.contact),false,()->showEvidence(timeline.contacts),8);
        }
        button(column,getString(R.string.find_source),false,this::findOriginal,12);
        button(column,getString(R.string.full_text),false,()->allPages(0),8);
        button(column,getString(R.string.another),false,()->{clear();home();},10);
    }
    private void showStage(Timeline.Stage stage,String year){
        LinearLayout row=new LinearLayout(this);
        column.addView(row,new LinearLayout.LayoutParams(-1,-2));
        FrameLayout rail=new FrameLayout(this);
        row.addView(rail,new LinearLayout.LayoutParams(dp(20),-1));
        View line=new View(this);line.setBackgroundColor(0xff9bbfb5);
        rail.addView(line,new FrameLayout.LayoutParams(dp(2),-1,Gravity.CENTER_HORIZONTAL));
        View dot=new View(this);dot.setBackground(bg(GREEN,9));
        FrameLayout.LayoutParams pin=new FrameLayout.LayoutParams(dp(10),dp(10),Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        pin.topMargin=dp(27);rail.addView(dot,pin);
        LinearLayout c=card(row,WHITE);
        String time=stage.time(year);
        if(!time.isEmpty())text(c,time,16,GREEN,true,0);
        text(c,stage.name,20,INK,true,3);
        if(!stage.body().isEmpty())text(c,stage.body(),17,INK,false,5);
        if(stage.uncertain)text(c,getString(R.string.check_source),14,AMBER,true,5);
        c.setOnClickListener(v->showEvidence(stage.evidence));
        if(stage.checklist.isEmpty())return;
        String label=interfaceText(stage.checklistLabel)+" · "+stage.checklist.size()+getString(R.string.items);
        Button toggle=button(c,label,false,()->{},10);
        LinearLayout entries=new LinearLayout(this);entries.setOrientation(LinearLayout.VERTICAL);c.addView(entries);
        toggle.setOnClickListener(v->{
            if(entries.getChildCount()>0){entries.removeAllViews();toggle.setText(label);return;}
            for(List<Timeline.Ref> refs:stage.checklist){
                StringBuilder words=new StringBuilder();
                for(Timeline.Ref ref:refs)words.append(ref.raw);
                text(entries,words.toString(),16,INK,false,10).setOnClickListener(w->showEvidence(refs));
            }
            toggle.setText(getString(R.string.collapse)+interfaceText(stage.checklistLabel));
        });
    }
    private void showEvidence(List<Timeline.Ref> refs){
        java.util.LinkedHashMap<Summary.Page,StringBuilder> pages=new java.util.LinkedHashMap<>();
        for(Timeline.Ref ref:refs){
            StringBuilder buf=pages.get(ref.page);
            if(buf==null){buf=new StringBuilder();pages.put(ref.page,buf);}
            if(buf.length()>0)buf.append('\n');
            buf.append(ref.raw);
        }
        List<Summary.Page> sources=new ArrayList<>(pages.keySet());
        if(sources.size()==1){source(sources.get(0),pages.get(sources.get(0)).toString());return;}
        String[] captions=new String[sources.size()];
        for(int i=0;i<sources.size();i++)captions[i]=getString(R.string.page_prefix)+sources.get(i).number+getString(R.string.page_suffix);
        new AlertDialog.Builder(this).setTitle(getString(R.string.verify_item)).setItems(captions,(d,i)->source(sources.get(i),pages.get(sources.get(i)).toString())).show();
    }
    private static final class Quote {
        final Summary.Page page;
        final String line;
        Quote(Summary.Page page,String line){this.page=page;this.line=line;}
    }
    private void findOriginal(){
        finding=true;screen();
        text(column,getString(R.string.find_source),25,INK,true,0);
        EditText search=new EditText(this);
        search.setHint(getString(R.string.keyword));search.setSingleLine();
        if(Build.VERSION.SDK_INT>=26)search.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        column.addView(search);
        LinearLayout results=new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        Button find=button(column,getString(R.string.search),true,()->{},10);
        button(column,getString(R.string.back_summary),false,this::returnToSummary,8);
        column.addView(results);
        find.setOnClickListener(v->{
            String term=search.getText().toString().trim();
            if(term.isEmpty()){search.setError(getString(R.string.need_keyword));return;}
            find.setEnabled(false);
            ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(search.getWindowToken(),0);
            results.removeAllViews();
            text(results,getString(R.string.searching),15,MUTED,false,12);
            Documents doc=active;
            worker.submit(()->{
                List<Quote> quotes=new ArrayList<>();
                for(Summary.Page page:doc.pages)
                    for(String quote:TextLookup.quotes(page.text,term))quotes.add(new Quote(page,quote));
                runOnUiThread(()->{
                    if(isDestroyed()||doc!=active||!finding||!results.isAttachedToWindow())return;
                    find.setEnabled(true);
                    results.removeAllViews();
                    text(results,quotes.isEmpty()?getString(R.string.no_match):quotes.size()+getString(R.string.matches),15,MUTED,false,12);
                    addQuotes(results,quotes,0);
                });
            });
        });
    }
    private void addQuotes(LinearLayout results,List<Quote> quotes,int start){
        int end=Math.min(start+24,quotes.size());
        for(Quote quote:quotes.subList(start,end)){
            TextView item=text(results,getString(R.string.page_prefix)+quote.page.number+getString(R.string.page_suffix)+(quote.page.ocr?getString(R.string.ocr_hint):"")+
                    "\n"+quote.line,17,INK,false,12);
            item.setBackground(bg(WHITE,12));item.setPadding(dp(14),dp(12),dp(14),dp(12));
            item.setOnClickListener(v->source(quote.page,quote.line));
        }
        if(end<quotes.size()){
            Button more=button(results,getString(R.string.more_results),false,()->{},12);
            more.setOnClickListener(v->{results.removeView(more);addQuotes(results,quotes,end);});
        }
    }
    private void returnToSummary(){finding=false;result();}
    private void showItem(LinearLayout parent,Summary.Item item) {
        LinearLayout c=card(parent,WHITE);
        String label=item.earlier ? getString(R.string.old_msg) : interfaceText(item.label);
        if (item.review) label+=getString(R.string.review);
        if (active.kind.equals("pdf")) label+=getString(R.string.page_mark)+item.page.number+getString(R.string.page_suffix);
        text(c,label,13,item.review?AMBER:GREEN,true,0);
        text(c,item.line(),18,INK,false,5);
        c.setOnClickListener(v->source(item.page,item.quote()));
    }
    private void moreItems(LinearLayout details,int start) {
        List<Summary.Item> items=active.summary.moreItems;
        Button more=button(details,getString(R.string.more)+(items.size()-start)+getString(R.string.more_end),false,()->{},12);
        more.setOnClickListener(v->{
            details.removeView(more);
            int end=Math.min(start+24,items.size());
            for(int i=start;i<end;i++)showItem(details,items.get(i));
            if(end<items.size())moreItems(details,end);
        });
    }
    private void allPages(int index) {
        if (active.pages.isEmpty()) {message(getString(R.string.empty_body));return;}
        Summary.Page p=active.pages.get(index);
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(getString(R.string.source_page)+p.number+" / "+active.pages.size()+getString(R.string.page_suffix))
                .setMessage(p.text.isEmpty()?getString(R.string.empty_page):p.text)
                .setPositiveButton(getString(R.string.close),null);
        if(index+1<active.pages.size()) b.setNeutralButton(getString(R.string.next),(d,w)->allPages(index+1));
        if(index>0) b.setNegativeButton(getString(R.string.prev),(d,w)->allPages(index-1));
        b.show();
    }
    private void source(Summary.Page p,String quote) {
        AlertDialog.Builder b=new AlertDialog.Builder(this)
                .setTitle(active.kind.equals("pdf")?getString(R.string.source_page)+p.number+getString(R.string.page_suffix):getString(R.string.verify))
                .setMessage(quote.isEmpty()?(p.text.isEmpty()?interfaceText(p.warning):p.text):quote)
                .setPositiveButton(getString(R.string.close),null);
        if (active.kind.equals("image") || active.kind.equals("pdf")) {
            Rect region=active.quoteRegion(quote);
            b.setNeutralButton(region!=null?getString(R.string.region):active.kind.equals("image")?getString(R.string.image):getString(R.string.page_image),(dialog,w)->preview(p,region));
        }
        else b.setNeutralButton(getString(R.string.full_text),(dialog,w)->allPages(active.pages.indexOf(p)));
        b.show();
    }
    private void preview(Summary.Page p,Rect region) {
        final Documents d=active; final int token=generation;
        worker.submit(()->{
            try {
                Bitmap bitmap=region==null?d.preview(p.number):d.previewRegion(region);
                runOnUiThread(()->{
                    if (generation!=token || isDestroyed()) {bitmap.recycle();return;}
                    ZoomImage image=new ZoomImage(this,bitmap);
                    AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle(region==null?getString(R.string.zoom_image):getString(R.string.zoom_region))
                            .setView(image).setPositiveButton(getString(R.string.close),null);
                    if(region!=null)builder.setNeutralButton(getString(R.string.whole_image),(dialog,w)->preview(p,null));
                    AlertDialog dialog=builder.create();
                    dialog.setOnDismissListener(di->{image.setImageDrawable(null);bitmap.recycle();});
                    dialog.show();
                });
            } catch (Exception | OutOfMemoryError e) {runOnUiThread(()->{if (generation==token) message(getString(R.string.image_error));});}
        });
    }
    private void clear() {
        finding=false;generation++; if (job!=null) job.cancel(true);
        if (active!=null) {active.close();active=null;}
    }
    private void message(String s) {new AlertDialog.Builder(this).setMessage(s).setPositiveButton(getString(R.string.ok),null).show();}
    @Override public void onBackPressed() {
        if(finding)returnToSummary();
        else if(active!=null || busy){clear();home();}
        else super.onBackPressed();
    }
    @Override protected void onDestroy() {clear();worker.shutdownNow();super.onDestroy();}

    private static final class ZoomImage extends ImageView {
        final Matrix transform=new Matrix(); final ScaleGestureDetector detector;
        float x,y,zoom=1;
        ZoomImage(Context ctx,Bitmap bitmap) {
            super(ctx); setImageBitmap(bitmap);setScaleType(ScaleType.MATRIX);setMinimumHeight((int)(ctx.getResources().getDisplayMetrics().heightPixels*.52));
            detector=new ScaleGestureDetector(ctx,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
                @Override public boolean onScale(ScaleGestureDetector d){
                    float z=Math.max(1,Math.min(8,zoom*d.getScaleFactor()));
                    transform.postScale(z/zoom,z/zoom,d.getFocusX(),d.getFocusY());zoom=z;setImageMatrix(transform);return true;
                }
            });
        }
        @Override protected void onSizeChanged(int w,int h,int ow,int oh) {
            if(getDrawable()==null)return;
            transform.setRectToRect(new RectF(0,0,getDrawable().getIntrinsicWidth(),getDrawable().getIntrinsicHeight()),new RectF(0,0,w,h),Matrix.ScaleToFit.CENTER);
            zoom=1;setImageMatrix(transform);
        }
        @Override public boolean onTouchEvent(android.view.MotionEvent e) {
            detector.onTouchEvent(e);float nx=e.getX(),ny=e.getY();
            if(e.getActionMasked()==MotionEvent.ACTION_MOVE && e.getPointerCount()==1 && zoom>1){
                transform.postTranslate(nx-x,ny-y);setImageMatrix(transform);
            }
            x=nx;y=ny;return true;
        }
    }
}
