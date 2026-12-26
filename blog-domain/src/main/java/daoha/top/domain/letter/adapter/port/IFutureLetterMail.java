package daoha.top.domain.letter.adapter.port;

/** 仅限已验证的读者本人。返回表示 SMTP 服务器已接受这封信。 */
public interface IFutureLetterMail {
    void send(String email, String subject, String body);
}
