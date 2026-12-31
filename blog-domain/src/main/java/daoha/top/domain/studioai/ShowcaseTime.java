package daoha.top.domain.studioai;

import daoha.top.domain.publication.model.valobj.PublicationTimestamp;
import daoha.top.types.exception.SiteException;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

/** 只解析用户原话中明确给出日期和时刻的片段。确认前将相对日期固定为具体时间。 */
final class ShowcaseTime {
    private static final ZoneOffset BEIJING=ZoneOffset.ofHours(8);
    private static final Pattern CHINESE=Pattern.compile("[零〇一二两三四五六七八九十]{1,4}(?=[年月日号点时分秒])");
    private static final String DATE="(?<!\\d)(?:(昨天|今天|前天)|(\\d{4})[-年/.](\\d{1,2})[-月/.](\\d{1,2})[日号]?)";
    private static final String CLOCK="(上午|下午|晚上|早上|中午|凌晨)?\\s*(\\d{1,2})(?:[:：](?=\\d)|点|时)"
            +"(?:(\\d{1,2})(?:(?:分|[:：])(\\d{1,2})(\\.\\d{1,9})?秒?|分)?|(半|整)?)"
            +"(?:\\s*(Z|[+-]\\d\\d:\\d\\d))?(?![\\d:：]|\\.\\d)";
    private static final Pattern TIME=Pattern.compile(DATE+"[T\\s]*"+CLOCK);
    private static final Pattern OTHER_TIME=Pattern.compile(DATE+"|"+CLOCK);

    static String parse(String message) {
        String original=CHINESE.matcher(message).replaceAll(m->digits(m.group()));
        var m=TIME.matcher(original);
        if (!m.find())
            throw SiteException.invalid("请写明完整日期和时间，例如 2024-12-28 12:34:56（默认北京时间）");
        if (OTHER_TIME.matcher(original.substring(0,m.start())+" "+original.substring(m.end())).find())
            throw SiteException.invalid("有多个日期或时刻，请只指定一个新的发布时间");
        try {
            var offset=m.group(11)==null?BEIJING:ZoneOffset.of(m.group(11));
            var date=m.group(1)==null ? LocalDate.of(number(m,2),number(m,3),number(m,4)) :
                    LocalDate.now(offset).minusDays(switch (m.group(1)) {case "前天"->2;case "昨天"->1;default->0;});
            int hour=number(m,6);
            if (m.group(5)!=null) {
                if (hour>12) throw new DateTimeException("hour");
                hour=switch (m.group(5)) {
                    case "下午","晚上","中午" -> hour==12?12:hour+12;
                    default -> hour==12?0:hour;
                };
            }
            int minute="半".equals(m.group(10))?30:number(m,7);
            int nano=m.group(9)==null?0:Integer.parseInt((m.group(9).substring(1)+"000000000").substring(0,9));
            var time=LocalTime.of(hour,minute,number(m,8),nano);
            return PublicationTimestamp.pastOrPresent(date.atTime(time).toInstant(offset),"发布时间不能晚于当前时间").toString();
        } catch (DateTimeException invalid) {
            throw SiteException.invalid("请核对发布时间的日期、时刻和时区");
        }
    }
    private static String digits(String text) {
        String token=text.replace('两','二').replace('〇','零');
        int split=token.indexOf('十');
        if (split>=0) {
            if (split>1 || token.length()>split+2 || token.lastIndexOf('十')!=split) return text;
            return (split==0?"1":digits(token.substring(0,split)))+
                    (split==token.length()-1?"0":digits(token.substring(split+1)));
        }
        var result=new StringBuilder();
        token.chars().forEach(c->result.append("零一二三四五六七八九".indexOf(c)));
        return result.toString();
    }
    private static int number(MatchResult m,int group) {
        return m.group(group)==null?0:Integer.parseInt(m.group(group));
    }
    static String display(Instant value) {
        if (value==null) return "未设置";
        String local=DateTimeFormatter.ISO_LOCAL_DATE_TIME.format(value.atOffset(BEIJING));
        return local.replace('T',' ')+"（北京时间）";
    }
}
