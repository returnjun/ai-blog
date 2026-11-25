package daoha.top.domain.content.model.valobj;

import java.util.regex.Pattern;

/** 文章与分类共有的稳定地址格式，各自的字段长度由调用方指定。 */
public final class ContentSlug {
    private static final Pattern WORDS = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");
    private ContentSlug() {}
    public static boolean isValid(String value, int maxLength) {
        return value != null && value.length() <= maxLength && WORDS.matcher(value).matches();
    }
}
