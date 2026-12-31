package daoha.top.domain.content.model.entity;

import daoha.top.types.exception.SiteException;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;

/** 站主自建的文章集合，跨文章类型。只有访客目录需要公开文章数。 */
public record ArticleSeries(long id, String name) {
    public record Published(long id, String name, long articleCount) {}

    public record Entry(long id, String title, String articleType, String status, String visibility,
                        Instant deletedAt, Instant scheduledAt) {}

    public record Detail(long id, String name, long version, List<Entry> articles) {
        public Detail {
            articles = List.copyOf(articles);
        }

        public void requireVersion(String expected) {
            if (expected == null || !expected.matches("0|[1-9][0-9]*"))
                throw SiteException.invalid("请提供专栏版本");
            if (!Long.toString(version).equals(expected))
                throw SiteException.conflict("专栏或所属文章已变化，请刷新后重试");
        }

        /** 只允许对当前专栏的全体成员做排列，不能借排序增删文章或改变归属。 */
        public void requirePermutation(List<Long> order) {
            if (order == null || order.size() != articles.size())
                throw SiteException.invalid("请提交专栏中全部文章的顺序");
            var remaining = new HashSet<Long>();
            articles.forEach(item -> remaining.add(item.id()));
            for (var id : order) {
                if (!remaining.remove(id)) throw SiteException.invalid("文章重复或不属于该专栏");
            }
        }
    }

    /** 查询与写入共用正整数格式，仅省略或 null 表示没有专栏。 */
    public static Long parseId(String value) {
        if (value == null) return null;
        try {
            long id = Long.parseLong(value);
            if (id > 0 && Long.toString(id).equals(value)) return id;
        } catch (NumberFormatException ignored) {
            // 超出范围和非数字都返回同一条参数提示。
        }
        throw SiteException.invalid("专栏编号无效");
    }

    public static String normalizeName(String input) {
        String name = input == null ? "" : input.strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 60
                || name.codePoints().anyMatch(Character::isISOControl))
            throw SiteException.invalid("请填写 1 到 60 个字的单行专栏名称");
        return name;
    }
}
