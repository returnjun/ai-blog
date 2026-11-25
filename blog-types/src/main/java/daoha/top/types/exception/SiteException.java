package daoha.top.types.exception;

/** 可向调用者说明的业务错误。由入口层转换为对应的 HTTP 状态。 */
public final class SiteException extends RuntimeException {
    public enum Kind { INVALID, NOT_FOUND, CONFLICT }
    private final Kind kind;

    private SiteException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() { return kind; }

    public static SiteException invalid(String message) { return new SiteException(Kind.INVALID, message); }
    public static SiteException notFound(String message) { return new SiteException(Kind.NOT_FOUND, message); }
    public static SiteException conflict(String message) { return new SiteException(Kind.CONFLICT, message); }
}
