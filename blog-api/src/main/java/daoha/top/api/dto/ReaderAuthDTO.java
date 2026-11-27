package daoha.top.api.dto;

/** 读者身份接口传输对象；仅返回当前读者资料，没有密码及会话令牌字段。 */
public final class ReaderAuthDTO {
    private ReaderAuthDTO() {}
    public record Email(String email) {}
    public record Verify(String email, String code, String nickname, String password) {}
    public record Login(String email, String password) {}
    public record Reset(String email, String code, String password) {}
    public record Profile(long id, String nickname, String email) {}
}
