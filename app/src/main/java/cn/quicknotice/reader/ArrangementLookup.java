package cn.quicknotice.reader;

import java.text.SimpleDateFormat;
import java.util.*;
import java.util.regex.*;

/** Matches original fields and keeps each event attached to its own source row. */
final class ArrangementLookup {
    private static final Pattern CLASS=Pattern.compile("(?:(20\\d\\d|\\d\\d)级?)?([^\\d]*?)([0-9一二三四五六七八九十零〇两]+)班");
    private static final Pattern NAMED_CLASS=Pattern.compile("(20\\d\\d|\\d\\d)级?([^\\d]+班)");
    private static final Pattern CAMPUS=Pattern.compile("[（(]([^（）()]+校区)[）)]");
    private final List<Row> rows=new ArrayList<>();
    private final List<Reminder> notes=new ArrayList<>();
    private final Map<Row,List<Row>> locationVariants=new IdentityHashMap<>();

    static final class Hit {
        final String title,date,text,source;
        final OfficeTables book;
        final boolean exam;
        final Set<OfficeTables> sources=new LinkedHashSet<>();
        Hit(Row row,String match){
            title=row.title;date=row.date;book=row.book;exam=row.exam;
            text=PersonalSchedule.join("\n",dateLabel(date),row.time,row.placeLine(),row.audience(),
                    field("老师",row.teacher),field("备注",row.note),field("命中",match));
            source=row.source;
            sources.add(row.book);
        }
        Hit(List<Row> variants,Map<Row,String> matches){
            Row first=variants.get(0);
            title=first.title;date=first.date;book=first.book;exam=first.exam;
            StringBuilder body=new StringBuilder("需核对：多份表中同一班级、课程和时段列有不同地点，可能是分场或安排变更。");
            StringBuilder evidence=new StringBuilder();
            for(Row row:variants){
                sources.add(row.book);
                String matched=matches.get(row);
                body.append("\n\n").append(row.book.name).append("\n")
                    .append(new Hit(row,matched==null?"":matched).text);
                if(evidence.length()>0)evidence.append("\n\n");
                evidence.append(row.source);
            }
            text=body.toString();
            source=evidence.toString();
        }
    }

    static final class Reminder {
        final OfficeTables book;
        final String text,source;
        final boolean english;
        Reminder(OfficeTables book,String text,String source,boolean english){
            this.book=book;this.text=text;this.source=source;this.english=english;
        }
    }

    private static final class Header {
        final int date,title,classes,time,place,teacher,count,note;
        final boolean exam;
        Header(Map<Integer,String> cells){
            date=PersonalSchedule.col(cells,"日期","考试日期","训练日期","日");
            title=PersonalSchedule.col(cells,"考试课程","课程名称","课程","项目","训练项目","事项","工作内容");
            classes=PersonalSchedule.col(cells,"专业年级","班级","班级名称","适用班级","对象");
            time=PersonalSchedule.col(cells,"时间","考试时间","时段","上课时间");
            place=PersonalSchedule.col(cells,"考试教室","考场","教室","地点","训练地点");
            teacher=PersonalSchedule.col(cells,"主考教师","监考教师","老师","教师","指导老师","指导教师");
            count=PersonalSchedule.col(cells,"人数","考试人数");
            note=PersonalSchedule.col(cells,"备注","说明");
            exam=PersonalSchedule.col(cells,"考试课程","考试教室","考试日期")>0;
        }
    }

    private static final class Row {
        final OfficeTables book;
        final String source;
        final Map<Integer,String> cells;
        String title="原文匹配",date="",time="",place="",teacher="",count="",note="",campus="";
        List<String> classes=Collections.emptyList();
        boolean exam;
        Row(OfficeTables book,String source,Map<Integer,String> cells){
            this.book=book;this.source=source;this.cells=cells;
        }
        String placeLine(){
            return field(exam?"考场":"地点",PersonalSchedule.join(" · ",campus,place));
        }
        String audience(){
            String people=count.matches("\\d+")?(classes.size()>1?"合计 ":"")+count+" 人":count;
            return PersonalSchedule.join(" · ",field("班级",PersonalSchedule.join("、",classes.toArray(new String[0]))),people);
        }
        String keyword(String query){
            for(String value:cells.values())if(TextLookup.matches(value,query))return value;
            return TextLookup.matches(campus,query)?campus:"";
        }
    }

    ArrangementLookup(List<OfficeTables> books){
        for(OfficeTables book:books){
            for(OfficeTables.Grid sheet:book.sheets)readSheet(book,sheet);
            for(int i=0;i<book.paragraphs.size();i++){
                String paragraph=book.paragraphs.get(i);
                rows.add(new Row(book,book.name+" · 第 "+(i+1)+" 段\n"+paragraph,Collections.singletonMap(1,paragraph)));
            }
        }
        if(books.size()>1)indexLocationVariants();
    }

    private void indexLocationVariants(){
        Map<List<String>,List<Row>> groups=new LinkedHashMap<>();
        for(Row row:rows){
            if(!row.exam || row.classes.isEmpty() || row.date.isEmpty() || row.time.isEmpty() || row.place.isEmpty())continue;
            Set<String> names=new TreeSet<>();
            for(String name:row.classes)names.add(classKey(name));
            List<String> key=new ArrayList<>(Arrays.asList(TextLookup.normalize(row.title),row.date,TextLookup.normalize(row.time)));
            key.addAll(names);
            List<Row> group=groups.get(key);
            if(group==null){group=new ArrayList<>();groups.put(key,group);}
            group.add(row);
        }
        for(List<Row> group:groups.values()){
            Map<OfficeTables,Set<String>> locations=new HashMap<>();
            for(Row row:group){
                Set<String> listed=locations.get(row.book);
                if(listed==null){listed=new HashSet<>();locations.put(row.book,listed);}
                listed.add(TextLookup.normalize(row.placeLine()));
            }
            if(new HashSet<>(locations.values()).size()>1)for(Row row:group)locationVariants.put(row,group);
        }
    }

    private void readSheet(OfficeTables book,OfficeTables.Grid sheet){
        String campus="",campusSource="";
        Header header=null;
        for(Map.Entry<Integer,TreeMap<Integer,String>> entry:sheet.rows.entrySet()){
            int n=entry.getKey();
            Map<Integer,String> cells=entry.getValue();
            Header next=new Header(cells);
            if(next.date>0 && next.title>0){header=next;continue;}
            String only=cells.size()==1?cells.values().iterator().next():"";
            Matcher campusName=CAMPUS.matcher(only);
            if(campusName.find()){
                campus=campusName.group(1);campusSource=sheet.ref(n,cells.keySet().iterator().next())+" "+only;
                header=null;
                continue;
            }
            Map<Integer,String> actual=new TreeMap<>(cells);
            if(header!=null){
                for(int c:new int[]{header.date,header.title,header.classes,header.time,header.place,header.teacher,header.count,header.note}){
                    String value=sheet.at(n,c);
                    if(c>0&&!value.isEmpty())actual.put(c,value);
                }
            }
            StringBuilder source=new StringBuilder(book.name+" · "+sheet.name+" 第 "+n+" 行");
            for(Map.Entry<Integer,String> cell:actual.entrySet())
                source.append("\n").append(sheet.ref(n,cell.getKey())).append("　").append(cell.getValue());
            if(header!=null && !campusSource.isEmpty())source.append("\n").append(campusSource);
            if(header!=null && header.exam && !only.isEmpty()){
                String compact=TextLookup.normalize(only);
                boolean english=compact.startsWith("学术英语")&&(compact.contains("老师通知")||compact.contains("教师通知"));
                if(english || compact.matches(".*(?:学生证|提前.{1,6}分钟到考场).*"))
                    notes.add(new Reminder(book,only,source.toString(),english));
            }
            Row row=new Row(book,source.toString(),actual);
            if(header!=null && !sheet.at(n,header.title).isEmpty()
                    && (!sheet.at(n,header.date).isEmpty() || !sheet.at(n,header.time).isEmpty()
                        || !sheet.at(n,header.place).isEmpty())){
                row.title=sheet.at(n,header.title);
                row.date=PersonalSchedule.dayKey(sheet.at(n,header.date),0,book.date1904);
                if(!sheet.at(n,header.date).isEmpty() && row.date.isEmpty())
                    row.note="日期需核对 "+sheet.at(n,header.date);
                row.time=PersonalSchedule.clock(sheet.at(n,header.time))
                        .replaceAll("(?<=\\d)\\s*[-—～~]\\s*(?=\\d)","–");
                row.place=sheet.at(n,header.place);row.teacher=sheet.at(n,header.teacher);
                row.count=sheet.at(n,header.count);row.campus=campus;row.exam=header.exam;
                row.note=PersonalSchedule.join(" · ",row.note,sheet.at(n,header.note));
                String audience=sheet.at(n,header.classes);
                if(!audience.isEmpty())row.classes=Arrays.asList(audience.trim().split("\\s*[;；、,，\\n]+\\s*"));
            }
            rows.add(row);
        }
    }

    static boolean classQuery(String word){
        String normalized=TextLookup.normalize(word);
        return CLASS.matcher(normalized).matches()||NAMED_CLASS.matcher(normalized).matches();
    }

    List<String> classes(String input,boolean abbreviate){
        String key=classKey(input);
        Set<String> exact=new TreeSet<>(), possible=new TreeSet<>();
        String[] wanted=key.split("\\|",-1);
        if(wanted.length!=3)return new ArrayList<>();
        for(Row row:rows)for(String name:row.classes){
            String candidate=classKey(name);
            if(candidate.equals(key))exact.add(name);
            else if(abbreviate && !wanted[0].isEmpty() && !wanted[1].isEmpty()){
                String[] parts=candidate.split("\\|",-1);
                if(parts.length==3 && parts[0].equals(wanted[0]) && parts[2].equals(wanted[2])
                        && parts[1].startsWith(wanted[1]))possible.add(name);
            }
        }
        if(!exact.isEmpty())return Collections.singletonList(exact.iterator().next());
        return new ArrayList<>(possible);
    }

    private static String classKey(String value){
        String plain=TextLookup.normalize(value);
        Matcher m=CLASS.matcher(plain);
        if(!m.matches()){
            Matcher named=NAMED_CLASS.matcher(plain);
            return named.matches()?named.group(1).replaceFirst("^20(?=\\d\\d$)","")+"|"+named.group(2)+"|":plain;
        }
        String grade=m.group(1)==null?"":m.group(1).replaceFirst("^20(?=\\d\\d$)","");
        return grade+"|"+m.group(2)+"|"+classNumber(m.group(3));
    }

    private static String classNumber(String s){
        if(s.matches("[0-9]+"))return s.replaceFirst("^0+(?=\\d)","");
        String digits="零一二三四五六七八九";
        s=s.replace('〇','零').replace('两','二');
        if(s.length()==1 && digits.indexOf(s)>=0)return Integer.toString(digits.indexOf(s));
        if(s.matches("[一二三四五六七八九]?十[一二三四五六七八九]?")){
            int tens=s.indexOf('十');
            return Integer.toString(10*(tens==0?1:digits.indexOf(s.charAt(0)))
                    +(tens+1==s.length()?0:digits.indexOf(s.charAt(tens+1))));
        }
        return s;
    }

    List<Hit> search(String query,boolean byClass){
        Map<Row,String> matches=new LinkedHashMap<>();
        for(Row row:rows){
            String match="";
            if(byClass){
                for(String name:row.classes)if(classKey(name).equals(classKey(query))){match=name;break;}
            }else match=row.keyword(query);
            if(!match.isEmpty())matches.put(row,match);
        }
        List<Hit> hits=new ArrayList<>();
        Set<Row> shown=new HashSet<>();
        for(Map.Entry<Row,String> match:matches.entrySet()){
            Row row=match.getKey();
            if(!shown.add(row))continue;
            List<Row> variants=locationVariants.get(row);
            if(variants==null)hits.add(new Hit(row,match.getValue()));
            else{
                hits.add(new Hit(variants,matches));
                shown.addAll(variants);
            }
        }
        Collections.sort(hits,(a,b)->(a.date.isEmpty()?"~":a.date).compareTo(b.date.isEmpty()?"~":b.date));
        return hits;
    }

    List<Reminder> reminders(List<Hit> hits){
        Map<String,Reminder> selected=new LinkedHashMap<>();
        for(Reminder reminder:notes)for(Hit hit:hits){
            if(hit.exam && hit.sources.contains(reminder.book) && (!reminder.english || hit.title.contains("学术英语"))){
                selected.put(reminder.text,reminder);break;
            }
        }
        return new ArrayList<>(selected.values());
    }

    private static String field(String name,String value){return value.isEmpty()?"":name+"　"+value;}

    private static String dateLabel(String value){
        if(!value.matches("\\d{4}-\\d{2}-\\d{2}"))return value;
        String[] parts=value.split("-");
        Calendar calendar=new GregorianCalendar(Integer.parseInt(parts[0]),Integer.parseInt(parts[1])-1,Integer.parseInt(parts[2]));
        return value+" 周"+"日一二三四五六".charAt(calendar.get(Calendar.DAY_OF_WEEK)-1);
    }
}
