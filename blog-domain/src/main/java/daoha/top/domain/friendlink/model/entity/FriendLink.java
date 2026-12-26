package daoha.top.domain.friendlink.model.entity;

import daoha.top.types.exception.SiteException;
import java.net.URI;
import java.util.Locale;

/** 手工编辑和对话工具共用相同的字段校验与网址规范。 */
public record FriendLink(long id, String name, String url, String description, int sortOrder,
                         boolean visible, long version) {
    public record Edit(String name, String url, String description, Integer sortOrder, Boolean visible, Long version) {
        public Edit {
            name = clean(name, 60, "网站名称");
            if (name.isBlank() || name.codePoints().anyMatch(Character::isISOControl))
                throw SiteException.invalid("请填写单行网站名称");
            url = address(clean(url, 1000, "网站地址"));
            description = clean(description, 160, "网站简介");
            if (version != null && version > 0 && (sortOrder == null || visible == null))
                throw SiteException.invalid("修改友链时需要指定排序和显示状态");
            if (sortOrder == null) sortOrder = 0;
            if (sortOrder < 0 || sortOrder > 9999) throw SiteException.invalid("排序应为 0 到 9999 的整数");
            if (visible == null) visible = true;
        }

        private static String clean(String value, int limit, String label) {
            String text = value == null ? "" : value.strip();
            if (text.codePointCount(0, text.length()) > limit || text.indexOf(0) >= 0)
                throw SiteException.invalid(label + "无效，最多 " + limit + " 个字符");
            return text;
        }

        public static String address(String text) {
            URI uri;
            try {
                uri = URI.create(text);
            } catch (IllegalArgumentException ex) {
                throw invalidAddress();
            }
            boolean https = "https".equalsIgnoreCase(uri.getScheme());
            int port = uri.getPort();
            if ((!https && !"http".equalsIgnoreCase(uri.getScheme())) || uri.getHost() == null
                    || uri.getRawUserInfo() != null || uri.getRawAuthority().contains("%")
                    || uri.getRawAuthority().endsWith(":") || port == 0 || port > 65535)
                throw invalidAddress();
            // 域名不区分大小写。保留原始路径、查询和片段的大小写与转义，避免改变链接指向。
            return (https ? "https://" : "http://") + uri.getHost().toLowerCase(Locale.ROOT)
                    + (port < 0 || port == (https ? 443 : 80) ? "" : ":" + port)
                    + ("/".equals(uri.getRawPath()) ? "" : uri.getRawPath())
                    + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery())
                    + (uri.getRawFragment() == null ? "" : "#" + uri.getRawFragment());
        }

        private static SiteException invalidAddress() {
            return SiteException.invalid("请填写完整的 HTTP 或 HTTPS 网站地址，不能包含账号和密码");
        }
    }
}
