package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.identity.adapter.port.IIdentityMail;
import daoha.top.domain.identity.model.valobj.ReaderChallenge;
import daoha.top.domain.identity.model.valobj.AdminChallenge;
import daoha.top.domain.identity.service.IdentityAccessException;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import java.io.UnsupportedEncodingException;

/** 通过配置的 SMTP 邮箱发送一次性码；未配置时保留其他站点功能。 */
@Component
public class SmtpIdentityMail implements IIdentityMail {
    private static final Logger log = LoggerFactory.getLogger(SmtpIdentityMail.class);
    private final ObjectProvider<JavaMailSender> sender;
    private final String from;
    public SmtpIdentityMail(ObjectProvider<JavaMailSender> sender, @Value("${personal-site.reader.mail-from:}") String from) {
        this.sender = sender;
        this.from = from;
    }

    @Override
    public void deliver(String email, ReaderChallenge purpose, String code) {
        send(email, purpose == ReaderChallenge.VERIFY ? "验证注册邮箱" : "重置读者密码", code);
    }

    @Override
    public void deliver(String email, AdminChallenge purpose, String code) {
        send(email, purpose == AdminChallenge.BIND ? "绑定写作台找回邮箱" : "重置写作台密码", code);
    }

    private void send(String email, String action, String code) {
        JavaMailSender smtp = sender.getIfAvailable();
        if (smtp == null || from.isBlank()) {
            log.warn("验证邮件未配置，操作={}", action);
            throw unavailable();
        }
        try {
            MimeMessage message = smtp.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(from, "春日部邮局");
            helper.setTo(email);
            helper.setSubject("春日部邮局 · " + action);
            helper.setText("你正在春日部邮局" + action + "。请在原页面输入以下 6 位验证码。\n\n"
                    + code + "\n\n验证码 15 分钟内有效，只能使用一次。请勿转发。若非本人操作，请忽略此邮件。");
            smtp.send(message);
            log.info("发信服务器已接受验证邮件，操作={}", action);
        } catch (MailException | MessagingException | UnsupportedEncodingException failure) {
            // SMTP 异常原文可能包含收件地址或邮件正文。
            log.warn("验证邮件提交失败，操作={}，错误类型={}", action, failure.getClass().getSimpleName());
            throw unavailable();
        }
    }

    private IdentityAccessException unavailable() {
        return new IdentityAccessException(IdentityAccessException.Reason.UNAVAILABLE, "暂时无法发送验证邮件，请稍后重试");
    }
}
