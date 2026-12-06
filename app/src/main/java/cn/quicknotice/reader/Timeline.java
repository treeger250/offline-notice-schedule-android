package cn.quicknotice.reader;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Groups explicit fields inside sibling sections before the ordinary sentence ranking runs. */
final class Timeline {
    private static final String NUM="[一二三四五六七八九十百0-9]+";
    private static final Pattern HEADING=Pattern.compile("^(?:("+NUM+"[、．.])|([（(]"+NUM+"[）)]))\\s*(.{1,40}?)[:：]?$");
    private static final Pattern FIELD=Pattern.compile("^(时间|日期|时段|活动(?:时间|日期)|培训时间|检查时间|会议时间|提交时间|截止(?:时间|日期)?|(?:报名|提交|申报)截止(?:时间|日期)?|地点|场地|检查地点|集合地点|参加人员|对象|执行人|负责部门|参与人员|要求|任务|内容|工作内容|安排|负责人)[：:]\\s*(.+)$");
    private static final Pattern SHARED=Pattern.compile("^(?:(?:以上|以下|上述|下列|这)?(?:两|二|三|各|所有|全部|[0-9]+)(?:个)?(?:项|场|组|批|阶段|部门)(?:活动|培训|事项|工作)?(?:均|都|统一|共用|共同)(?:安排在|定于|于|在|时间(?:为|是)?|进行时间)?|统一时间|共同时间)[：:，,\\s]*(.+)$");
    private static final Pattern WHEN=Pattern.compile("\\d{1,4}[年月日号点时：:]|周[一二三四五六日天]|星期[一二三四五六日天]|明天|今天|待定|另行通知");
    private static final Pattern YEAR=Pattern.compile("(?:19|20)\\d{2}年");
    private static final Pattern CONTACT=Pattern.compile("^(?:负责人|联系人|联系方式|联系电话)[：:].*");
    private static final Pattern BULLET=Pattern.compile("^("+NUM+"[.．、]|[（(]"+NUM+"[）)])\\s*(.+)$");

    static final class Ref {
        final Summary.Page page;
        final String raw;
        int level;
        String heading="";
        String noteLabel="相关说明";
        boolean used;
        Ref(Summary.Page page,String raw) {
            this.page=page;this.raw=raw;
            Matcher h=HEADING.matcher(raw);
            if(h.matches() && !h.group(3).matches(".*[，。；！？：:].*")) {
                heading=h.group(3).trim();
                level=h.group(2)!=null?2:Character.isDigit(raw.charAt(0))?3:1;
            } else if (raw.matches("[\\p{IsHan}A-Za-z0-9（）()]{1,24}(?:组|部|阶段|批|班|培训|检查|申报|评审)[：:]")) {
                level=2;heading=raw.substring(0,raw.length()-1);
            }
        }
    }

    static final class Stage {
        final Ref heading;
        final List<Ref> evidence=new ArrayList<>();
        final List<List<Ref>> checklist=new ArrayList<>();
        final List<String> times=new ArrayList<>(), details=new ArrayList<>();
        String checklistLabel="检查清单",name;
        boolean uncertain;
        Stage(Ref heading){this.heading=heading;name=heading.heading;add(heading);}
        void add(Ref r){evidence.add(r);uncertain|=r.page.lowConfidence(r.raw);}
        String time(String year){
            String value=join(times,"；");
            return year.isEmpty()?value:value.replace(year,"");
        }
        String body(){return join(details," ");}
        void addDetail(Ref source){
            add(source);
            if(!name.equals("注意事项") || source.raw.matches(".*(?:若|如果|除非|否则|仅限|前提|但|例外|不得|未满).*")){
                details.add(source.raw);
                return;
            }
            StringBuilder core=new StringBuilder();
            Matcher clauses=Pattern.compile("[^，,。；;]+[，,。；;]?").matcher(source.raw);
            while(clauses.find()){
                String clause=clauses.group();
                if(clause.matches("(?:所有)?志愿者(?:需服从现场统一调度安排|按照实际工作时长计算志愿时长)[，,。；;]?")){
                    checklistLabel="其他说明";
                    checklist.add(java.util.Collections.singletonList(new Ref(source.page,clause)));
                }else core.append(clause);
            }
            if(core.length()>0)details.add(core.toString());
        }
    }

    final List<Stage> stages=new ArrayList<>();
    final List<Ref> contacts=new ArrayList<>(), notes=new ArrayList<>();
    final List<String> remaining=new ArrayList<>();
    String title="",year="";

    private static String join(List<String> values,String delimiter){
        StringBuilder s=new StringBuilder();
        for(String v:values){if(s.length()>0)s.append(delimiter);s.append(v);}
        return s.toString();
    }
    private static boolean temporal(String field){return field.matches(".*(?:时间|日期|时段|截止)$");}
    private static String date(String value){
        return value.replaceAll("(\\d+)日\\s*[—–－-]\\s*(\\d+)日","$1–$2日")
                .replaceAll("[（(]星期([一二三四五六日天])[）)]","（周$1）")
                .replaceAll("下午\\s*(1[2-8][:：]\\d{2})","$1");
    }
    private static boolean appendix(Ref r){
        return r.heading.matches(".*(?:清单|自查内容|检查内容|处置办法|处罚办法|联系方式)$");
    }
    private static boolean general(Ref r){
        return r.heading.matches("时间安排(?:和检查要求)?|具体安排|工作安排|日程安排|检查要求|培训安排|活动安排|分工安排");
    }
    private static boolean isContact(Ref r) {
        return CONTACT.matcher(r.raw).matches() && (!r.raw.startsWith("负责人") || r.raw.matches(".*\\d{3,}.*"));
    }
    private static void field(Stage stage,String key,String value) {
        if(temporal(key)) {
            if(value.matches(".*(?:星期|周)[一二三四五六日天].*") && value.matches(".*\\d{4}年.*"))
                stage.uncertain|=Summary.unclearTime(value,true);
            stage.times.add((key.matches("时间|日期|时段")?"":key+" ")+date(value));
        } else {
            String text=value;
            if(key.equals("要求") ||key.equals("内容")||key.equals("任务")||key.equals("工作内容")) {
                if(!stage.times.isEmpty())text=text.replaceFirst("^届时","");
                text=text.replace("会前往","将前往")
                        .replaceAll("对([^，。；]{1,22})的消防安全情况进行自查","自查$1的消防安全情况")
                        .replace("若发现安全隐患问题要立即进行整改","发现安全隐患须立即整改");
            } else text=key+"："+value;
            stage.details.add(text);
        }
    }

    static Timeline read(List<Summary.Page> pages) {
        List<Ref> lines=new ArrayList<>();
        for(Summary.Page page:pages)for(String raw:page.text.split("[\\r\\n]+")){
            String s=raw.trim();
            if(!s.isEmpty())lines.add(new Ref(page,s));
        }
        Timeline t=new Timeline();
        List<Integer> heads=new ArrayList<>();
        for(int i=0;i<lines.size();i++)if(lines.get(i).level!=0)heads.add(i);
        heads.add(lines.size());
        // A section marked obsolete must continue through the existing version-aware extractor.
        for(Ref r:lines)if(r.raw.matches(".*(?:已作废|已废止|不再执行|停止执行).*"))return null;
        for(int at=0;at+1<heads.size();) {
            int start=at;
            Ref first=lines.get(heads.get(at));
            if(appendix(first)||general(first)){at++;continue;}
            while(at+1<heads.size()){
                Ref head=lines.get(heads.get(at));
                if(head.level!=first.level || appendix(head)||general(head))break;
                at++;
            }
            if(at-start<2)continue;
            t.group(lines,heads,start,at);
        }
        if(t.stages.isEmpty())return null;
        t.supplements(lines);
        t.year=t.commonYear();
        Ref top=lines.get(0);
        String heading=top.raw.replaceFirst("^【","").replaceFirst("】$","");
        if(!top.used && heading.length()<=80 && heading.matches(".*(?:通知|通告|安排|公告|须知|方案|日程)$")){
            t.title=heading;
            Matcher quoted=Pattern.compile("^关于(.*?)[“「](.+)[”」](?:的)?通知$").matcher(heading);
            if(quoted.matches())t.title=quoted.group(1)+quoted.group(2);
            top.used=true;
        }
        Map<Summary.Page,StringBuilder> rest=new LinkedHashMap<>();
        for(Summary.Page p:pages)rest.put(p,new StringBuilder());
        for(Ref r:lines)if(!r.used && !general(r) && !(r.raw.matches("^(?:为|根据|按照).{0,500}通知如下[：:]$")
                && !r.raw.matches(".*(?:截止|务必|需于|须于|必须|不得|请于).*")))
            rest.get(r.page).append(r.raw).append('\n');
        for(StringBuilder s:rest.values())t.remaining.add(s.toString());
        return t;
    }

    private void group(List<Ref> lines,List<Integer> heads,int start,int end){
        List<Stage> group=new ArrayList<>();
        Ref shared=null;
        int pre=heads.get(start)-1;
        if(pre>=0 && !lines.get(pre).used && !lines.get(pre).raw.matches("^(?:以上|上述).*")
                && sharedTime(lines.get(pre))!=null)shared=lines.get(pre);
        int timeCount=0;
        for(int i=start;i<end;i++){
            Stage stage=new Stage(lines.get(heads.get(i)));
            group.add(stage);
            for(int n=heads.get(i)+1;n<heads.get(i+1);n++){
                Ref r=lines.get(n);
                if(isContact(r))break;
                if(sharedTime(r)!=null){
                    if(r.raw.matches("^(?:以下|下列).*") || i!=end-1 || shared!=null)return;
                    shared=r;continue;
                }
                Matcher m=FIELD.matcher(r.raw);
                if(m.matches()){
                    stage.add(r);field(stage,m.group(1),m.group(2));
                    if(temporal(m.group(1)))timeCount++;
                }else if(!r.raw.matches(".*(?:见下图|见附图).*")){
                    stage.addDetail(r);
                }
            }
        }
        if(timeCount==0 && shared==null)return;
        // Require recognizable scheduling fields, rather than promoting an arbitrary numbered list.
        boolean partialShared=shared!=null && ((shared.raw.matches("^(?:以上|以下|上述|下列|这)?[两二2].*") && group.size()!=2)
                || (shared.raw.matches("^(?:以上|以下|上述|下列|这)?[三3].*") && group.size()!=3));
        if(partialShared){
            Stage unresolved=new Stage(shared);
            unresolved.name="时间归属待核对";unresolved.uncertain=true;
            unresolved.times.add(date(sharedTime(shared)));
            unresolved.details.add("此时间只适用于部分事项，原文未说明具体对应哪几项。");
            for(Stage stage:group)unresolved.add(stage.heading);
            group.add(unresolved);
        }else if(shared!=null){
            String when=date(sharedTime(shared));
            for(Stage s:group){
                if(s.times.isEmpty())s.times.add(when);
                else if(!s.times.contains(when)){
                    for(String local:s.times)if(!local.matches(".*(?:提交|报名|申报|截止).*"))s.uncertain=true;
                    s.times.add(0,"统一时间 "+when);
                }
                s.add(shared);
            }
            shared.used=true;
        } else if(timeCount==1 && group.get(group.size()-1).times.size()==1) {
            Stage last=group.get(group.size()-1);
            Ref tail=last.evidence.get(last.evidence.size()-1);
            Matcher m=FIELD.matcher(tail.raw);
            if(m.matches() && temporal(m.group(1)) && (m.group(1).equals("时间")||m.group(1).equals("日期"))) {
                List<String> names=new ArrayList<>();
                Stage ambiguous=new Stage(group.get(0).heading);
                ambiguous.evidence.clear();
                for(Stage s:group){
                    names.add(s.heading.heading);
                    for(Ref r:s.evidence)ambiguous.add(r);
                    if(!s.details.isEmpty())ambiguous.details.add(s.heading.heading+"："+s.body());
                }
                ambiguous.details.add("此时间对应哪项安排，原文未说明："+join(names,"、")+"。");
                ambiguous.times.addAll(last.times);
                ambiguous.name="时间归属待核对";
                ambiguous.uncertain=true;
                group.clear();group.add(ambiguous);
            }
        }
        for(Stage s:group){for(Ref r:s.evidence)r.used=true;stages.add(s);}
    }
    private static String sharedTime(Ref r){
        Matcher m=SHARED.matcher(r.raw);
        return m.matches()&&WHEN.matcher(m.group(1)).find()?m.group(1):null;
    }
    private void supplements(List<Ref> lines){
        for(int i=0;i<lines.size();i++){
            Ref r=lines.get(i);
            if(isContact(r)){contacts.add(r);r.used=true;continue;}
            if(r.raw.matches(".*(?:见下图|见附图|见原通知附图).*")){
                notes.add(r);r.used=true;
                if(i>0 && lines.get(i-1).heading.matches(".*(?:处置办法|处罚办法)")){
                    r.noteLabel=lines.get(i-1).heading;lines.get(i-1).used=true;
                }
            }
            if(!r.heading.matches(".*(?:清单|检查内容|自查内容)$"))continue;
            Stage owner=null;
            String topic=r.heading.replaceFirst("(?:清单|内容)$","");
            for(Stage s:stages){
                if(topic.length()<2)continue;
                String key=topic.substring(topic.length()-2);
                if(key.matches("检查|工作|事项") && !s.heading.heading.contains(topic) && !topic.contains(s.heading.heading))continue;
                if(!s.heading.heading.contains(key))continue;
                if(owner!=null){owner=null;break;}owner=s;
            }
            if(owner==null)continue;
            int n=i+1;
            if(n<lines.size() && lines.get(n).raw.matches("^(?:依照|依据|根据)《.*[：:]$"))n++;
            int first=n;
            List<Ref> entry=null;
            while(n<lines.size()){
                Ref next=lines.get(n);
                if(next.level==1 || isContact(next))break;
                if(BULLET.matcher(next.raw).matches()){
                    entry=new ArrayList<>();owner.checklist.add(entry);
                }else if(entry==null || next.level!=0 || entry.get(entry.size()-1).raw.matches(".*[。；;！？]$"))break;
                entry.add(next);n++;
            }
            if(n==first)continue;
            owner.checklistLabel=topic.endsWith("自查")?"自查清单":r.heading;
            for(int k=i;k<n;k++)lines.get(k).used=true;
        }
    }
    private String commonYear(){
        String common="";
        for(Stage s:stages)for(String time:s.times){
            Matcher m=YEAR.matcher(time);
            if(!m.find())return "";
            if(common.isEmpty())common=m.group();
            if(!common.equals(m.group()) || m.find())return "";
        }
        return common;
    }
}
