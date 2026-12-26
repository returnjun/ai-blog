package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.letter.adapter.port.IFutureLetterMail;
import jakarta.mail.MessagingException;
import java.io.UnsupportedEncodingException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

@Component
public class SmtpFutureLetterMail implements IFutureLetterMail {
    private final ObjectProvider<JavaMailSender> sender;
    private final String from;

    public SmtpFutureLetterMail(ObjectProvider<JavaMailSender> sender,
                                @Value("${personal-site.reader.mail-from:}") String from) {
        this.sender = sender;
        this.from = from;
    }

    @Override public void send(String email, String subject, String body) {
        var smtp = sender.getIfAvailable();
        if (smtp == null || from.isBlank()) throw new IllegalStateException("未来信邮件服务未配置");
        try {
            var message = smtp.createMimeMessage();
            var helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(from, "春日部邮局");
            helper.setTo(email);
            helper.setSubject("春日部邮局 · " + subject);
            helper.setText("这是一封你曾经写给自己的信。今天，它如约抵达了。\n\n" + body, false);
            smtp.send(message);
        } catch (MessagingException | UnsupportedEncodingException failure) {
            throw new IllegalStateException("未来信邮件组装失败");
        }
    }
}
