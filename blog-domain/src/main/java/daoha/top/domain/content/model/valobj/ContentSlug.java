package daoha.top.domain.content.model.valobj;

import java.util.regex.Pattern;

/** 文章网址标识格式。 */
public final class ContentSlug {
    private static final Pattern WORDS = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");
    private ContentSlug() {}
    public static boolean isValid(String value, int maxLength) {
        return value != null && value.length() <= maxLength && WORDS.matcher(value).matches();
    }
}
