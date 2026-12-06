package cn.quicknotice.reader;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Extractive by design: every item has a verbatim source sentence and a page. */
final class Summary {
    static final class Page {
        final int number;
        final String text;
        final boolean ocr;
        final String warning;
        final List<String> lowLines;
        Page(int number, String text, boolean ocr, String warning) {
            this(number,text,ocr,warning,Collections.emptyList());
        }
        Page(int number, String text, boolean ocr, String warning, List<String> lowLines) {
            this.number = number; this.text = text; this.ocr = ocr; this.warning = warning;
            this.lowLines = new ArrayList<>(lowLines);
        }
        boolean lowConfidence(String evidence) {
            if (evidence.isEmpty()) return false;
            for (String line : lowLines) {
                if (!line.isEmpty() && (line.contains(evidence) || evidence.contains(line))) return true;
            }
            return false;
        }
    }
    static final class Item {
        final String label;
        final Page page;
        boolean review, earlier, locationConflict;
        private final Set<String> sources = new LinkedHashSet<>();
        private final Set<String> details = new LinkedHashSet<>();
        Item(String label, Page page, boolean review) {
            this.label = label;
            this.page = page;
            this.review = review;
        }
        String line() { return join(details, " "); }
        String quote() { return join(sources, "\n"); }
    }
    private static String join(Set<String> parts, String separator) {
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (out.length() > 0) out.append(separator);
            out.append(part);
        }
        return out.toString();
    }
    String title = "通告要点";
    private String actionTitle="";
    Timeline timeline;
    final List<Item> items = new ArrayList<>();
    final List<Item> moreItems = new ArrayList<>();
    final List<Item> unassignedTimes = new ArrayList<>();
    final List<String> warnings = new ArrayList<>();
    boolean archiveBoundaryUnknown;
    private static final Pattern ACTION = Pattern.compile("报名|填报|报送|提交|上交|交回|交给|交至|送交|递交|补交|上传|填写|发送|报备|反馈|签字|签署|签收|领取|缴|支付|办理|申请|预约|登记|注册|确认|联系|参加|参会|出席|签到|报到|集合|培训|考试|携带|附上|准备|打印|出示|完成|回复|转发|归还|撤回|核对|查收|下载|投递|值班|停水|停电|停课|暂停|恢复|关闭|开放|调整|取消|延期|改为|延至|改期|变更|延长|无需|免[交缴]|禁止|不得|务必|须|请|到场|考勤|着装|穿着|身着|举行|举办|必须|方可|方能|失效");
    private static final Pattern FIELD = Pattern.compile("^(?:[一二三四五六七八九十0-9]+[、.．)）]\\s*)?(?:适用对象|参加人员|参与对象|面向|对象|范围|人员|时间|日期|地点|地址|材料|方式|入口|联系人|电话|网址|费用|附件|截止|备注|注意事项|主题|要求|安排)[：:\\s]");
    private static final Pattern AUDIENCE = Pattern.compile("^(?:各(?:位|班|部|科|院|系|年级|单位|组)|全体|所有|仅限|凡是|面向|限于|适用对象|参加人员|参与对象|对象[：:])");
    private static final Pattern DATE = Pattern.compile("(?:\\d{1,4}[-/.年])?\\d{1,2}(?:月|[-/.])\\d{1,2}(?:日|号)?|(?:下|本|上)?(?:周|星期|礼拜)[一二三四五六日天]|今[天晚]|明[天早晚]|后天|\\d{1,2}[日号]");
    private static final Pattern CLOCK = Pattern.compile("\\d{1,2}[:：点时]\\d{0,2}");
    private static final Pattern HEADING = Pattern.compile("^(?:[（(]?[一二三四五六七八九十0-9]+[）)、.．]\\s*)?.{1,18}[：:]$");
    private static final Pattern TITLE = Pattern.compile("通知|通告|公告|安排|须知|指南|方案|提醒");
    private static final Pattern TIME_WORD = Pattern.compile("截止|截至|之前|以前|届时|当天|工作日|即日起|上午|下午|晚上");
    private static final Pattern CONDITION = Pattern.compile("^(?:仅|只限|如未|如有|若|否则|逾期|超期|除外|除非|其中|未按|已办理|不再|不接受|不可|不予|不需要|不必|以此|以最新|凭)");
    private static List<String> statements(String line) {
        List<String> result=new ArrayList<>();
        for (String sentence : line.split("(?<=[。！？；;])")) {
            int split = Math.max(sentence.indexOf('，'),sentence.indexOf(','));
            if (split>0) {
                String a=sentence.substring(0,split), b=sentence.substring(split+1);
                if (EXAM_CODE.matcher(a).lookingAt() && EXAM_CODE.matcher(b.trim()).lookingAt()
                        && has(CLOCK,a) && has(CLOCK,b)) {
                    result.add(a); result.add(b); continue;
                }
                // Separate independent dated instructions only. Changes and alternatives stay intact.
                if (ACTION.matcher(a).find() && ACTION.matcher(b).find()
                        && DATE.matcher(a).find() && DATE.matcher(b).lookingAt()
                        && !sentence.matches(".*(?:原定|延期|取消|改为|更改|调整|仅|若|如|除|则|或者|备选).*")) {
                    result.add(a); result.add(b); continue;
                }
            }
            result.add(sentence);
        }
        return result;
    }
    private static boolean multiple(Pattern p, String s) {
        Matcher m = p.matcher(s); return m.find() && m.find();
    }
    private static final Pattern SIGNATURE_DATE = Pattern.compile("(?:\\d{4}\\s*[年./-]\\s*\\d{1,2}\\s*[月./-]\\s*\\d{1,2}\\s*日?|[〇零一二三四五六七八九十]{4}年[一二三四五六七八九十]+月[一二三四五六七八九十]+日)[。.]?");
    private static final Pattern ORGANIZATION = Pattern.compile("[\\p{IsHan}、（）()与及\\s]{2,80}(?:委员会|学生会|办公室|工作组|团委|学院|教务处|组织部|秘书处|组委会|学校)[。]?");
    private static final Pattern ISSUE_RELATIVE = Pattern.compile("(?:自|从)?(?:本?通知(?:发布|下发|印发)|发布|印发|发文|下发)(?:之日|当日|日起|日内)");
    private static final Pattern GREETING = Pattern.compile("^(?:各院[（(]系[）)]|各学院|各位考生|(?:各位|亲爱的|尊敬的)(?:同学们?|老师们?|师生|家长们?|同事们?))(?:[、，,]\\s*(?:各位考生|各位同学|各位老师))*[，,:：！!\\s]+");
    private static final Pattern SALUTATION = Pattern.compile("^(?:各院[（(]系[）)]、)?各位考生[：:]?$");
    private static final String META_DATE = "\\d{4}[-./年]\\d{1,2}[-./月]\\d{1,2}日?(?:\\s+\\d{1,2}:\\d{2}(?::\\d{2})?)?";
    private static final Pattern WEB_DATE = Pattern.compile("(?:发布时间|发布日期|发文时间)\\s*[：:]\\s*("+META_DATE+")");
    private static final Pattern WEB_META = Pattern.compile("(?:通知[美类]型|通知类别)\\s*[：:]\\s*[^，,；;。\\s：:]{1,16}?通知|来源\\s*[：:]\\s*[^，,；;。\\s：:]{1,25}?(?:学院|生院|办公室|教务处|中心|学校|委员会)(?:网站)?|"+WEB_DATE.pattern()+"|(?:访问量|浏览量|点击量)\\s*[：:]\\s*\\d+");
    private static final Pattern INTRO = Pattern.compile("^(?:根据|按照|为贯彻|为做好|为确保|现将|现就).{0,360}?(?:通知|说明|安排|要求|事项)如下[：:。]?");
    private static final Pattern EXAM_CODE = Pattern.compile("CET\\s*[-－]?\\s*[46](?!\\d)|(?:英语)?[四六]级",Pattern.CASE_INSENSITIVE);
    private static final Pattern EXAM_SLOT = Pattern.compile(
            "^CET\\s*[-－]?\\s*([46])\\s*考试时间(?:为|[：:])?\\s*(\\d{4}年\\d{1,2}月\\d{1,2}日)"
            +"\\s*[（(](?:星期|周)([一二三四五六日天])[）)]\\s*(上午|下午|晚上)?\\s*"
            +"((\\d{2}):\\d{2}–\\d{2}:\\d{2})[。.]?$",Pattern.CASE_INSENSITIVE);
    private static final Pattern CALENDAR_DAY = Pattern.compile("(\\d{4})年(\\d{1,2})月(\\d{1,2})日\\s*[（(]?\\s*(?:星期|周)([一二三四五六日天])\\s*[）)]?");
    private static final Pattern HARD_RULE = Pattern.compile("截止|截至|逾期|不得入|禁止入|停止入|禁止进|不得进|方可入|不[予得]进场|不准入|不能入|无法入|不允许入|禁止携带|迟到.{0,10}(?:禁|不)|(?:之前|[日号分点时]|\\d)前.{0,20}(?:打印|报名|提交|上传|报到|进场|入场)");
    private static final Pattern EXEMPTION = Pattern.compile("无需|无须|免[交缴予]|除外|不必|不用|除.{1,16}外");
    private static final Pattern CONTINUATION = Pattern.compile("^(?:否则|逾期|超期|其中|但|除外|未按(?:时|要求)|(?:已.{1,16}(?:人员|考生|同学|者)|已提交|已登记).{0,12}(?:无需|不必|免)|除.{1,16}外)");
    private static final Pattern SECTION = Pattern.compile("^[一二三四五六七八九十]+[、．.]\\s*(.{1,24})[：:]?$");
    private static final Pattern COLON_FIELD = Pattern.compile("^([^：:，,。；;\\d]{1,12})[：:]\\s*(.+)$");
    private static final Pattern TIMESTAMP = Pattern.compile("(?<!\\d)([01]?\\d|2[0-3])\\s*[:：]\\s*([0-5]\\d)(?!\\d)");
    private static final Pattern DATE_RANGE = Pattern.compile("(?:"+DATE.pattern()+")\\s*(?:至|到|[-–—~～])\\s*(?:"+DATE.pattern()+")");
    private static final Pattern CLOCK_RANGE = Pattern.compile("(\\d{2}:\\d{2})\\s*[-–—－~～至到]+\\s*(\\d{2}:\\d{2})");
    private static final Pattern SUBJECT = Pattern.compile("(?:\\d{2,4}\\s*级[、，,和及\\s]*)+(?:全体|所有)?(?:本科生|研究生|学生|同学)");
    private static final Pattern ROLE = Pattern.compile("(?:各班(?:级)?|各组|各部门)(?=自行|负责|需|应|须|无需|不用|请|统一)");
    private static final Pattern LABELLED_EVENT = Pattern.compile("(?:开幕式|闭幕式|报到|签到|报名|考试|集合|彩排|会议|班会|例会|答疑|面试|培训|活动|上课|放学|入场|离场)");
    private static final Pattern ADMIN_FIELD = Pattern.compile("参加对象|参与对象|适用对象|考勤要求|时间安排|仪式简化|着装规范|着装要求");
    private static final Pattern ISSUED_LABEL = Pattern.compile("^(?:发文日期|落款日期|印发日期|发布日期)[：:]\\s*");
    private static final Pattern EVENT_UPDATE = Pattern.compile("^原定于([^，。]{2,24}?(?:日|号))在([^，。]{2,35}?)(?:举办|举行)的[^，。]{2,65}?(?:赛程|日程)安排有所调整[，,](.+)$");
    private static final Pattern CHAT = Pattern.compile("^([^：:，。\\s]{1,16})\\s+\\d{1,2}[：:]\\d{2}[：:]\\s*(.+)$");
    private static final Pattern TEAM = Pattern.compile("^[\\p{IsHan}A-Za-z0-9]{1,12}(?:组|部|科|处|团队|小队|班)$");
    private static final Pattern UPDATE = Pattern.compile("^(?:现|统一|时间)?(?:改到|改为|调整至|改在|改至|延至|延期至|推迟到|提前到)");
    private static final Pattern DECISION = Pattern.compile("^(?:结论|决定|决议|已确定|待办|行动项|分工)[：:]|负责(?:于|在|对接|跟进|整理|汇总|送交)|.{1,12}负责.{1,30}(?:前|发给|交给)");
    private static final Pattern QUALIFIER = Pattern.compile("仍按.{0,15}(?:执行|办理|报销)|正常(?:供水|供电|上课)|^适用范围(?:为|是)|^(?:文件名格式|命名格式|提交格式|适用范围)[：:]|^(?:本项|此项|本次).{0,12}适用于");
    private static final Pattern BACKGROUND_HEADING = Pattern.compile("^(?:[一二三四五六七八九十0-9]+[、.．]\\s*)?(?:.{0,8}背景|资料用途|档案目录|版本沿革|字段说明|归档记录)[：:]?$");
    private static final Pattern CHATTER = Pattern.compile("^(?:[^：:，。]{1,12}[：:]\\s*)?(?:(?:好的|收到|谢谢|辛苦了|辛苦啦|感谢|明白了)[，,！!。\\s]*)+$|^(?:[^：:，。]{1,12}[：:]\\s*)?(?:上次|昨天|之前).{0,24}(?:照片|视频)(?:拍得|拍的|真|很|太).{0,6}[。！!]?$");
    private static final Pattern ARCHIVE = Pattern.compile("^(?:[一二三四五六七八九十0-9]+[、.．]\\s*)?(?:旧版|原有|历史|原|往期|旧)(?:流程|规定|安排|要求|办法|版本|标准)[ （(：:]*(?:仅供归档|(?:仅供(?:归档|参考)[、，, ]*)?(?:已?作废|已?废止|不再执行|停止执行))[）)。：: ]*$");
    private static final Pattern ACTIVE_SECTION = Pattern.compile("^(?:[一二三四五六七八九十0-9]+[、.．]\\s*)?(?:(?:本期|本次|现行|新版|最新|新|当前)(?:执行|办理|实施)?(?:流程|规定|安排|要求|办法|标准)|其他事项|其它事项|补充事项)[：:]?$");

    // Attribute a cancellation only to an unambiguous earlier message by the same speaker.
    private static boolean markEarlier(List<Item> prior, String correction) {
        Matcher event = LABELLED_EVENT.matcher(correction), date = DATE.matcher(correction);
        if (!event.find() || !date.find()) return true;
        List<Item> matches=new ArrayList<>();
        for (Item item : prior) {
            String previous=item.line();
            if (previous.contains(date.group()) && previous.contains(event.group())) {
                matches.add(item);
            }
        }
        // Unqualified calendar entries can move to history. Distinct teams or named meetings stay visible.
        boolean sameEvent = correction.matches("(?:更正[，,:：]?)?"+Pattern.quote(date.group())+"(?:的)?"
                +Pattern.quote(event.group())+"(?:现已|已)?取消[。.!！]?");
        if (sameEvent && matches.size()==1 && matches.get(0).line().matches("(?:本|下)?"+Pattern.quote(date.group())
                +"(?:上午|下午|晚上)?(?:\\d{1,2}:\\d{2})?(?:在[\\p{Alnum}教学楼室线上线下]{1,18})?"
                +"(?:开|召开|举行)?"+Pattern.quote(event.group())+"[。.!！]?")) {
            matches.get(0).earlier=true;
            return false;
        }
        for (Item item:matches) item.review=true;
        return !matches.isEmpty();
    }
    private static boolean has(Pattern pattern, String text) { return pattern.matcher(text).find(); }

    private static boolean shortAppointment(Page page) {
        String s=page.text.trim();
        if (page.ocr || s.length()>120 || s.split("[。！；;\\n]+").length>3) return false;
        return has(DATE,s) && has(TIMESTAMP,s) && !multiple(TIMESTAMP,s)
                && (has(ACTION,s) || has(LABELLED_EVENT,s) || s.matches("(?s).*(?:碰头|见面|会合|等你|约在|面谈).*"))
                && s.matches("(?s).*(?:[室楼馆门站厅场]|线上|线下).*")
                && !s.matches("(?s).*(?:[？?]|访问量|通知类型|如下|作废|群聊记录).*");
    }

    private static String formatTimes(String s) {
        Matcher m = TIMESTAMP.matcher(s);
        StringBuffer formatted = new StringBuffer();
        while (m.find()) {
            String clock = String.format(Locale.ROOT, "%02d:%s", Integer.parseInt(m.group(1)), m.group(2));
            m.appendReplacement(formatted, clock);
        }
        m.appendTail(formatted);
        return CLOCK_RANGE.matcher(formatted).replaceAll("$1–$2");
    }

    private static String concise(String s) {
        Matcher field = COLON_FIELD.matcher(s);
        if (field.matches() && ADMIN_FIELD.matcher(field.group(1)).matches()) s = field.group(2);
        s = s.replaceFirst("^(?:经[^，,。]{1,18}统筹安排|为便于统计|为方便办理)[，,](?!(?:如|若))", "")
             .replaceFirst("[，,](?:展现良好精神风貌|望周知|特此通知)[。！!]?$","。");
        Matcher update = EVENT_UPDATE.matcher(s);
        if (update.matches()) s = "原定于"+update.group(1)+"在"+update.group(2)+"举行。"+update.group(3);
        s=formatTimes(s).replaceFirst("[；;]$","。");
        Matcher slot=EXAM_SLOT.matcher(s);
        if(slot.matches()){
            int hour=Integer.parseInt(slot.group(6));
            String period=slot.group(4);
            if(period==null || ("上午".equals(period)?hour<12:hour>=12))
                return ("4".equals(slot.group(1))?"英语四级（CET4）":"英语六级（CET6）")
                        +"｜"+slot.group(2)+"（周"+slot.group(3)+"）"+slot.group(5);
        }
        return s;
    }

    private static String audienceKey(String s) {
        Matcher m = SUBJECT.matcher(s);
        if (!m.find()) return "";
        return m.group().replaceAll("(?<!\\d)(?:19|20)(\\d{2})(?=\\s*级)", "$1")
                .replaceAll("[\\s、，,和及]", "");
    }

    static boolean unclearTime(String brief, boolean attributed) {
        if (!attributed || brief.matches(".*(?:待定|备选|待确认|另行通知).*")) return true;
        if (brief.matches(".*(?:延期至|改为|延至).*")) return false;
        Matcher calendar = CALENDAR_DAY.matcher(brief);
        StringBuffer dates = new StringBuffer();
        while (calendar.find()) {
            Calendar day = new GregorianCalendar();
            day.setLenient(false);
            day.set(Integer.parseInt(calendar.group(1)), Integer.parseInt(calendar.group(2))-1,
                    Integer.parseInt(calendar.group(3)));
            try {
                int expected = "日一二三四五六".indexOf(calendar.group(4).replace("天","日"))+1;
                if (day.get(Calendar.DAY_OF_WEEK) != expected) return true;
            } catch (IllegalArgumentException invalidDate) { return true; }
            calendar.appendReplacement(dates,calendar.group(1)+"年"+calendar.group(2)+"月"+calendar.group(3)+"日");
        }
        calendar.appendTail(dates);
        brief = dates.toString();
        if (multiple(DATE,brief) && !has(DATE_RANGE,brief) && !brief.contains("分别")) return true;
        String slots = CLOCK_RANGE.matcher(brief).replaceAll("00:00");
        if (!multiple(CLOCK,slots)) return false;
        if (brief.matches(".*(?:或者|或|任选).*")) return true;
        // In a list of named sessions, verify attribution independently for each time slot.
        for (String clause : slots.split("[，,、；;]")) {
            if (has(CLOCK,clause) && (multiple(CLOCK,clause) || !has(LABELLED_EVENT,clause))) return true;
        }
        return false;
    }

    private static final String STATUS_WORDS="最终决定|最终决议|正式决定|补充更正|场地更新|地点更新|场地变更|教室调整|更正|讨论方案|拟议方案|备选方案|提议";
    private static final Pattern STATUS=Pattern.compile("^("+STATUS_WORDS+")(?:(?:[：:]\\s*)(.*)|$)");
    private static final Pattern WRITTEN_DECISION=Pattern.compile("^(?:经(?:讨论|研究|审议)[，,])?(?:最终决定|经研究决定|正式决定)[，,]?(?=(?:于|从|将|在|按|维持|取消|推迟|延期|暂停|恢复|照常|如期|(?:本|下)?周|[0-9]))(.+)$");
    private static final Pattern STATUS_BREAK=Pattern.compile("(?<=[。；！？;])\\s*(?=(?:"+STATUS_WORDS+")[：:])");
    private static final Pattern RETIRED_ROOM=Pattern.compile("(?i)(?<![a-z0-9])([a-z]+[0-9]{2,5})(?:教室)?(?:不用去|不再使用|取消使用)");
    private static final Pattern EVENT_TIME=Pattern.compile("(?:"+DATE.pattern()+")(?:上午|下午|晚上)?\\s*[0-9]{1,2}(?:[：:][0-9]{2}|[点时](?:[0-9]{1,2}分?)?)");
    private static final Pattern ROOM_CHANGE=Pattern.compile("^(?:本|下)?(?:周[一二三四五六日天]|星期[一二三四五六日天])(?:的)?([^，,。：:]{2,25}?)(?:地点)?(?:现)?(?:改在|改至|调整至|更改为)");
    private static final Pattern DEADLINE=Pattern.compile("(?:"+DATE.pattern()+")(?:清晨|早上|上午|中午|午休|下午|傍晚|晚上|下班|放学)?(?:\\s*\\d{1,2}[：:点时]\\d{0,2})?(?:之?前|截止)|(?:截止(?:到|至|时间[：:])?|截至)(?:"+DATE.pattern()+")");
    private static boolean proposal(String label){return label.equals("讨论方案") || label.equals("拟议方案") || label.equals("备选方案") || label.equals("提议");}
    private static boolean decisionLabel(String label){return label.equals("最终决定") || label.equals("最终决议") || label.equals("正式决定");}
    private static boolean correction(String label){return label.equals("更正") || label.equals("补充更正") || label.equals("地点变更") || label.equals("场地更新") || label.equals("地点更新") || label.equals("场地变更") || label.equals("教室调整");}

    // Only retire an old location with an explicit old room, matching day and named event.
    private void applyRoomCorrection(Item change,String body){
        Matcher event=ROOM_CHANGE.matcher(body),room=RETIRED_ROOM.matcher(body),day=DATE.matcher(body);
        if(change.review || body.matches(".*(?:如果|若|如遇|一旦|除非|尚未|拟定|备选|待确认|[？?]).*") || !event.find() || !room.find() || !day.find())return;
        Pattern exactRoom=Pattern.compile("(?i)(?<![a-z0-9])"+Pattern.quote(room.group(1))+"(?![a-z0-9])");
        List<Item> matches=new ArrayList<>();
        for(Item item:items){
            if(item==change || item.earlier || item.page!=change.page || item.details.size()!=1)continue;
            String prior=item.line();
            Matcher previousDay=DATE.matcher(prior);
            if(previousDay.find() && previousDay.group().equals(day.group()) && prior.contains(event.group(1)) && has(exactRoom,prior))
                matches.add(item);
        }
        for(Item old:matches){
            String prior=old.line();
            if(matches.size()!=1 || old.review || multiple(DATE,prior) || prior.matches(".*(?:若|如果|仅|限于|[班组队批]|另有|分别|备选).*")){
                old.review=true;
                continue;
            }
            // Preserve requirements from the old sentence, such as what registered students must bring.
            Matcher independent=Pattern.compile("[，,；;](.{0,28}?(?:请|须|务必|需)(?:携带|带上|准备|出示|提交).*)").matcher(prior);
            Matcher when=EVENT_TIME.matcher(prior);
            Set<String> retained=new LinkedHashSet<>();
            if(has(CLOCK,prior)){
                if(!when.find() || !body.contains("时间不变") || multiple(CLOCK,prior)){
                    old.review=true;
                    continue;
                }
                retained.add(event.group(1)+"｜"+when.group()+"（更正说明时间不变）");
            }
            if(independent.find() && !has(exactRoom,independent.group(1)))retained.add(independent.group(1));
            else if(prior.matches(".*[，,；;].*")){old.review=true;continue;}
            if(retained.isEmpty())old.earlier=true;
            else {old.details.clear();old.details.addAll(retained);old.sources.add(change.quote());}

        }
    }
    // Resolve a named Chinese venue only when the old sentence has a single named event,
    // the new venue is explicit, and the notice expressly keeps the time.
    private static final Pattern OLD_VENUE=Pattern.compile("^((?:"+DATE.pattern()+")(?:早上|上午|中午|下午|晚上)?(?:\\s*\\d{1,2}[：:]\\d{2})?)(?:的)?([^，,。；;]{2,24}?)(?:原定在|安排在|定于在|定在|在)([^，,。；;]{1,24}?(?:室|厅|馆|教室))(?:举行|进行)?(?:[，,](.+?))?[。；;]?$");
    private static final Pattern NEW_VENUE=Pattern.compile("^([^，,。；;：:]{2,24}?)(?:当天|当日|本次)?(?:临时)?(?:借用|改用|移至|改在|改至|换至|调整到|调整至)([^，,。；;]{1,24}(?:室|厅|馆))(?=[，,。；;]|$)");
    private static final Pattern TENTATIVE=Pattern.compile("若|如果|一旦|可能|备选|暂拟|拟将|建议|尚待|待定|是否|视情况|[？?]");
    private void linkNamedVenue(Item change,String payload){
        Matcher next=NEW_VENUE.matcher(payload);
        if(change.review || has(TENTATIVE,payload) || !next.find())return;
        String subject=next.group(1);
        List<Item> prior=new ArrayList<>();
        for(Item item:items){
            if(item==change || item.earlier || item.page!=change.page || item.details.size()!=1 || proposal(item.label))continue;
            Matcher old=OLD_VENUE.matcher(item.line());
            if(old.matches() && old.group(2).equals(subject) && !old.group(3).equals(next.group(2)))prior.add(item);
        }
        if(prior.isEmpty())return;
        boolean sameTime=false;
        for(String clause:payload.split("[，,。；;]")){
            if(clause.trim().matches("(?:开始时间|上课时间|时间)(?:照旧|不变|不作调整|不变动)"))sameTime=true;
        }
        if(payload.matches(".*(?:另行通知|另行确认|尚未确定|仍未确定|以.+为准).*"))sameTime=false;
        if(prior.size()!=1 || !sameTime || prior.get(0).review || has(TENTATIVE,prior.get(0).line())){
            change.review=true;
            for(Item item:prior)item.review=true;
            return;
        }
        Item item=prior.get(0);
        Matcher old=OLD_VENUE.matcher(item.line());
        old.matches();
        // Keep exact wording of all independent requirements. If a clause refers back to
        // the old venue, show the ambiguity rather than carrying it over as a current duty.
        String tail=old.group(4);
        if(tail!=null && (!tail.matches("(?:请|务必|须|需|各位|所有|参加者|参会者).*")
                || tail.contains(old.group(3)) || tail.matches(".*(?:原教室|原地点|该室|在此).*"))){
            item.review=true;change.review=true;return;
        }
        change.sources.add(item.quote());
        change.details.add("沿用时间："+old.group(1));
        if(tail!=null)change.details.add(tail);
        item.earlier=true;
    }

    private static final Pattern SUGGESTION=Pattern.compile("^(?:[^，,。；;：:]{1,16})?(?:提议|提出建议|建议将|建议把)(?!权|人[员为]|征集|已经|已被|未获|未被).{2,}");
    // A rejection must be an assertion, never a hypothetical, question or double negative.
    private static final Pattern REJECTION=Pattern.compile("^(?:(?:经讨论|经表决)[，,])?(?:(?:会上|会议|评审会|委员会|各方)?(?:没有|未(?:予)?|不予)(?:采纳|通过|批准)(?:这一|这个|此项|该|上述|这项)?(?:建议|提案|方案|提议)|(?:这个|这一|该|此项|上述|这项)(?:建议|提案|方案|提议)(?:没有通过|未获(?:批准|通过)|未被采纳|已被否决|被否决))[。；;]?$");
    private static final Pattern OUTCOME=Pattern.compile("仍按|仍定于|维持原|照常|按原计划|如期|尚未确定|另行通知|仍未确定");
    private static final String NUMBER="[零〇一二两三四五六七八九十百千万点0-9０-９]+(?:[.．][0-9]+)?";
    private static final Pattern MEASUREMENT=Pattern.compile("(?:由|从)\\s*"+NUMBER+"[^，,。；;]{0,10}?(?:降至|降到|下降到|减少至|缩短至|升到|升至|增至|增加到|提高到|增长至|提升至)\\s*"+NUMBER);
    private static final Pattern RESULT_SCOPE=Pattern.compile("(?:样本|统计|调查|数据|结论|试点|观察)(?:范围)?(?:仅|只|限于|来自|覆盖)|仅覆盖|只覆盖|不代表|不能推及|不可推广|尚未参与|仅限于");
    private static final Pattern RESULT_CONTEXT=Pattern.compile("持平|无明显变化|保持不变");
    private static final Pattern FORECAST=Pattern.compile("预计|预测|目标|力争|争取|有望|拟将|计划将|预期|预算|假设|如果|一旦|若|可能");
    private static Item quoted(Summary out,Page page,String label,String sentence){
        Item item=new Item(label,page,page.lowConfidence(sentence));
        item.sources.add(sentence);
        item.details.add(sentence);
        out.items.add(item);
        return item;
    }
    private static String withoutStop(String s){return s.replaceFirst("[。；;！!]+$","").trim();}
    // Only compare independently stated, unconditional event locations with the same day, time and name.
    private static final Pattern EVENT_PLACE=Pattern.compile("^((?:本|下)?(?:周|星期)[一二三四五六日天](?:(?:上午|下午|晚上)?(?:[0-9]{1,2}[：:][0-9]{2})?)?)([^，,。；：:]{1,20}?(?:答疑|考试|讲座|培训|班会|例会|会议|面试))(?:(?:地点)?(?:安排在|定在|在|为)|地点[：:])(?:[^，,。；：:]{0,14}?)([A-Za-z]+[0-9]{2,5})(?:教室)?(?:举行|进行)?[。；;]?$");
    private String flagUnresolvedPlaces(){
        Map<List<Object>,List<Item>> byEvent=new LinkedHashMap<>();
        Map<List<Object>,Set<String>> places=new LinkedHashMap<>();
        for(Item item:items){
            if(item.earlier || item.review || item.details.size()!=1)continue;
            Matcher event=EVENT_PLACE.matcher(item.line());
            if(!event.matches() || item.line().matches(".*(?:如果|若|如遇|分别|备选|原定|原计划|提议|拟在).*"))continue;
            List<Object> key=java.util.Arrays.asList(item.page,event.group(1),event.group(2));
            if(!byEvent.containsKey(key)){byEvent.put(key,new ArrayList<>());places.put(key,new LinkedHashSet<>());}
            byEvent.get(key).add(item);
            places.get(key).add(event.group(3).toUpperCase(Locale.ROOT));
        }
        String hint="";
        for(Map.Entry<List<Object>,Set<String>> group:places.entrySet()){
            if(group.getValue().size()<2)continue;
            for(Item item:byEvent.get(group.getKey())){item.review=true;item.locationConflict=true;}
            hint=hint.isEmpty()?group.getKey().get(1).toString()+group.getKey().get(2)+"有多个地点，需核对："+join(group.getValue(),"、")
                    :"多项安排列有不同地点，请核对原文";
        }
        return hint;
    }
    private void actionHeadline(){
        String placeWarning=flagUnresolvedPlaces();
        List<String> observations=new ArrayList<>(), targets=new ArrayList<>();
        List<String> confirmed=new ArrayList<>(),proposed=new ArrayList<>(),deadlines=new ArrayList<>();
        List<String> exemptions=new ArrayList<>(),resubmits=new ArrayList<>();
        for(Item item:items){
            if(item.earlier)continue;
            if(item.label.equals("观察结果"))observations.add(item.review?"观察结果需核对原文":withoutStop(item.line()));
            if(item.label.equals("目标或预期"))targets.add(item.review?"目标或预期需核对原文":withoutStop(item.line()));
            if(item.label.equals("表决结果"))confirmed.add((item.review?"需核对｜":"")+withoutStop(item.line()));
            if(decisionLabel(item.label) || correction(item.label)){
                String line=item.line();
                String[] parts=line.split("[。；;]",2);
                String first=parts[0];
                if(parts.length>1){
                    String[] rest=parts[1].split("[。；;]");
                    int through=-1;
                    for(int i=0;i<rest.length;i++)if(rest[i].matches(".*(?:前提|条件|仅|只|除|若|如未|如果|但|否则|待确认|无须|无需|须经|以.+为准).*"))through=i;
                    StringBuilder qualified=new StringBuilder(first);
                    for(int i=0;i<=through;i++)qualified.append("。").append(rest[i]);
                    first=qualified.length()<=100?qualified.toString():item.label+"含适用条件，请核对完整原句";
                }
                if(correction(item.label) && has(RETIRED_ROOM,first))first=first.replaceFirst("(?i)[，,][a-z]+[0-9]{2,5}(?:教室)?(?:不用去了?|不再使用|取消使用)$","");
                if(first.length()>100)first=item.label+"较长，请查看下方完整内容";
                confirmed.add((item.review?"需核对｜":"")+first);
            }
            if(proposal(item.label))proposed.add(withoutStop(item.line()));
            if(item.review || proposal(item.label) || decisionLabel(item.label) || correction(item.label))continue;
            for(String detail:item.details){
                String value=withoutStop(detail);
                if(has(DEADLINE,value) && has(ACTION,value) && !deadlines.contains(value))deadlines.add(value);
                if(has(EXEMPTION,value) && value.matches(".*(?:交|缴|报送|上传|办理).*"))exemptions.add(value);
                if(value.contains("补交") && value.matches(".*(?:只有|仅|若|如|退回).*"))resubmits.add(value);
            }
        }
        if(!placeWarning.isEmpty()){
            actionTitle=placeWarning;
        }else if(!confirmed.isEmpty()){
            actionTitle=confirmed.size()==1?confirmed.get(0):"原文有 "+confirmed.size()+" 条决定或更正，请逐项核对";
        }else if(!deadlines.isEmpty() && !exemptions.isEmpty()){
            String overview=deadlines.get(0)+"；"+exemptions.get(0);
            if(!resubmits.isEmpty() && !exemptions.contains(resubmits.get(0)))overview+="；"+resubmits.get(0);
            actionTitle=deadlines.size()==1 && exemptions.size()==1 && overview.length()<=100?overview:(deadlines.size()>1?"有 "+deadlines.size()+" 条限时要求，含免交条件":"办理期限及免交条件，请按适用对象核对");
        }else if(deadlines.size()>1){
            String overview=deadlines.get(0)+"；"+deadlines.get(1);
            actionTitle=deadlines.size()==2 && overview.length()<=100?overview:"有 "+deadlines.size()+" 条限时要求，请逐项核对";
        }else if(!observations.isEmpty()){
            String observed=observations.get(0);
            actionTitle=observations.size()==1 && observed.length()<=100?observed:"原文包含指标变化，见下方结果及适用范围";
        }else if(!targets.isEmpty()){
            actionTitle=targets.size()==1 && targets.get(0).length()<=96?"目标或预期｜"+targets.get(0):"原文列有预期指标，请查看下方要点";
        }else if(!proposed.isEmpty()){
            actionTitle=proposed.size()==1 && proposed.get(0).length()<=80?proposed.get(0):"原文列有讨论方案，请核对确认状态";
        }
    }
    private static int priority(Item item) {
        if(item.label.matches("每时段岗位|服务地点及人数|服务时段|报名方式|招募对象"))return 101;
        String text = item.line();
        if(decisionLabel(item.label) || correction(item.label) || item.locationConflict)return 115;
        if(item.label.equals("表决结果"))return 115;
        if(item.label.equals("观察结果"))return 99;
        if(proposal(item.label))return 15;
        if(has(DEADLINE,text) && has(ACTION,text))return 100;
        if (item.label.equals("考试场次")) return 105;
        if (has(HARD_RULE,text) || item.label.equals("期限依据")) return 100;
        if (has(DECISION,text) || text.matches("^仅.{1,16}(?:需要|负责).+")) return 89;
        if (text.matches("^(?:其他|其余).{1,12}无需回复[。！]?$")) return 50;
        if (item.label.equals("入场证件") || text.matches(".*(?:不得|严禁|禁止).{0,12}(?:带入|带进|进入|携带).*")) return 94;
        if (has(EXEMPTION,text) || text.matches(".*(?:改为|取消|调整为|延期至).*")) return 90;
        if (item.label.equals("时间和地点") || text.matches(".*(?:携带|证件|准考证|身份证|仅限|必须|务必).*")) return 80;
        if (has(ACTION,text) && !text.matches(".*(?:如有疑问|咨询电话|请查阅|详见附件).*")) return 60;
        return 30;
    }

    private void selectCore() {
        // Keep unresolved date fields together outside the ranked actions. A titled, single-event
        // notice can retain its one time field; repeated unlabeled times cannot identify events.
        Set<Item> bare=new LinkedHashSet<>();
        for(Item i:items)if(i.details.size()==1 && i.line().matches("^(?:时间|日期)[：:]\\s*[0-9０-９年月日号星期周一二三四五六七八九十天上下晚午点分时至到（）()：:—－–~～/.,，。\\s-]+$"))bare.add(i);
        for(Item i:bare){
            String[] lines=i.page.text.trim().split("[\\r\\n]+");
            if(bare.size()==1 && lines.length==2 && lines[0].trim().equals(title) && !title.equals("通告要点")){
                String time=i.line();
                i.details.clear();i.details.add(title+"｜"+time);
                i.sources.add(title);
            }else unassignedTimes.add(i);
        }
        items.removeAll(new LinkedHashSet<>(unassignedTimes));
        List<Item> ranked = new ArrayList<>(items);
        Collections.sort(ranked,(left,right) -> Integer.compare(priority(right),priority(left)));
        Set<Item> keep = new LinkedHashSet<>();
        Set<String> covered=new LinkedHashSet<>();
        boolean decided=false;
        for(Item item:ranked)if(decisionLabel(item.label) && !item.review)decided=true;
        for(Item item:ranked){
            if(decided && proposal(item.label))continue;
            if(item.earlier)continue;
            if(keep.size()>=5 && priority(item)<100)break;
            Set<String> facts=new LinkedHashSet<>();
            for(String detail:item.details)facts.add(detail.replaceAll("[\\s，,。.;；]+$",""));
            if(covered.containsAll(facts))continue;
            keep.add(item);
            covered.addAll(facts);
        }
        for (Item item : items) if (!keep.contains(item)) moreItems.add(item);
        items.clear();
        items.addAll(keep);
    }

    static Summary extract(List<Page> pages) {
        Timeline timeline=Timeline.read(pages);
        Summary out=extractFlat(pages,timeline);
        out.timeline=timeline;
        if(timeline==null && !out.actionTitle.isEmpty())out.title=out.actionTitle;
        if(timeline!=null && !timeline.title.isEmpty())out.title=timeline.title;
        return out;
    }
    private static Summary extractFlat(List<Page> pages,Timeline timeline) {
        Summary out = new Summary();
        boolean usesIssueDate = false;
        int lastPage = -1;
        for (int i=0; i<pages.size(); i++) {
            String text = timeline==null?pages.get(i).text:timeline.remaining.get(i);
            if (!text.trim().isEmpty()) lastPage = i;
            if (has(ISSUE_RELATIVE, pages.get(i).text)) usesIssueDate = true;
        }
        boolean first = true, archived = false;
        for (int p=0; p<pages.size(); p++) {
            Page page = pages.get(p);
            if (!page.warning.isEmpty()) out.warnings.add("第 " + page.number + " 页 · " + page.warning);
            String body=timeline==null?page.text:timeline.remaining.get(p);
            body=STATUS_BREAK.matcher(body).replaceAll("\n");
            String[] lines = body.trim().split("[\\r\\n]+");
            boolean shortNotice = pages.size()==1 && shortAppointment(page);
            int end = lines.length;
            String issued = "";
            String issueEvidence = "";
            if (p == lastPage) {
                String last = lines[end-1].trim();
                String date = ISSUED_LABEL.matcher(last).replaceFirst("");
                boolean dated = SIGNATURE_DATE.matcher(date).matches();
                int sign = dated ? end-2 : end-1;
                if (sign >= 0 && ORGANIZATION.matcher(lines[sign].trim()).matches()
                        && !has(ACTION,lines[sign]) && !has(CONDITION,lines[sign])) {
                    if (dated) issued = date;
                    end = sign;
                } else if (dated && (usesIssueDate || !last.equals(date))
                        && (sign < 0 || !lines[sign].trim().matches(".*[：:]$"))) {
                    issued = date;
                    end--;
                }
                if (!issued.isEmpty()) issueEvidence = last;
            }
            String heading = "", headingQuote = "", scope = "", statusHeading="";
            String scheduleIntro = "", scheduleKey = "", statusQuote="";
            Item previous = null;
            boolean background=false;
            Map<String,Item> groups = new LinkedHashMap<>();
            Set<String> displayed=new LinkedHashSet<>();
            Map<String,List<Item>> chatItems = new LinkedHashMap<>();
            String speaker = "", lastSentence="";
            int lastLine=-2;
            boolean recruiting=page.text.matches("(?s).*(?:招募|招录).*");
            String recruitmentSection="";
            for (int n=0; n<end; n++) {
                String original = lines[n].trim();
                String sectionName=original.replaceFirst("^[一二三四五六七八九十0-9]+[、．.]\\s*","").replaceFirst("[：:]$","");
                if(recruiting){
                    if(SECTION.matcher(original).matches() || original.matches("^(?:[（(][一二三四五六七八九十0-9]+[）)]|(?:活动)?(?:联系人|联系方式|联系电话)).*") || original.matches("[^，。；：:]{2,30}[：:]$"))recruitmentSection="";
                    if(sectionName.matches("活动时间|服务时段|服务时间"))recruitmentSection="服务时段";
                    else if(sectionName.matches("服务地点[、及和]人数|服务地点"))recruitmentSection="服务地点及人数";
                    else if(sectionName.equals("报名方式"))recruitmentSection="报名方式";
                    else if(original.matches(".*(?:每个时段|每个时间段|每时段|各时段).*(?:人数|岗位)[：:]?$"))recruitmentSection="每时段岗位";
                    else if(!recruitmentSection.isEmpty() && (!recruitmentSection.equals("每时段岗位") || original.matches(".{1,30}[：:]\\s*[0-9一二三四五六七八九十]+\\s*人[。；;]?"))){
                        String groupKey=recruitmentSection+"#"+scope;
                        Item entry=groups.get(groupKey);
                        if(entry==null){
                            entry=new Item(recruitmentSection,page,false);
                            groups.put(groupKey,entry);out.items.add(entry);entry.sources.add(headingQuote);
                            if(recruitmentSection.equals("每时段岗位"))entry.details.add(headingQuote);
                        }
                        entry.details.add(original);entry.sources.add(original);
                        entry.review|=page.lowConfidence(original) || page.lowConfidence(headingQuote) || recruitmentSection.equals("服务时段") && original.matches(".*[0-9]\\s*[;；]\\s*[0-9].*");
                        continue;
                    }else{
                        recruitmentSection="";
                        Matcher audience=Pattern.compile("(?:现)?面向(?:[0-9]{2,4}\\s*[，,、]\\s*)?[^，。；：:]{1,36}?(?:学生|同学)招募[^，。；：:]{0,12}志愿者").matcher(original);
                        if(audience.find())quoted(out,page,"招募对象",audience.group());
                    }
                    if(!recruitmentSection.isEmpty()){
                        headingQuote=original;scope=original+"#"+n;previous=null;heading="";
                        continue;
                    }
                }
                if(sectionName.matches("申请条件|申请材料|报名方式") && !original.equals(sectionName)){
                    scope=original+"#"+n;headingQuote=original;heading=sectionName;previous=null;continue;
                }
                Matcher posted = WEB_DATE.matcher(original);
                if (usesIssueDate && issued.isEmpty() && posted.find()) {
                    issued = posted.group(1);
                    issueEvidence = posted.group();
                }
                String line = WEB_META.matcher(original).replaceAll(" ").trim();
                if (SALUTATION.matcher(line).matches()) continue;
                line = GREETING.matcher(line).replaceFirst("").trim();
                line = INTRO.matcher(line).replaceFirst("").trim();
                if (line.matches("^[，,；;。\\s]*$")) continue;
                int separator = line.indexOf('：');
                if (separator<0) separator=line.indexOf(':');
                if (separator>0 && ACTIVE_SECTION.matcher(line.substring(0,separator)).matches()) {
                    archived=false; background=false; heading=""; previous=null; scope=original+"#"+n;
                    line=line.substring(separator+1).trim();
                    if(line.isEmpty())continue;
                }
                if (ARCHIVE.matcher(line).matches() || ACTIVE_SECTION.matcher(line).matches()) {
                    archived = ARCHIVE.matcher(line).matches(); background=false;
                    heading = ""; previous = null; scope = original + "#" + n;
                    continue;
                }
                if (archived){statusHeading="";continue;}
                if (BACKGROUND_HEADING.matcher(line).matches()) {
                    background=true; statusHeading="";previous=null; heading=""; continue;
                }
                if (HEADING.matcher(line).matches() || SECTION.matcher(line).matches()) background=false;
                Matcher chat = CHAT.matcher(line);
                if (chat.matches()) {
                    String author = chat.group(1);
                    if (!author.equals(speaker)) previous = null;
                    speaker = author;
                    line = chat.group(2);
                    heading = ""; scope = "消息" + n;
                }
                Matcher marker=STATUS.matcher(line);
                Matcher written=WRITTEN_DECISION.matcher(line);
                boolean resolved=written.matches();
                boolean moved=ROOM_CHANGE.matcher(line).find() && has(RETIRED_ROOM,line);
                if(marker.matches() || !statusHeading.isEmpty() || moved || resolved){
                    if(!marker.matches() && (has(SECTION,line) || has(HEADING,line) || chat.matches()
                            || line.matches("^[^，。：:]{1,12}[：:].*")))statusHeading="";
                    String tag=marker.matches()?marker.group(1):statusHeading;
                    if(tag.isEmpty() && moved)tag="地点变更";
                    if(tag.isEmpty() && resolved)tag="最终决定";
                    String payload=marker.matches()?(marker.group(2)==null?"":marker.group(2).trim()):line;
                    if(resolved && decisionLabel(tag))payload=written.group(1);
                    if(!tag.isEmpty()){
                        previous=null;heading="";scope=original+"#"+n;
                        if(marker.matches()){statusHeading=payload.isEmpty()?tag:"";statusQuote=original;}
                        if(!payload.isEmpty()){
                            Item marked=new Item(tag,page,page.lowConfidence(original) || correction(tag) && has(TENTATIVE,payload) || payload.matches(".*(?:尚待确认|尚未决定|仍待确认|[？?]).*"));
                            marked.details.add(tag+"："+payload);
                            if(!marker.matches() && !statusHeading.isEmpty())marked.sources.add(statusQuote);
                            marked.sources.add(original);
                            out.items.add(marked);
                            if(proposal(tag)){previous=marked;lastSentence=original;lastLine=n;}
                            if(correction(tag)){
                                out.applyRoomCorrection(marked,payload);
                                out.linkNamedVenue(marked,payload);
                            }
                        }
                        continue;
                    }
                }
                if (line.matches("^[一二三四五六七八九十0-9、.．）)\\-—\\s]*(?:考试时间[、，,及和]地点|考试时间|考试地点|考试安排|准考证打印|证件要求|入场要求|注意事项|材料提交|听力试音|身份核验|考场纪律|散场路线)[：:]?$")) {
                    scope = line + "#" + n;
                    previous = null;
                    heading = "";
                    scheduleIntro = "";
                    continue;
                }
                if (first) {
                    first = false;
                    if (line.length()<=80 && line.matches(".*(?:通知|通告|公告|安排|须知|指南|方案|提醒|纪要|提交要求|调整说明|上线准备|群聊记录)$")
                            && !line.matches(".*[。！？；：:，,].*") && !has(DATE,line)) {
                        out.title = line;
                        continue;
                    }
                }
                if (line.matches("^(?:现将|现就|有关事项|具体安排|特此通知|敬请周知).{0,30}(?:如下[：:]?|周知[。！]?|通知[。！]?)$")
                        || line.matches("(?:特此通知|请周知|敬请周知)[。！]?")) continue;
                Matcher section = SECTION.matcher(line);
                if (section.matches() && !line.matches(".*[。；，：:].+") && !has(DATE,line)
                        && (!has(ACTION,section.group(1)) || section.group(1).matches("(?:出席人员及考勤|.*(?:规范|流程|须知|要求|事项|安排))"))
                        && !line.matches(".*(?:必须|不得|无需|仅限|请于).*")
                        && !has(CLOCK,line)) {
                    heading = has(EXAM_CODE,section.group(1)) || has(FORECAST,section.group(1)) ? section.group(1) : "";
                    headingQuote = original;
                    previous = null;
                    // A new topic bounds grouping; generic administrative sections describe the same event.
                    if (!section.group(1).matches(".*(?:考勤|着装规范|出席人员|流程简化|时间安排).*")) {
                        scope = original + "#" + n;
                        scheduleIntro = "";
                    }
                    continue;
                }
                if (has(HEADING,line)) {
                    previous = null;
                    headingQuote = line;
                    heading = line.substring(0,line.length()-1);
                    continue;
                }
                for (String part : statements(line)) {
                    String sentence = part.trim();
                    String adjacent=n<=lastLine+1?lastSentence:"";
                    lastLine=n;lastSentence=sentence;
                    if (sentence.isEmpty() || CHATTER.matcher(sentence).matches()) continue;
                    if (sentence.matches("^本文(?:包含|包括).{1,60}(?:归档|留档).{0,50}以.{1,15}为准[。.]?$")) continue;
                    if (background && !has(DATE,sentence) && !has(CONDITION,sentence) && !has(QUALIFIER,sentence)
                            && !sentence.matches(".*(?:务必|须|请|必须|应当|不得|禁止|负责|截止|取消|无需|需在|需要).+")) continue;
                    if (sentence.matches(".{0,70}(?:可能出现|可能存在).{0,40}[。.]?")
                            && !sentence.matches(".*(?:请|应当|务必|必须|须|需|不得|禁止|截止|风险|停水|停电).*")) continue;
                    if(has(SUGGESTION,sentence) && !sentence.matches(".*(?:没有|不曾|未曾|反对|否认)(?:提议|建议).*") && !has(REJECTION,sentence)){
                        previous=quoted(out,page,"提议",sentence);
                        continue;
                    }
                    if(previous!=null && proposal(previous.label) && sentence.matches("(?:该|此|这项|这一|上述)(?:建议|方案|提议|提案)(?:仍|尚)?(?:未表决|未确认|待表决|待确认).*")){
                        previous.details.add(sentence);previous.sources.add(sentence);
                        previous.review|=page.lowConfidence(sentence);
                        continue;
                    }
                    if(REJECTION.matcher(sentence).matches()){
                        Item disposition=quoted(out,page,"表决结果",sentence);
                        if(previous!=null && proposal(previous.label) && previous.sources.contains(adjacent) && !disposition.review && !previous.review){
                            previous.earlier=true;
                            disposition.sources.add(previous.quote());
                        }
                        previous=disposition;
                        continue;
                    }
                    if(previous!=null && previous.label.equals("表决结果") && previous.sources.contains(adjacent) && has(OUTCOME,sentence)){
                        previous.details.add(sentence);previous.sources.add(sentence);
                        previous.review|=page.lowConfidence(sentence);
                        continue;
                    }
                    if(has(MEASUREMENT,sentence) && (has(FORECAST,sentence) || has(FORECAST,heading))){
                        previous=quoted(out,page,"目标或预期",sentence);
                        if(has(FORECAST,heading)){
                            previous.details.clear();
                            previous.details.add(heading+"："+sentence);
                            previous.sources.add(headingQuote);
                            previous.review|=page.lowConfidence(headingQuote);
                        }
                        continue;
                    }
                    if(has(MEASUREMENT,sentence)){
                        previous=quoted(out,page,"观察结果",sentence);
                        if(has(RESULT_SCOPE,adjacent)){
                            previous.details.clear();
                            previous.details.add(adjacent);
                            previous.details.add(sentence);
                            previous.sources.add(adjacent);
                            previous.review|=page.lowConfidence(adjacent);
                        }
                        continue;
                    }
                    if(previous!=null && previous.label.equals("观察结果") && previous.sources.contains(adjacent) && (has(RESULT_CONTEXT,sentence) || has(RESULT_SCOPE,sentence))){
                        previous.details.add(sentence);previous.sources.add(sentence);
                        previous.review|=page.lowConfidence(sentence);
                        continue;
                    }
                    boolean followUp = has(UPDATE,sentence);
                    boolean decision = has(DECISION,sentence);
                    boolean qualifier = has(QUALIFIER,sentence);
                    boolean keepOriginal = shortNotice && !sentence.matches("^(?:背景|为贯彻|特此|望周知|.*辛苦了).*")
                            && (has(DATE,sentence) || previous!=null && !sentence.contains("："));
                    String brief = concise(sentence);
                    boolean timed = has(DATE,brief) || has(CLOCK,brief) || has(TIME_WORD,brief);
                    boolean action = has(ACTION,sentence) || followUp || decision || qualifier || sentence.matches("^(?:记得)?带(?:上|好).+")
                            || sentence.matches(".*(?:不能代替|不能替代|补打窗口|频率为|调频为|凭.{1,20}入场).*");
                    boolean venueField=sentence.matches("^(?:考试地点|考场|地点)[：:].{1,60}");
                    boolean field = venueField || has(FIELD,sentence) || has(ADMIN_FIELD,sentence);
                    boolean pureDate = SIGNATURE_DATE.matcher(sentence).matches();
                    if (pureDate && heading.isEmpty()) continue;
                    if (TEAM.matcher(heading).matches() && sentence.matches("^(?:仅|其他|其余|全体|所有|各组|各部门|[\\p{IsHan}]{2,8}负责).*")) heading = "";
                    boolean usefulHeading = !heading.isEmpty() && (has(AUDIENCE,heading) || TEAM.matcher(heading).matches()
                            || has(ACTION,heading) || has(FIELD,heading+"：") || has(LABELLED_EVENT,heading)
                            || has(EXAM_CODE,heading));
                    if (!action && !field && !has(AUDIENCE,sentence) && !has(CONDITION,sentence) && !has(CONTINUATION,sentence)
                            && !timed && !keepOriginal && !(usefulHeading && !has(AUDIENCE,heading))) continue;
                    if (!heading.isEmpty() && usefulHeading) brief = heading + " · " + brief;
                    boolean range = has(CLOCK_RANGE,brief);
                    boolean namedTime = action || field || usefulHeading || keepOriginal || has(LABELLED_EVENT,brief) || has(EXAM_CODE,brief);
                    if (timed && !namedTime && !brief.matches(".*(?:待定|备选|待确认|另行通知).*")) continue;
                    boolean uncertain = timed && unclearTime(brief,namedTime);
                    String key = "原句/" + brief;
                    String label = action ? "事项" : "信息";
                    String actor = audienceKey(brief);
                    Matcher role = ROLE.matcher(brief);
                    if (brief.matches(".*(?:进场|入场).*") && brief.matches(".*(?:准考证|身份证|有效证件).*")){
                        label="入场证件";
                        key=label;
                    } else if (!actor.isEmpty() && (sentence.matches("^(?:参加对象|参与对象|考勤要求)[：:].*")
                            || brief.matches(".*(?:到场|出席|参会).*"))) {
                        label = "谁要到场";
                        key = label + actor;
                    } else if (brief.matches(".*(?:着装|穿着|身着|穿戴|统一穿).*")) {
                        label = "穿什么";
                    } else if (role.find()) {
                        String who = role.group().replace("各班级","各班");
                        label = who.equals("各班") ? "班级要做什么" : who+"要求";
                        key = "职责/" + who;
                    } else if (timed && has(EXAM_CODE,brief) && has(CLOCK,brief)
                            && !has(HARD_RULE,brief) && !brief.matches(".*(?:打印|报名|入场|进场|验证).*")) {
                        label = "考试场次";
                        Matcher exam = EXAM_CODE.matcher(brief);
                        exam.find();
                        key = label + exam.group();
                    } else if (brief.matches(".*(?:复印件|扫描件|费用票据|治疗收据).*") && !has(DATE,brief) && !has(CLOCK,brief) && !has(DEADLINE,brief)){
                        label="注意事项";
                    } else if (timed) {
                        label = "时间和地点";
                        Matcher milestone = LABELLED_EVENT.matcher(brief);
                        if (has(DATE,brief) && brief.matches(".*(?:举办|举行|赛程|日程|时间安排).*")) {
                            scheduleIntro = sentence;
                            scheduleKey = "日程/" + n;
                            key = scheduleKey;
                        } else if (range && milestone.lookingAt() && scheduleIntro.contains(milestone.group())) {
                            key = scheduleKey;
                        }
                    }
                    if (!actor.isEmpty() && key.startsWith("谁要到场") && groups.containsKey(scope+heading+key)) {
                        Item prior = groups.get(scope+heading+key);
                        // Only omit a repeated subject if the preceding card states that same group.
                        if (prior.details.size()==1 && audienceKey(prior.line()).equals(actor)
                                && brief.matches("^请?"+SUBJECT.pattern()+".*")) {
                            brief = brief.replaceFirst("^(请?)"+SUBJECT.pattern(),"$1");
                        }
                    }
                    boolean review = uncertain || page.lowConfidence(sentence)
                            || (usefulHeading && page.lowConfidence(headingQuote));
                    boolean cancellation = sentence.contains("取消");
                    List<Item> authored = chatItems.get(speaker);
                    if (!speaker.isEmpty() && cancellation && authored != null) review |= markEarlier(authored,sentence);
                    String groupKey = scope+heading+key+(review ? "/核对" : "");
                    boolean continuation = previous != null && has(CONTINUATION,sentence)
                            && (!has(EXAM_CODE,sentence) || previous.line().contains(sentence.split("[，,]",2)[0]));
                    if (previous != null && (followUp && previous.line().matches(".*(?:更正|取消|改期|变更).*")
                            || sentence.matches("^(?:提交地址|提交入口|文件名格式|命名格式|提交格式)[：:].+") && previous.line().matches(".*(?:提交|上传|报送).*")
                            || keepOriginal && !timed && !action && !field
                            || qualifier && (sentence.contains("仍按") && previous.line().matches(".*(?:标准|上限|费用|报销|调整为).*")
                                || sentence.contains("正常供") && previous.line().matches(".*(?:停水|停电|暂停供[水电]).*"))
                            || sentence.contains("同一截止时间") && has(DATE,previous.line())
                            || sentence.matches("^(?:请)?(?:带上|带好|记得带).+") && previous.label.equals("时间和地点"))) continuation = true;
                    boolean venue=previous!=null && previous.label.equals("考试场次") && venueField && !has(EXAM_CODE,sentence);
                    // When two sections describe different events, even identical instructions have their own context.
                    String duplicateKey=heading+"|"+scope+"|"+brief.replaceAll("[。.,，\\s]+$","");
                    if(!continuation && !displayed.add(duplicateKey))continue;
                    Item item = continuation || venue ? previous : groups.get(groupKey);
                    if (item == null) {
                        item = new Item(label,page,review);
                        groups.put(groupKey,item);
                        out.items.add(item);
                        if (!speaker.isEmpty()) {
                            if (authored==null) {authored=new ArrayList<>();chatItems.put(speaker,authored);}
                            authored.add(item);
                        }
                    }
                    if (!heading.isEmpty() && usefulHeading) item.sources.add(headingQuote);
                    item.sources.add(chat.matches() || !original.contains(sentence) ? original : sentence);
                    item.details.add(brief);
                    item.review |= review;
                    previous = item;
                }
            }
            if (usesIssueDate && !issued.isEmpty()) {
                Item anchor = new Item("期限依据",page,page.lowConfidence(issueEvidence));
                anchor.sources.add(issueEvidence);
                anchor.details.add("发文日期："+issued+"（用于核对按发文日计算的期限）");
                out.items.add(anchor);
            }
        }
        out.archiveBoundaryUnknown=archived;
        out.actionHeadline();
        out.selectCore();
        return out;
    }
    /** Pick a source-grounded headline after extraction, so the heading cannot change any action cards. */
    void titleFromText(String body) {
        if(timeline==null && !actionTitle.isEmpty()){title=actionTitle;return;}
        if(timeline!=null){
            if(!genericTitle(timeline.title)){title=timeline.title;return;}
            Set<String> stages=new LinkedHashSet<>();
            for(Timeline.Stage stage:timeline.stages){
                stages.add(stage.name);
                if(stages.size()==2)break;
            }
            title=join(stages,"、")+(timeline.stages.size()>2?"等 "+timeline.stages.size()+" 项安排":"");
            return;
        }
        String topic=genericTitle(title)?"":cleanHeading(title);
        List<String> candidates=new ArrayList<>();
        Set<String> topics=new LinkedHashSet<>();
        Set<String> teams=new LinkedHashSet<>();
        boolean archived=false,background=false,atStart=true;
        String lastSpeaker="";
        for(String raw:body.split("[\\r\\n]+")){
            String line=GREETING.matcher(WEB_META.matcher(raw.trim()).replaceAll(" ")).replaceFirst("").trim();
            if(line.isEmpty() || SALUTATION.matcher(line).matches())continue;
            if(ARCHIVE.matcher(line).matches()){archived=true;continue;}
            int colon=line.indexOf('：');
            if(colon<0)colon=line.indexOf(':');
            if(colon>0 && ACTIVE_SECTION.matcher(line.substring(0,colon)).matches()){
                archived=false;background=false;line=line.substring(colon+1).trim();
            }
            if(ACTIVE_SECTION.matcher(line).matches()){archived=false;background=false;continue;}
            if(archived)continue;
            if(BACKGROUND_HEADING.matcher(line).matches()){background=true;continue;}
            if(SECTION.matcher(line).matches() || HEADING.matcher(line).matches() || MAIN_DECISION.matcher(line).find())background=false;
            if(background)continue;
            Matcher chat=CHAT.matcher(line);
            String speaker=chat.matches()?chat.group(1):"";
            int joinFrom=speaker.equals(lastSpeaker)?0:candidates.size();
            lastSpeaker=speaker;
            if(chat.matches())line=chat.group(2);
            if(line.endsWith("：") || line.endsWith(":")){
                String role=line.substring(0,line.length()-1);
                if(TEAM.matcher(role).matches())teams.add(role);
            }
            Matcher section=SECTION.matcher(line);
            if(section.matches() && section.group(1).length()<=22 && !section.group(1).matches(".*[，,。：:；;].*")
                    && !section.group(1).matches(".*(?:事项|要求|说明|时间|地点|对象|注意|方式|流程|背景|联系方式).*")
                    && (has(ACTION,section.group(1)) || has(LABELLED_EVENT,section.group(1))))topics.add(section.group(1));
            String stripped=cleanHeading(line);
            boolean heading=atStart && line.length()<=48 && !chat.matches()
                    && !line.matches(".*[。！？；，,：:].*") && !has(DATE,line)
                    && (line.startsWith("【") || TITLE.matcher(line).find() || !has(ACTION,line));
            atStart=false;
            if(heading && !genericTitle(stripped) && !CHATTER.matcher(line).matches()
                    && !ORGANIZATION.matcher(line).matches() && !SECTION.matcher(line).matches()){
                if(topic.isEmpty())topic=stripped;
                continue;
            }
            for(String sentence:line.split("(?<=[。！？；;])")){
                String candidate=GREETING.matcher(sentence.trim()).replaceFirst("").replaceFirst("^大家好[，,：:！!]","").trim();
                candidate=INTRO.matcher(candidate).replaceFirst("").trim();
                Matcher lead=BACKGROUND_PREFIX.matcher(candidate);
                if(lead.find() && !has(CHANGE,lead.group()))candidate=candidate.substring(lead.end());
                candidate=candidate.replaceFirst("^(?:更正|最新消息|再次提醒)[：:，,]","")
                        .replaceFirst("[。；;！!]+$","").trim();
                if(candidate.length()>72){
                    // Keep a complete decision clause only when its preamble and tail are explanatory.
                    Matcher decision=LONG_DECISION.matcher(candidate);
                    if(decision.matches())candidate=decision.group(1);
                }
                if(candidate.length()<4 || candidate.length()>72 || genericTitle(cleanHeading(candidate))
                        || candidate.matches(".*[？?]$|^(?:时间|地点|日期|联系人|负责人|电话|来源|附件|访问量|发布时间|通知类型|发文日期|要求如下|注意事项)[：:].*")
                        || CHATTER.matcher(candidate).matches() || SIGNATURE_DATE.matcher(candidate).matches()
                        || ORGANIZATION.matcher(candidate).matches() || SECTION.matcher(candidate).matches()
                        || HEADING.matcher(candidate).matches() || candidate.matches("^(?:现将|为深入贯彻|特此|敬请周知|请周知|详见|如有疑问|如有问题|提交地址[：:]|文件名格式[：:]).*"))continue;
                // Keep a rescheduled event and its new arrangement together, across sentence boundaries.
                int last=candidates.size()-1;
                if(last>=joinFrom && FOLLOW_UP.matcher(candidate).find()
                        && (has(CHANGE,candidates.get(last)) || candidates.get(last).contains("原定")) && candidates.get(last).length()+candidate.length()<72){
                    candidates.set(last,candidates.get(last)+"，"+candidate);
                }else candidates.add(candidate);
            }
        }
        Map<String,Integer> counts=new java.util.HashMap<>();
        for(String c:candidates)for(String pair:wordPairs(c))counts.put(pair,counts.containsKey(pair)?counts.get(pair)+1:1);
        String best="";
        int bestScore=Integer.MIN_VALUE;
        for(String c:candidates){
            if(c.matches(".*(?:已阅|我看过了).*") || c.equals(topic) || (c.startsWith("原定") && !has(CHANGE,c)))continue;
            int score=0, shared=0;
            for(String pair:wordPairs(c))if(counts.get(pair)>1)shared++;
            score+=Math.min(shared,8);
            if(has(ACTION,c) || has(LABELLED_EVENT,c))score+=8;
            if(has(CHANGE,c))score+=16;
            if(c.startsWith("恢复") && c.contains("后"))score-=18;
            if(MAIN_DECISION.matcher(c).find())score+=10;
            if(c.matches("^(?:背景|本次议题涉及|根据|按照|请相互转告|请留意).*"))score-=12;
            if(has(DATE,c) && has(ACTION,c))score+=3;
            if(c.matches(".*(?:决定|将于|将开展|将举行|正式启用|正式上线|即将|本次主要|主要内容).*"))score+=12;
            if(c.matches("^(?:请携带|请带|如|若|否则|届时|其中|另请|此外|已提交|其他|其余|地点|请各组负责人到场).*"))score-=12;
            if(c.length()>42)score-=6;
            if(score>bestScore){best=c;bestScore=score;}
        }
        if(teams.size()>=2 && !topic.isEmpty()){
            List<String> names=new ArrayList<>(teams);
            title=topic+"｜"+names.get(0)+"、"+names.get(1)+(names.size()>2?"等":"")+"分工";
        }else if(topics.size()>=2){
            List<String> named=new ArrayList<>(topics);
            String overview=named.get(0)+"、"+named.get(1)+(named.size()>2?"等 "+named.size()+" 项安排":"");
            title=topic.isEmpty() || topic.length()+overview.length()>52?overview:topic+"｜"+overview;
        }else if(!topic.isEmpty()){
            title=topic;
            // A broad obligation alone can misrepresent an explicit exemption elsewhere in the notice.
            if(best.matches(".*(?:全体|所有|均须|一律).*") && !has(EXEMPTION,best)){
                for(String other:candidates)if(has(EXEMPTION,other)){title=topic+"（含例外情形）";return;}
            }
            if(!best.isEmpty() && (has(CHANGE,best) || has(ACTION,best) || has(DECISION,best))
                    && !topic.contains(best) && topic.length()+best.length()<=50)
                title=best.contains(topic)?best:topic+"｜"+best;
        }else if(!best.isEmpty()){
            title=best;
        }
    }
    private static final Pattern FOLLOW_UP=Pattern.compile("^(?:现已?|最终|统一|时间)?(?:改到|改为|调整至|改在|改至|延至|延期[至到]|推迟[至到]|提前[至到]|取消)");
    private static final Pattern MAIN_DECISION=Pattern.compile("现决定|经研究决定|最终确定|结论[：:]|决议[：:]|最终决定");
    private static final Pattern LONG_DECISION=Pattern.compile("(?:(?:为|按照|根据)[^。！？；]{1,240}?[，,])?([^，,；。]{1,25}(?:决定|将于|将开展|将组织|将举行)[^，,；。]{2,42})[，,](?:旨在|以便|以期|进一步|全面|切实|现将|届时).+");
    private static final Pattern BACKGROUND_PREFIX=Pattern.compile("^(?:为(?:了|进一步|做好|保障|提高|配合|加强)|因|根据|按照)[^，,。]{1,80}[，,](?=.{4,})");
    private static final Pattern CHANGE=Pattern.compile("取消|延期|延至|推迟|改期|改到|改为|调整为|提前至|暂停|恢复|停水|停电|停课|作废");
    private static boolean genericTitle(String text){
        return text.isEmpty() || text.matches("(?:关于)?(?:重要|紧急|最新|温馨|补充|活动|会议|工作|相关|有关|具体|本次)?(?:通知|通告|要点|公告|安排|提醒|说明|须知|群聊记录)|通告要点|各位.{0,4}|大家好|通知如下");
    }
    private static String cleanHeading(String s){
        return s.replaceFirst("^【","").replaceFirst("】$","").replaceFirst("^关于(.+?)的(?:通知|通告|公告)$","$1");
    }
    private static Set<String> wordPairs(String s){
        Set<String> pairs=new java.util.HashSet<>();
        for(int i=1;i<s.length();i++)if(Character.isLetter(s.charAt(i-1)) && Character.isLetter(s.charAt(i)))
            pairs.add(s.substring(i-1,i+1));
        return pairs;
    }

    String plainText() {
        StringBuilder s = new StringBuilder(title);
        if(timeline!=null){
            if(!timeline.year.isEmpty())s.append("\n").append(timeline.year);
            for(Timeline.Stage stage:timeline.stages){
                s.append("\n").append(stage.uncertain?"【需核对】":"• ");
                String time=stage.time(timeline.year);
                if(!time.isEmpty())s.append(time).append("｜");
                s.append(stage.name);
                if(!stage.body().isEmpty())s.append("　").append(stage.body());
            }
        }
        for (Item i : items) s.append("\n").append(i.review ? "【需核对】" : "• ").append(i.line());
        if (items.isEmpty() && timeline==null && unassignedTimes.isEmpty()) s.append("\n未发现明确待办，请核对原文。");
        if(!unassignedTimes.isEmpty()){
            s.append("\n【需核对】此时间对应哪项安排，原文未说明：");
            for(int i=0;i<unassignedTimes.size();i++){
                if(i>0)s.append("；");
                s.append(unassignedTimes.get(i).line().replaceFirst("^(?:时间|日期)[：:]\\s*",""));
            }
        }
        if (archiveBoundaryUnknown) s.append("\n").append(ARCHIVE_HINT);
        for (String w : warnings) s.append("\n【识别提示】").append(w);
        return s.toString();
    }
    static final String ARCHIVE_HINT="作废章节之后的内容未列入摘要，未找到明确的新章节边界，请查看全文核对。";
}
