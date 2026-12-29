package daoha.top.test.http;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.springframework.test.context.DynamicPropertyRegistry;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** 每个测试类独立启动回环 SMTP，直接解析 Maildir 收到的 MIME 邮件。 */
final class LocalSmtpInbox implements AutoCloseable {
    private static final Pattern CODE = Pattern.compile("(?m)^([0-9]{6})\\s*$");
    private Path inbox;
    private Process smtp;

    synchronized void configure(DynamicPropertyRegistry properties) throws Exception {
        if (smtp == null) {
            inbox = Files.createTempDirectory("blog-it-mail-");
            Path script = Path.of(LocalSmtpInbox.class.getResource("/mail/local_inbox.py").toURI());
            smtp = new ProcessBuilder(System.getenv("BLOG_TEST_INBOX_PYTHON"), script.toString(), inbox.toString())
                    .redirectErrorStream(true).start();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while ((!Files.exists(inbox.resolve("port")) || Files.size(inbox.resolve("port")) == 0)
                    && smtp.isAlive() && System.nanoTime() < deadline) Thread.sleep(40);
            assertTrue(smtp.isAlive() && Files.exists(inbox.resolve("port")), "回环 SMTP 启动失败，需要 Python 3.8–3.11");
        }
        String port = Files.readString(inbox.resolve("port")).strip();
        properties.add("spring.mail.host", () -> "127.0.0.1");
        properties.add("spring.mail.port", () -> port);
        properties.add("spring.mail.properties[mail.smtp.auth]", () -> "false");
        properties.add("spring.mail.properties[mail.smtp.starttls.enable]", () -> "false");
        properties.add("spring.mail.properties[mail.smtp.ssl.enable]", () -> "false");
        properties.add("personal-site.reader.mail-from", () -> "blog@example.test");
    }

    @Override
    public void close() throws Exception {
        if (smtp != null) {
            smtp.destroyForcibly();
            assertTrue(smtp.waitFor(5, TimeUnit.SECONDS));
        }
        if (inbox != null) {
            try (var paths = Files.walk(inbox)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    List<MimeMessage> messages(String email) throws Exception {
        var received = new ArrayList<MimeMessage>();
        try (var files = Files.list(inbox.resolve("maildir/new"))) {
            for (Path path : files.toList()) {
                try (InputStream input = Files.newInputStream(path)) {
                    MimeMessage mail = new MimeMessage(Session.getInstance(new Properties()), input);
                    if (email.equals(mail.getHeader("To", ""))) received.add(mail);
                }
            }
        }
        return received;
    }

    String codeFor(String email, String subject) throws Exception {
        return codeFor(email, subject, null);
    }

    String codeFor(String email, String subject, String olderCode) throws Exception {
        for (MimeMessage mail : messages(email)) {
            if (!mail.getSubject().contains(subject)) continue;
            assertTrue(mail.getSubject().contains("春日部邮局"));
            assertEquals(1, mail.getAllRecipients().length);
            var matcher = CODE.matcher((String) mail.getContent());
            assertTrue(matcher.find(), "实际收到的 MIME 邮件缺少验证码");
            String received = matcher.group(1);
            if (!received.equals(olderCode)) return received;
        }
        throw new AssertionError("未收到本次操作的验证邮件");
    }
}
