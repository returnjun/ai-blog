package daoha.top.domain.activity.service;

import daoha.top.domain.activity.adapter.repository.IStudioActivityRepository;
import daoha.top.domain.activity.model.valobj.ActivityCalendar;
import daoha.top.domain.activity.model.valobj.PublicActivity;
import daoha.top.types.exception.SiteException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StudioActivityService {
    private static final ZoneOffset SITE = ZoneOffset.ofHours(8);
    private final IStudioActivityRepository log;

    public StudioActivityService(IStudioActivityRepository log) { this.log = log; }

    private static final Map<String, String> LABELS = labels();
    // 已下线的操作仅用于解读历史足迹，不再允许写入。
    private static final Map<String, String> HISTORICAL_LABELS = Map.of(
            "CATEGORY_CREATE", "新建分类", "CATEGORY_EDIT", "修改分类", "CATEGORY_DELETE", "删除分类",
            "COMMENT_MODERATE", "审核评论");

    private static Map<String, String> labels() {
        Map<String, String> names = new LinkedHashMap<>();
        Map.of("ARTICLE", "文章", "PROJECT", "作品", "TOOL", "工具").forEach((type, text) -> {
            names.put(type + "_CREATE", "新建" + text);
            names.put(type + "_EDIT", "修改" + text);
            names.put(type + "_PUBLISH", "发布" + text);
            names.put(type + "_OFFLINE", "下线" + text);
            names.put(type + "_TRASH", "回收" + text);
            names.put(type + "_RESTORE", "还原" + text);
        });
        names.put("ARTICLE_DATE", "标注发布");
        names.put("ARTICLE_SCHEDULE", "预约发布");
        names.put("ARTICLE_RESCHEDULE", "更新定时");
        names.put("ARTICLE_CANCEL_SCHEDULE", "取消定时");
        names.put("ARTICLE_AUTOSAVE", "自动保存");
        names.put("ARTICLE_VISIBILITY", "修改文章可见性");
        names.put("ARTICLE_SEO", "修改搜索展示");
        names.put("MEDIA_UPLOAD", "上传媒体");
        names.put("MEDIA_DELETE", "删除媒体");
        names.put("MEDIA_VISIBILITY", "修改媒体权限");
        names.put("MUSIC_SAVE", "更新歌单");
        names.put("ALBUM_CREATE", "新建相册");
        names.put("ALBUM_EDIT", "修改相册");
        names.put("ALBUM_DELETE", "删除相册");
        names.put("FRIEND_LINK_CREATE", "添加友链");
        names.put("FRIEND_LINK_EDIT", "修改友链");
        names.put("FRIEND_LINK_DELETE", "删除友链");
        names.put("COMMENT_DELETE", "删除评论");
        names.put("COMMENT_CONFIG", "调整评论开关");
        names.put("SETTING_EDIT", "修改站点设置");
        names.put("AI_TURN", "完成对话");
        names.put("AI_DELETE", "删除对话");
        names.put("AI_ATTACHMENT", "上传对话附件");
        return Map.copyOf(names);
    }

    /** 操作失败时和业务写入一起回滚。禁止通过独立事务补记。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(long owner, String action, Long resourceId) {
        if (!LABELS.containsKey(action)) throw new IllegalArgumentException("Unknown studio action " + action);
        log.append(owner, action, resourceId);
    }

    @Transactional(readOnly = true)
    public PublicActivity publicMonth() {
        LocalDate today = LocalDate.now(SITE);
        return PublicActivity.monthEnding(today, log.publicCounts(
                today.minusDays(29).atStartOfDay().minusSeconds(SITE.getTotalSeconds()),
                today.plusDays(1).atStartOfDay().minusSeconds(SITE.getTotalSeconds())));
    }

    @Transactional(readOnly = true)
    public ActivityCalendar calendar(long owner, Integer year) {
        LocalDate today = LocalDate.now(SITE);
        if (year != null && (year < 1001 || year > today.getYear()))
            throw SiteException.invalid("请选择有效年份");
        LocalDate start = year == null ? today.minusDays(364) : LocalDate.of(year, 1, 1);
        LocalDate end = year == null || year == today.getYear() ? today : LocalDate.of(year, 12, 31);
        var rows = log.summarize(owner,
                start.atStartOfDay().minusSeconds(SITE.getTotalSeconds()),
                end.plusDays(1).atStartOfDay().minusSeconds(SITE.getTotalSeconds()));
        var byDay = new LinkedHashMap<LocalDate, List<ActivityCalendar.Action>>();
        long total = 0;
        for (var row : rows) {
            String label = LABELS.getOrDefault(row.code(), HISTORICAL_LABELS.getOrDefault(row.code(), "其他操作"));
            var action = new ActivityCalendar.Action(row.code(), label, row.count());
            byDay.computeIfAbsent(row.date(), key -> new ArrayList<>()).add(action);
            total += row.count();
        }
        var days = byDay.entrySet().stream().map(e -> new ActivityCalendar.Day(e.getKey(),
                e.getValue().stream().mapToLong(ActivityCalendar.Action::count).sum(), List.copyOf(e.getValue()))).toList();
        Integer first = log.firstYear(owner);
        return new ActivityCalendar(start, end, today, first == null ? today.getYear() : first, total, days);
    }
}
