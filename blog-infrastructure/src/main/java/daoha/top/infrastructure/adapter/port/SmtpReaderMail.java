package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.identity.adapter.port.IReaderMail;
import daoha.top.domain.identity.model.valobj.ReaderChallenge;
import daoha.top.domain.identity.service.ReaderAccessException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/** 通过配置的 SMTP 邮箱发送一次性码；未配置时保留其他站点功能。 */
@Component
public class SmtpReaderMail implements IReaderMail {
    private final ObjectProvider<JavaMailSender> sender;
    private final String from;
    public SmtpReaderMail(ObjectProvider<JavaMailSender> sender, @Value("${personal-site.reader.mail-from:}") String from) {
        this.sender = sender;
        this.from = from;
    }

    public void deliver(String email, ReaderChallenge purpose, String code) {
        JavaMailSender smtp = sender.getIfAvailable();
        if (smtp == null || from.isBlank()) throw unavailable();
        String action = purpose == ReaderChallenge.VERIFY ? "验证注册邮箱" : "重置读者密码";
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(email);
        message.setSubject("个人博客 · " + action);
        message.setText("请在博客的" + action + "页面粘贴以下验证码：\n\n"
                + code + "\n\n验证码 15 分钟内有效，只能使用一次。若非本人操作，请忽略此邮件。");
        try {
            smtp.send(message);
        } catch (MailException failure) {
            throw unavailable();
        }
    }

    private ReaderAccessException unavailable() {
        return new ReaderAccessException(ReaderAccessException.Reason.UNAVAILABLE, "暂时无法发送验证邮件，请稍后重试");
    }
}
