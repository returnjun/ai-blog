package daoha.top.domain.decision.model.valobj;

import daoha.top.types.exception.SiteException;

public final class DecisionText {
    private DecisionText() {}

    public static String title(String value) {
        String text = normalize(value, 80, "决定");
        if (text.isBlank() || text.contains("\n") || text.contains("\t"))
            throw SiteException.invalid("请用一句话写下决定，最多 80 字");
        return text;
    }

    public static String detail(String value) { return normalize(value, 1000, "补充说明"); }

    public static String comment(String value) {
        String text = normalize(value, 1000, "留言");
        if (text.isBlank()) throw SiteException.invalid("请写下留言");
        return text;
    }

    private static String normalize(String value, int limit, String field) {
        String text = value == null ? "" : value.strip().replace("\r\n", "\n").replace('\r', '\n');
        if (text.codePointCount(0, text.length()) > limit
                || text.codePoints().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\t')) {
            throw SiteException.invalid(field + "仅支持纯文本，最多 " + limit + " 字");
        }
        return text;
    }
}
