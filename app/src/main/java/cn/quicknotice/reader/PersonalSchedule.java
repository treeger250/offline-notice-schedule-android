package cn.quicknotice.reader;

import java.util.*;
import java.util.regex.*;
import static cn.quicknotice.reader.OfficeTables.Grid;

/** Join exact roster identities to dated cells. Results retain their source values. */
final class PersonalSchedule {
    static final class Person {
        String name="", number="", group="", clazz="", weeks="", source="", studentId="";
        String description(){return join(" · ",name,clazz,group.isEmpty()?"":group+" 组",number.isEmpty()?"":"实习编号 "+number,weeks);}
        String key(){return name+"|"+clazz+"|"+group+"|"+number+"|"+weeks+"|"+studentId;}
        int specificity(){
            int n=0;for(String v:new String[]{clazz,group,number,weeks,studentId})if(!v.isEmpty())n++;return n;
        }
    }
    static final class Field {
        final TreeMap<String,String> values=new TreeMap<>();
        void add(String value,String key){
            if(value.isEmpty())return;
            String old=values.get(key);
            if(old==null || value.length()>old.length() || (value.length()==old.length() && value.compareTo(old)<0))values.put(key,value);
        }
        String show(){return values.isEmpty()?"未注明":(values.size()>1?"需核对 · ":"")+join(" ／ ",values.values().toArray(new String[0]));}
    }
    static final class Day {
        final String date;
        final Field projects=new Field(),places=new Field(),teachers=new Field(),times=new Field();
        final Set<String> sources=new TreeSet<>();
        boolean lecture;
        Day(String date){this.date=date;}
        String body(){return projects.show()+(lecture?"\n下午专题讲座":"")+(times.values.isEmpty()?"":"\n时间　"+times.show())+"\n地点　"+places.show()+"\n指导老师　"+teachers.show();}
    }
    final TreeMap<String,Day> days=new TreeMap<>();
    final Set<String> notes=new TreeSet<>(), identitySources=new TreeSet<>();
    final Map<String,String> noteSources=new TreeMap<>();
    private void note(String message,String source){ notes.add(message);noteSources.put(message,source); }
    final Field hours=new Field();
    final Set<String> hoursSources=new TreeSet<>();
    final Person person;
    private final List<OfficeTables> books;
    private static final Pattern WEEKS=Pattern.compile("(?:第\\s*)?(\\d{1,2})\\s*[-—–~～至]\\s*(\\d{1,2})\\s*周");
    private static final Pattern YEAR=Pattern.compile("(?<!\\d)(20\\d{2})\\s*(?:年|[-–—]\\s*(20\\d{2}))");
    private static final Pattern DATE=Pattern.compile("^(?:(20\\d{2})[年/.-])?(\\d{1,2})[月/.-](\\d{1,2})(?:日|号)?(?:\\s*(?:周|星期)[一二三四五六日天])?$");
    private static final Pattern TIMES=Pattern.compile("(上午|下午)?\\s*[:：]?\\s*(\\d{1,2})[:：](\\d{2})\\s*[-–—~至]\\s*(\\d{1,2})[:：](\\d{2})");
    private static final Pattern WORD_GROUP=Pattern.compile("(?i)([A-Z]+\\d+)\\s*组");
    private static final Pattern WORD_ID=Pattern.compile("(?:实习)?编号\\s*[:：]?\\s*(\\d+)");
    private static final Pattern WORD_CLASS=Pattern.compile("(?:\\d{2,4}级?)?[\\p{IsHan}]{2,20}\\d+班");
    PersonalSchedule(List<OfficeTables> books,Person p){this.books=books;this.person=p;}
    static String join(String sep,String... parts){
        StringBuilder s=new StringBuilder();
        for(String p:parts)if(p!=null && !p.trim().isEmpty()){if(s.length()>0)s.append(sep);s.append(p.trim());}
        return s.toString();
    }
    static String compact(String s){return s.replaceAll("[\\s　]","");}
    static String match(Pattern p,String text){Matcher m=p.matcher(text);return m.find()?m.group(m.groupCount()==0?0:1):"";}
    private static String weekRange(String text){
        Matcher m=WEEKS.matcher(text);if(m.find())return "第"+m.group(1)+"–"+m.group(2)+"周";
        Matcher single=Pattern.compile("第\\s*(\\d{1,2})\\s*周").matcher(text);
        return single.find()?"第"+single.group(1)+"周":"";
    }
    static int col(Map<Integer,String> row,String... labels){
        for(Map.Entry<Integer,String> cell:row.entrySet())for(String label:labels)
            if(compact(cell.getValue()).equals(label))return cell.getKey();
        return 0;
    }
    private static String rowText(Grid g,int row){
        return g.rows.containsKey(row)?join(" ",g.rows.get(row).values().toArray(new String[0])):"";
    }
    private static String header(Grid g,int before){
        StringBuilder s=new StringBuilder();
        for(int r:g.rows.headMap(before).keySet())s.append(rowText(g,r)).append('\n');
        return s.toString();
    }
    private static Person wordPerson(OfficeTables b,String name){
        if(!b.word || b.paragraphs.isEmpty())return null;
        String title=compact(b.paragraphs.get(0));
        // Require a whole name preceding the title, never a substring of another name.
        String suffix=title.startsWith(name)?title.substring(name.length()):"";
        boolean titleMatch=suffix.matches("^(?:的)?(?:机械制造|个人|工程|制造|工程训练|实习|训练|课程|工作|值班|日程|排班|学习|安排|表|[·：:（）()_-])+$");
        boolean explicit=false;
        for(String line:b.paragraphs) if(compact(line).matches("姓名[:：]"+Pattern.quote(name)))explicit=true;
        if(!titleMatch && !explicit)return null;
        Person p=new Person();p.name=name;
        String intro=join("\n",b.paragraphs.toArray(new String[0]));
        p.group=match(WORD_GROUP,intro);p.number=match(WORD_ID,intro);p.clazz=match(WORD_CLASS,intro);p.weeks=weekRange(intro);
        p.source=b.name+" · "+b.paragraphs.get(0);
        return p;
    }
    static List<Person> candidates(List<OfficeTables> books,String input){
        String name=compact(input);TreeMap<String,Person> persons=new TreeMap<>();List<Person> docs=new ArrayList<>();
        if(name.isEmpty())return new ArrayList<>();
        for(OfficeTables b:books){
            Person wp=wordPerson(b,name);if(wp!=null)docs.add(wp);
            for(Grid g:b.sheets)for(int h:g.rows.keySet()){
                Map<Integer,String> heads=g.rows.get(h);
                int nc=col(heads,"姓名","学生姓名"),gc=col(heads,"分组","组别","小组","组号");
                if(nc==0)continue;
                int cc=col(heads,"班级名称","班级"),ic=col(heads,"实习编号","编号"),sc=col(heads,"学号");
                for(int r:g.rows.tailMap(h+1).keySet())if(compact(g.at(r,nc)).equals(name)){
                    Person p=new Person();p.name=name;p.group=g.at(r,gc);p.clazz=g.at(r,cc);p.number=g.at(r,ic);p.studentId=g.at(r,sc);
                    p.weeks=weekRange(header(g,h));p.source=b.name+" · "+g.ref(r,nc)+" "+name+(gc>0?"，"+g.ref(r,gc)+" "+p.group:"");
                    docs.add(p);
                }
            }
        }
        // Resolve richly identified people first. A name-only row cannot create a third homonym.
        Collections.sort(docs,(a,b)->{
            int cmp=Integer.compare(b.specificity(),a.specificity());
            return cmp!=0?cmp:a.source.compareTo(b.source);
        });
        for(Person wp:docs){
            boolean found=false;
            for(Person p:persons.values())if(compatible(p,wp) && containsIdentity(p,wp)){found=true;break;}
            if(!found)persons.put(wp.key(),wp);
        }
        return new ArrayList<>(persons.values());
    }
    private static boolean same(String a,String b){return a.isEmpty() || b.isEmpty() || compact(a).equals(compact(b));}
    private static boolean compatible(Person a,Person b){return a.name.equals(b.name)&&same(a.number,b.number)&&same(a.group,b.group)&&same(a.clazz,b.clazz)&&same(a.weeks,b.weeks)&&same(a.studentId,b.studentId);}
    private static boolean containsIdentity(Person a,Person b){
        return (!a.number.isEmpty()||b.number.isEmpty())&&(!a.group.isEmpty()||b.group.isEmpty())
            &&(!a.clazz.isEmpty()||b.clazz.isEmpty())&&(!a.weeks.isEmpty()||b.weeks.isEmpty())
            &&(!a.studentId.isEmpty()||b.studentId.isEmpty());
    }
    static int year(String s){
        Matcher m=YEAR.matcher(s);if(!m.find())return 0;
        return Integer.parseInt(m.group(2)!=null && s.contains("第二学期")?m.group(2):m.group(1));
    }
    static String dayKey(String value,int defaultYear,boolean date1904){
        String v=value.trim();Matcher m=DATE.matcher(v);
        int y=defaultYear,month,day;
        if(m.matches()){
            if(m.group(1)!=null)y=Integer.parseInt(m.group(1));month=Integer.parseInt(m.group(2));day=Integer.parseInt(m.group(3));
        }else if(v.matches("[3-6]\\d{4}(?:\\.0+)?")){
            Calendar c=new GregorianCalendar(TimeZone.getTimeZone("UTC"));c.clear();
            c.set(date1904?1904:1899,date1904?0:11,date1904?1:30);
            c.add(Calendar.DATE,(int)Double.parseDouble(v));y=c.get(Calendar.YEAR);month=c.get(Calendar.MONTH)+1;day=c.get(Calendar.DATE);
        }else return "";
        Calendar check=new GregorianCalendar();check.clear();check.setLenient(false);check.set(y==0?2000:y,month-1,day);
        try{check.getTime();}catch(IllegalArgumentException e){return "";}
        return (y==0?"":y+"-")+String.format(Locale.ROOT,"%02d-%02d",month,day);
    }
    private static int week(String value){
        String v=value.replace("第","").replace("周","").trim();
        if(v.matches("\\d{1,2}"))return Integer.parseInt(v);
        String digits="零一二三四五六七八九";
        if(v.matches("[一二三四五六七八九]?十[一二三四五六七八九]?")){
            int t=v.indexOf('十');return (t==0?1:digits.indexOf(v.charAt(0)))*10+(t+1==v.length()?0:digits.indexOf(v.charAt(t+1)));
        }
        return v.length()==1?Math.max(0,digits.indexOf(v.charAt(0))):0;
    }
    private boolean allowed(int w){
        Matcher m=WEEKS.matcher(person.weeks);
        if(m.find())return w>=Integer.parseInt(m.group(1))&&w<=Integer.parseInt(m.group(2));
        return person.weeks.isEmpty() || week(person.weeks)==w;
    }
    void run(){
        identitySources.add(person.source);
        List<Person> choices=candidates(books,person.name);
        for(OfficeTables b:books){
            Person wp=wordPerson(b,person.name);
            boolean wordMatch=wp!=null&&compatible(person,wp);
            if(wordMatch){
                int n=0;for(Person choice:choices)if(compatible(choice,wp))n++;
                if(n>1){wordMatch=false;notes.add("同名人员无法与 "+b.name+" 唯一对应，请核对。");}
            }
            if(wordMatch)identitySources.add(wp.source);
            String intro=b.word?join("\n",b.paragraphs.toArray(new String[0])):"";
            for(Grid g:b.sheets)for(int h:g.rows.keySet()){
                Map<Integer,String> heads=g.rows.get(h);
                int dc=col(heads,"日期","日","训练日期"),pc=col(heads,"训练项目","项目","课程","工作内容","事项"),wc=col(heads,"周","周次");
                if(dc==0)continue;
                if(pc>0) direct(b,g,h,dc,pc,wordMatch,year(b.word?intro:header(g,h)),choices);
                else if(wc>0 && !person.group.isEmpty()) matrix(b,g,h,dc,wc);
            }
            if(wordMatch)for(String line:b.paragraphs){
                if(line.startsWith("上课时间"))addHours(line,b.name+" · "+line);
                else if(line.matches("^(?:安全课|胸牌|总结报告|训练地点|报到地点).*"))note(line,b.name+" · "+line);
            }
        }
    }
    private void direct(OfficeTables b,Grid g,int h,int dc,int pc,boolean personal,int year,List<Person> choices){
        Map<Integer,String> heads=g.rows.get(h);
        int nc=col(heads,"姓名","学生姓名"),cc=col(heads,"班级","班级名称"),ic=col(heads,"实习编号","编号"),gc=col(heads,"组别","分组","小组","组号"),sc=col(heads,"学号");
        if(nc==0&&!personal)return;
        int place=col(heads,"到哪里","地点","教室","训练地点"),teacher=col(heads,"指导老师","指导教师","老师","教师");
        int tc=col(heads,"时间","时段","上课时间","开始时间"),end=col(heads,"结束时间");
        String weeks=weekRange(header(g,h));
        for(int r:g.rows.tailMap(h+1).keySet()){
            if(nc>0){
                Person row=new Person();row.name=compact(g.at(r,nc));row.clazz=g.at(r,cc);row.number=g.at(r,ic);
                row.group=g.at(r,gc);row.studentId=g.at(r,sc);row.weeks=weeks;
                if(!compatible(person,row))continue;
                int count=0;for(Person candidate:choices)if(compatible(candidate,row))count++;
                if(count>1){note("有同名安排缺少身份信息，请核对 "+b.name,b.name+" · "+g.ref(r,nc));continue;}
            }
            String date=dayKey(g.at(r,dc),year,b.date1904), project=g.at(r,pc);
            if(date.isEmpty()||project.isEmpty())continue;
            String ref=b.name+" · "+g.name+" 第"+r+"行\n"+rowText(g,r);
            List<String> tasks=new ArrayList<>(Arrays.asList(project.split("\\s*\\n\\s*")));
            boolean lecture=tasks.remove("下午专题讲座");
            add(date,join("，",tasks.toArray(new String[0])),g.at(r,place),g.at(r,teacher),lecture,ref);
            String time=join("–",clock(g.at(r,tc)),clock(g.at(r,end)));
            days.get(date).times.add(time,norm(time));
        }
    }
    static String clock(String value){
        if(!value.matches("0(?:\\.\\d+)?"))return value;
        long minutes=Math.round(Double.parseDouble(value)*1440);
        return String.format(Locale.ROOT,"%02d:%02d",minutes/60,minutes%60);
    }
    private void addHours(String s,String source){
        Matcher m=TIMES.matcher(s);List<String> parts=new ArrayList<>();
        while(m.find()){
            boolean pm="下午".equals(m.group(1));int a=Integer.parseInt(m.group(2)),b=Integer.parseInt(m.group(4));
            if(pm){if(a<12)a+=12;if(b<12)b+=12;}
            parts.add(String.format(Locale.ROOT,"%02d:%s–%02d:%s",a,m.group(3),b,m.group(5)));
        }
        String value=parts.isEmpty()?s:join("，",parts.toArray(new String[0]));
        hours.add(value,value);hoursSources.add(source);
    }
    private static String norm(String s){return compact(s).replaceAll("[、，,。；;（）()/：:·]","");}
    private static String placeKey(String s){
        // Normalize wording only, retaining each room, duration, floor and equipment condition.
        return norm(s).replace("学生","").replace("期间半个小时到","半小时").replace("虚拟仿真实验中心","虚拟仿真")
                .replaceAll("半小时(\\d+号楼\\d+室虚拟仿真)","$1半小时").replace("新能源电池产线课室","").replace("先到四楼报到","先报到")
                .replace("新能源电池产线创新室","创新室").replace("创新室在培训楼六楼","培训楼六楼创新室");
    }
    private void add(String date,String project,String place,String teacher,boolean lecture,String ref){
        Day d=days.get(date);if(d==null){d=new Day(date);days.put(date,d);}
        d.projects.add(project,norm(project));d.places.add(place,placeKey(place));d.teachers.add(teacher,norm(teacher));
        d.lecture|=lecture;d.sources.add(ref);
    }
    static String plainNotes(Set<String> entries){return join("\n",entries.toArray(new String[0]));}
    String plain(){
        StringBuilder s=new StringBuilder(person.description());
        if(!hours.values.isEmpty())s.append("\n上课时间　").append(hours.show());
        for(Day d:days.values())s.append("\n\n").append(d.date).append("　").append(d.body());
        if(!notes.isEmpty())s.append("\n\n").append(plainNotes(notes));
        return s.toString();
    }
    private static final class Room {
        final String label, project, note, source;
        Room(String label,String raw,String source){
            this.label=label;this.source=source;
            // Parentheses can be part of a project name (e.g. hot/cold manufacturing).
            Matcher detail=Pattern.compile("[（(](?=[^（）()]*?(?:学生|携带|自带|报到|准备|注意|自备|需|须))").matcher(raw);
            if(detail.find()){
                project=raw.substring(0,detail.start()).trim();
                note=raw.substring(detail.start()).replace('(','（').replace(')','）').trim();
            }else{project=raw.trim();note="";}
        }
        String display(String base){
            String extra=project.startsWith(base)?project.substring(base.length()):"";
            if(extra.equals("课室"))extra="";
            return label+extra+note;
        }
    }
    private static List<Room> roomIndex(OfficeTables b,Grid g){
        List<Room> rooms=new ArrayList<>();
        for(Map.Entry<Integer,TreeMap<Integer,String>> row:g.rows.entrySet()){
            if(!rowText(g,row.getKey()).matches("(?s).*(?:地点分布|项目地点|场地分布).*"))continue;
            for(Map.Entry<Integer,String> cell:row.getValue().entrySet()){
                for(String line:cell.getValue().split("\\n")){
                    String[] parts=line.split("[:：]",2);
                    if(parts.length!=2 || !parts[0].matches(".{1,18}(?:楼|层|室|车间|中心|场|馆)"))continue;
                    for(String project:parts[1].split("[、，,](?!期间|其间)")){
                        String source=b.name+" · "+g.ref(row.getKey(),cell.getKey())+" "+line;
                        rooms.add(new Room(parts[0].trim(),project,source));
                    }
                }
            }
        }
        return rooms;
    }
    private static String canonical(String p){return norm(p).replace("加工中心","中心");}
    private static String resolveProject(String head,List<Room> rooms){
        Set<String> expanded=new TreeSet<>();
        for(Room room:rooms){
            if(room.project.equals(head)||canonical(room.project).equals(canonical(head)))return head;
            if(head.length()>=4&&room.project.startsWith(head))expanded.add(room.project.replaceFirst("(?:创新室|课室)$",""));
        }
        return expanded.size()==1?expanded.iterator().next():head;
    }
    private void matrix(OfficeTables b,Grid g,int h,int dc,int wc){
        int weekday=col(g.rows.get(h),"星期","周几");
        int teacherRow=0;
        String time="",timeRef="",common="",commonRef="";
        for(Map.Entry<Integer,TreeMap<Integer,String>> row:g.rows.entrySet()){
            for(Map.Entry<Integer,String> cell:row.getValue().entrySet()){
                String v=cell.getValue();
                if(v.equals("指导老师")||v.equals("指导教师"))teacherRow=row.getKey();
                if(v.startsWith("上课时间")){time=v;timeRef=b.name+" · "+g.ref(row.getKey(),cell.getKey())+" "+v;}
                if(v.matches("^注意[:：].*")){common=v;commonRef=b.name+" · "+g.ref(row.getKey(),cell.getKey())+" "+v;}
            }
        }
        List<Room> rooms=roomIndex(b,g);int y=year(header(g,h));
        boolean found=false;
        for(int r:g.rows.tailMap(h+1).keySet()){
            int w=week(g.at(r,wc));if(w==0||!allowed(w))continue;
            String date=dayKey(g.at(r,dc),y,b.date1904);if(date.isEmpty())continue;
            for(Map.Entry<Integer,String> cell:g.rows.get(r).entrySet()){
                int c=cell.getKey();String head=g.at(h,c);
                if(c==dc||c==wc||c==weekday||head.isEmpty())continue;
                if(!Arrays.asList(cell.getValue().trim().split("[、，,；;/\\s]+")).contains(person.group))continue;
                found=true;
                String project=resolveProject(head,rooms);Set<String> places=new LinkedHashSet<>(),refs=new LinkedHashSet<>();
                refs.add(person.source);
                refs.add(b.name+" · "+g.ref(r,c)+" "+cell.getValue()+"；"+g.ref(r,dc)+" "+g.at(r,dc)+"；"+g.ref(h,c)+" "+head);
                for(Room room:rooms){
                    String base=room.project.replaceFirst("(?:创新室|课室)$","");
                    if(!canonical(base).equals(canonical(project)))continue;
                    places.add(room.display(project));refs.add(room.source);
                }
                String teacher=teacherRow>0?g.at(teacherRow,c):"";
                if(!teacher.isEmpty())refs.add(b.name+" · "+g.ref(teacherRow,c)+" "+teacher);
                boolean lecture=time.matches("(?s).*每周四下午(?:安排|有|举办)?专题讲座.*")&&g.at(r,weekday).matches("(?:周|星期)?[四4]");
                if(lecture)refs.add(timeRef);
                add(date,project,plainNotes(places),teacher,lecture,plainNotes(refs));
            }
        }
        if(found){
            if(!time.isEmpty())addHours(time,timeRef);
            if(time.contains("安全课")){
                String safety=time.replaceFirst("(?s)^.*?[（(]","").split("[，,；;）)]")[0];
                note(safety+"（具体日期请核对班级通知）",timeRef);
            }
            if(!common.isEmpty())note(common,commonRef);
        }
    }
}
