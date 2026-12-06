package cn.quicknotice.reader;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Build;
import com.google.mlkit.vision.text.Text;
import java.io.File;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.GregorianCalendar;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads ruled timetable screenshots, using the grid to keep each value in its own cell. */
final class ScheduleImage {
    private static final Pattern GROUP = Pattern.compile("(?:20)?([0-9]{2})级?([\\p{IsHan}A-Za-z]{1,16}?)(?:第)?([0-9一二三四五六七八九十]{1,2})班(?:第)?([0-9一二三四五六七八九十]{1,2})组");
    private static final Pattern DATE = Pattern.compile("(?:(20[0-9]{2})年)?([0-9]{1,2})月([0-9]{1,2})日");
    private static final Pattern WEEK = Pattern.compile("第?([0-9]{1,2})周");
    private static final Pattern DAY = Pattern.compile("(?:星期|周)([一二三四五六日天])");
    private static final Pattern PERIOD = Pattern.compile("第?([0-9]{1,2})(?:[-~～〜—–至]([0-9]{1,2}))?节");
    private static final String[] HEADERS = {"(?:上课)?日期", "(?:教学)?周次", "星期", "节次(?:时间)?|上课节次", "年级[、,]?专业[、,]?班级|班级[、,]?(?:组别|分组)|班组"};

    static final class Row {
        final int number;
        final Rect bounds;
        final String date, week, day, period, group;
        Row(int number, Rect bounds, String[] cells) {
            this.number=number; this.bounds=bounds;
            date=cells[0]; week=cells[1]; day=cells[2]; period=cells[3]; group=cells[4];
        }
        String dateLine(){return date+"  "+day+"  "+week;}
        String periodLabel(){return "第"+period;}
    }
    final List<Row> matches=new ArrayList<>();
    final Map<Integer,Row> unreadable=new LinkedHashMap<>();
    boolean gridRecognized;
    int rowCount;
    boolean openBottom;

    static String groupKey(String input){
        Matcher group=GROUP.matcher(compact(input));
        if(!group.matches())return "";
        int cls=number(group.group(3)), team=number(group.group(4));
        if(cls<1 || team<1)return "";
        return group.group(1)+group.group(2)+cls+"班"+team+"组";
    }

    private static int number(String value){
        if(value.matches("[0-9]+"))return Integer.parseInt(value);
        String digits="零一二三四五六七八九";
        if(value.equals("十"))return 10;
        if(value.length()==2 && value.startsWith("十"))return 10+digits.indexOf(value.charAt(1));
        if(value.length()==2 && value.endsWith("十"))return 10*digits.indexOf(value.charAt(0));
        return value.length()==1?digits.indexOf(value.charAt(0)):-1;
    }

    private static String compact(String value){
        return Normalizer.normalize(value,Normalizer.Form.NFKC).replaceAll("\\s+","")
                .replace("級","级").replace("組","组").replace("節","节");
    }

    static Bitmap preview(File file)throws Exception{
        Documents document=new Documents();
        document.file=file;
        return document.preview(1);
    }

    static ScheduleImage read(Context context,Bitmap image,String query)throws Exception{
        ScheduleImage result=new ScheduleImage();
        int w=image.getWidth(),h=image.getHeight();
        int[] pixels=new int[w*h];
        image.getPixels(pixels,0,w,0,0,w,h);
        List<Integer> x=grid(pixels,w,h,true), y=grid(pixels,w,h,false);
        if(x.size()<6 || x.size()>15 || y.size()<3 || y.size()>100)return result;
        for(int i=1;i<y.size();i++)if(y.get(i)-y.get(i-1)<15)return result;
        for(int i=1;i<x.size();i++)if(x.get(i)-x.get(i-1)<25)return result;
        int last=y.get(y.size()-1);
        // A screenshot may end inside a populated row before its closing grid line.
        int trailing=h-1-last;
        if(trailing>=8){
            int ink=0;
            for(int py=last+3;py<h;py++) for(int col=0;col+1<x.size();col++)
                for(int px=x.get(col)+4;px<x.get(col+1)-4;px++)
                    if(brightness(pixels[py*w+px])<145)ink++;
            if(ink>=24){
                y.add(h);
                result.openBottom=true;
            }
        }

        List<Rect> header=new ArrayList<>();
        for(int col=0;col+1<x.size();col++)header.add(cell(x,y,col,0));
        String[] titles=recognize(pixels,w,header,2);
        int[] columns=columns(titles);
        if(columns==null){
            columns=columns(recognize(pixels,w,header,0));
            if(columns==null)return result;
        }
        result.gridRecognized=true;
        result.rowCount=y.size()-2;
        if(Build.VERSION.SDK_INT>=24){
            TimetableCellOcr cellOcr;
            try{cellOcr=new TimetableCellOcr(context);}
            catch(ai.onnxruntime.OrtException | java.io.IOException | LinkageError unavailable){
                cellOcr=null;
            }
            if(cellOcr!=null){
                try(TimetableCellOcr reader=cellOcr){
                    result.readCells(image,pixels,query,x,y,columns,reader);
                }
                return result;
            }
        }
        List<Rect> groups=new ArrayList<>();
        for(int row=1;row+1<y.size();row++)groups.add(cell(x,y,columns[4],row));
        String[] groupsA=recognize(pixels,w,groups,0), groupsB=recognize(pixels,w,groups,1);
        List<Rect> pendingGroups=new ArrayList<>();
        for(int i=0;i<groups.size();i++){
            String a=groupKey(groupsA[i]), b=groupKey(groupsB[i]);
            if(a.isEmpty() || !a.equals(b))pendingGroups.add(groups.get(i));
        }
        String[] groupsC=recognize(pixels,w,pendingGroups,3);
        String[] groupsD=recognize(pixels,w,pendingGroups,4);
        int pendingGroup=0;
        List<Integer> candidates=new ArrayList<>();
        List<Rect> cells=new ArrayList<>();
        for(int row=1;row+1<y.size();row++){
            String groupA=groupKey(groupsA[row-1]), groupB=groupKey(groupsB[row-1]);
            if(!groupA.equals(groupB) || groupA.isEmpty()){
                String groupC=groupKey(groupsC[pendingGroup]), groupD=groupKey(groupsD[pendingGroup]);
                String agreed=agreement(groupA,groupB,groupC,groupD);
                if(agreed.isEmpty()){
                    // A misread separator may corroborate digits only when another reading has 班.
                    String weak=groupKey(groupsD[pendingGroup].replace("號","班").replace("号","班"));
                    if(groupD.isEmpty() && !weak.isEmpty() && (weak.equals(groupA)||weak.equals(groupB)||weak.equals(groupC)))
                        agreed=weak;
                }
                pendingGroup++;
                if(agreed.isEmpty()){
                    result.unreadable.put(row,new Row(row,rowBounds(x,y,row),new String[]{"","","","",""}));
                    continue;
                }
                groupA=agreed;
                groupsA[row-1]=agreed;
            }
            if(!groupA.equals(query)){
                if(result.openBottom && row==result.rowCount)
                    result.unreadable.put(row,new Row(row,rowBounds(x,y,row),new String[]{"","","","",""}));
                continue;
            }
            candidates.add(row);
            for(int field=0;field<4;field++)cells.add(cell(x,y,columns[field],row));
        }
        String[] first=recognize(pixels,w,cells,0), second=recognize(pixels,w,cells,1);
        List<Rect> pendingFields=new ArrayList<>();
        for(int i=0;i<cells.size();i++){
            String a=value(first[i],i%4), b=value(second[i],i%4);
            if(a.isEmpty() || !a.equals(b))pendingFields.add(cells.get(i));
        }
        String[] third=recognize(pixels,w,pendingFields,3);
        int pendingField=0;
        for(int i=0;i<candidates.size();i++){
            int row=candidates.get(i), start=i*4;
            String[] values=new String[columns.length];
            boolean agrees=true;
            for(int field=0;field<4;field++){
                values[field]=value(first[start+field],field);
                String alternate=value(second[start+field],field);
                if(values[field].isEmpty() || !values[field].equals(alternate)){
                    String retry=value(third[pendingField++],field);
                    if(retry.isEmpty() || !(retry.equals(values[field]) || retry.equals(alternate))){
                        agrees=false;
                        values[field]="";
                    }
                    else values[field]=retry;
                }
            }
            values[4]=compact(groupsA[row-1]);
            if(!values[0].isEmpty() && !values[2].isEmpty() && !calendarAgrees(values[0],values[2])){
                values[2]="";
                agrees=false;
            }
            if(agrees && !(result.openBottom && row==result.rowCount))
                result.matches.add(new Row(row,rowBounds(x,y,row),values));
            else result.unreadable.put(row,new Row(row,rowBounds(x,y,row),values));
        }
        return result;
    }

    private void readCells(Bitmap image,int[] pixels,String query,List<Integer> x,List<Integer> y,int[] columns,
                           TimetableCellOcr reader)throws Exception{
        List<CellRead> reviews=new ArrayList<>();
        Map<Integer,CellRead[]> lines=new LinkedHashMap<>();
        for(int row=1;row+1<y.size();row++){
            CellRead[] cells=new CellRead[5];
            lines.put(row,cells);
            cells[4]=new CellRead(reader,image,cell(x,y,columns[4],row),4);
            if(cells[4].value.isEmpty() && cells[4].canRetry())reviews.add(cells[4]);
        }
        retry(pixels,image.getWidth(),reviews);
        reviews.clear();
        for(Map.Entry<Integer,CellRead[]> line:lines.entrySet()){
            int row=line.getKey();
            CellRead[] cells=line.getValue();
            if(!cells[4].value.isEmpty() && !cells[4].value.equals(query) && !(openBottom && row==rowCount))continue;
            for(int field=0;field<4;field++){
                cells[field]=new CellRead(reader,image,cell(x,y,columns[field],row),field);
                if(cells[field].value.isEmpty() && cells[field].canRetry())reviews.add(cells[field]);
            }
        }
        retry(pixels,image.getWidth(),reviews);
        for(Map.Entry<Integer,CellRead[]> line:lines.entrySet()){
            int row=line.getKey();
            CellRead[] cells=line.getValue();
            if(cells[0]==null)continue;
            String[] verified=new String[5];
            boolean complete=true;
            for(int i=0;i<5;i++){
                verified[i]=cells[i].value;
                complete&=!verified[i].isEmpty();
            }
            if(!verified[0].isEmpty() && !verified[2].isEmpty() && !calendarAgrees(verified[0],verified[2])){
                verified[2]="";
                complete=false;
            }
            if(complete && verified[4].equals(query) && !(openBottom && row==rowCount))
                matches.add(new Row(row,rowBounds(x,y,row),verified));
            else unreadable.put(row,new Row(row,rowBounds(x,y,row),verified));
        }
    }

    private static final class CellRead{
        final Rect bounds;
        final int field;
        final String color,gray;
        String value;
        CellRead(TimetableCellOcr reader,Bitmap image,Rect bounds,int field)throws Exception{
            this.bounds=bounds;
            this.field=field;
            color=normalize(reader.read(image,bounds,false));
            gray=normalize(reader.read(image,bounds,true));
            value=color.equals(gray)?color:"";
        }
        String normalize(String text){return field==4?groupKey(text):ScheduleImage.value(text,field);}
        boolean canRetry(){return color.isEmpty()!=gray.isEmpty();}
    }

    private static void retry(int[] pixels,int width,List<CellRead> pending)throws Exception{
        if(pending.isEmpty())return;
        List<Rect> bounds=new ArrayList<>();
        for(CellRead read:pending)bounds.add(read.bounds);
        String[] reads=recognize(pixels,width,bounds,0);
        for(int i=0;i<reads.length;i++){
            CellRead read=pending.get(i);
            String result=read.normalize(reads[i]);
            if(!result.isEmpty() && (result.equals(read.color)||result.equals(read.gray)))read.value=result;
        }
    }

    static int periodOrder(Row row){
        Matcher period=PERIOD.matcher(row.period);
        return period.matches()?Integer.parseInt(period.group(1)):0;
    }
    static int dateOrder(Row row){
        Matcher date=DATE.matcher(row.date);
        if(!date.matches())return 0;
        int year=date.group(1)==null?0:Integer.parseInt(date.group(1));
        return year*10000+Integer.parseInt(date.group(2))*100+Integer.parseInt(date.group(3));
    }
    private static Rect rowBounds(List<Integer> x,List<Integer> y,int row){
        return new Rect(x.get(0),y.get(row),x.get(x.size()-1),y.get(row+1));
    }
    private static int[] columns(String[] titles){
        int[] columns=new int[HEADERS.length];
        for(int field=0;field<HEADERS.length;field++){
            columns[field]=-1;
            for(int col=0;col<titles.length;col++)
                if(compact(titles[col]).replaceFirst("[,、]+$","").matches(HEADERS[field])){
                    if(columns[field]>=0)return null;
                    columns[field]=col;
                }
            if(columns[field]<0)return null;
        }
        return columns;
    }
    private static String agreement(String... reads){
        String winner="";
        for(int i=0;i<reads.length;i++)if(!reads[i].isEmpty()){
            for(int j=0;j<i;j++)if(reads[i].equals(reads[j])){
                if(!winner.isEmpty() && !winner.equals(reads[i]))return "";
                winner=reads[i];
            }
        }
        return winner;
    }

    private static boolean calendarAgrees(String date,String weekday){
        Matcher d=DATE.matcher(date);
        d.matches();
        if(d.group(1)==null)return true;
        java.util.Calendar calendar=new GregorianCalendar();
        calendar.clear();
        calendar.setLenient(false);
        calendar.set(Integer.parseInt(d.group(1)),Integer.parseInt(d.group(2))-1,Integer.parseInt(d.group(3)));
        try{return "日一二三四五六".charAt(calendar.get(java.util.Calendar.DAY_OF_WEEK)-1)==weekday.charAt(2);}
        catch(IllegalArgumentException invalidDate){return false;}
    }

    private static String value(String raw,int field){
        String s=compact(raw);
        Matcher m=(field==0?DATE:field==1?WEEK:field==2?DAY:PERIOD).matcher(s);
        if(!m.matches())return "";
        if(field==0){
            int month=Integer.parseInt(m.group(2)),day=Integer.parseInt(m.group(3));
            if(month<1 || month>12 || day<1 || day>new int[]{31,29,31,30,31,30,31,31,30,31,30,31}[month-1])return "";
            return (m.group(1)==null?"":m.group(1)+"年")+month+"月"+day+"日";
        }
        if(field==2)return "星期"+m.group(1).replace("天","日");
        int n=Integer.parseInt(m.group(1));
        if(field==1)return n>=1 && n<=60?"第"+n+"周":"";
        int end=m.group(2)==null?n:Integer.parseInt(m.group(2));
        if(n<1 || end<n || end>30)return "";
        return end==n?n+"节":n+"–"+end+"节";
    }

    private static Rect cell(List<Integer> x,List<Integer> y,int col,int row){
        return new Rect(x.get(col)+3,y.get(row)+2,x.get(col+1)-3,y.get(row+1)-2);
    }

    private static int brightness(int rgb){
        return Math.max(Color.red(rgb),Color.green(rgb));
    }

    private static List<Integer> grid(int[] pixels,int w,int h,boolean vertical){
        List<Integer> edges=new ArrayList<>();
        int count=vertical?w:h, span=vertical?h:w, start=-1;
        for(int a=0;a<=count;a++){
            int dark=0;
            if(a<count)for(int b=0;b<span;b++)if(brightness(pixels[vertical?b*w+a:a*w+b])<145)dark++;
            if(dark>span*(vertical?.80:.68)){
                if(start<0)start=a;
            }else if(start>=0){
                edges.add((start+a-1)/2);
                start=-1;
            }
        }
        return edges;
    }

    // Render separated cells with two pixel treatments. Fit each returned line wholly inside one cell.
    private static String[] recognize(int[] pixels,int width,List<Rect> cells,int pass)throws Exception{
        String[] values=new String[cells.size()];
        java.util.Arrays.fill(values,"");
        Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
        for(int start=0;start<cells.size();start+=60){
            int end=Math.min(cells.size(),start+60);
            int tileW=0,tileH=0;
            float scale=pass==0?2f:pass==3?1.65f:pass==4?3.15f:2.75f;
            for(Rect cell:cells.subList(start,end)){
                tileW=Math.max(tileW,Math.round(cell.width()*scale)+48);
                tileH=Math.max(tileH,Math.round(cell.height()*scale)+32);
            }
            int columns=pass==4?3:4,rows=(end-start+columns-1)/columns;
            Bitmap atlas=Bitmap.createBitmap(tileW*columns,tileH*rows,Bitmap.Config.ARGB_8888);
            try{
                Canvas canvas=new Canvas(atlas);
                canvas.drawColor(Color.WHITE);
                for(int i=start;i<end;i++){
                    Rect cell=cells.get(i);
                    int[] data=new int[cell.width()*cell.height()];
                    int index=0;
                    for(int y=cell.top;y<cell.bottom;y++)for(int x=cell.left;x<cell.right;x++){
                        int rgb=pixels[y*width+x];
                        int v=brightness(rgb);
                        if(pass==3 && Color.red(rgb)>Color.green(rgb)+30 && Color.red(rgb)>85)v=255;
                        v=pass==0 || pass==3?v:Math.max(0,Math.min(255,(v-45)*2));
                        if(pass==2 && x>=cell.right-24 && y>=cell.bottom-21)v=255;
                        data[index++]=pass==4?rgb:Color.rgb(v,v,v);
                    }
                    Bitmap bitmap=Bitmap.createBitmap(data,cell.width(),cell.height(),Bitmap.Config.ARGB_8888);
                    int left=(i-start)%columns*tileW+24,top=(i-start)/columns*tileH+16;
                    canvas.drawBitmap(bitmap,null,new Rect(left,top,left+Math.round(cell.width()*scale),top+Math.round(cell.height()*scale)),paint);
                    bitmap.recycle();
                }
                List<Text.Line> lines=new ArrayList<>();
                for(Text.TextBlock block:Documents.recognizeTable(atlas).getTextBlocks())lines.addAll(block.getLines());
                lines.removeIf(line->line.getBoundingBox()==null);
                lines.sort(Comparator.comparingInt(line->line.getBoundingBox().top));
                for(Text.Line line:lines){
                    Rect box=line.getBoundingBox();
                    if(box.left<0 || box.top<0 || box.right>atlas.getWidth() || box.bottom>atlas.getHeight())continue;
                    int col=box.left/tileW, row=box.top/tileH;
                    if(col!=(box.right-1)/tileW || row!=(box.bottom-1)/tileH)continue;
                    int i=start+row*columns+col;
                    if(i<end)values[i]+=line.getText();
                }
            }finally{atlas.recycle();}
        }
        return values;
    }
}
