package daoha.top.domain.showcase.model.entity;

import daoha.top.types.exception.SiteException;

import java.net.URI;
import java.util.Set;
import java.util.regex.Pattern;

/** 作品和目录共享的编辑字段规范。 */
public final class ShowcaseFields {
    private static final Pattern SLUG = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");

    private ShowcaseFields() {}

    public static String slug(String slug) {
        if (slug == null || slug.length() > 160 || !SLUG.matcher(slug).matches()) {
            throw SiteException.invalid("网址标识限 1 到 160 个小写字母、数字及词间短横线");
        }
        return slug;
    }

    static String text(String value, int max, String label) {
        if (value != null && value.codePointCount(0, value.length()) > max) {
            throw SiteException.invalid(label + "最多 " + max + " 个字符");
        }
        return value;
    }

    static Integer nonnegative(Integer value, String label) {
        if (value != null && value < 0) throw SiteException.invalid(label + "须为非负整数");
        return value;
    }

    static String option(String value, String defaultValue, Set<String> allowed, String label) {
        String selected = value == null ? defaultValue : value;
        if (!allowed.contains(selected)) throw SiteException.invalid(label + "无效");
        return selected;
    }

    static String link(String value, boolean allowLocal, String label) {
        if (value == null || value.isBlank()) return null;
        String link = value.strip();
        try {
            URI uri = URI.create(link);
            boolean local = allowLocal && link.startsWith("/") && !link.startsWith("//")
                    && !uri.isAbsolute() && uri.getRawAuthority() == null;
            boolean web = ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getUserInfo() == null;
            if (local || web) return link;
        } catch (IllegalArgumentException ignored) {
            // 将 URI 解析错误转换成当前字段的业务提示。
        }
        throw SiteException.invalid(label + (allowLocal ? "须为站内路径或 HTTP(S) 地址" : "须为 HTTP(S) 地址"));
    }
}
