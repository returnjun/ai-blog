package daoha.top.domain.letter.service;

import daoha.top.domain.letter.adapter.port.IFutureLetterMail;
import daoha.top.domain.letter.adapter.repository.IFutureLetterRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class FutureLetterDelivery {
    private static final Logger LOG = LoggerFactory.getLogger(FutureLetterDelivery.class);
    private final IFutureLetterRepository letters;
    private final IFutureLetterMail mail;

    public FutureLetterDelivery(IFutureLetterRepository letters, IFutureLetterMail mail) {
        this.letters = letters;
        this.mail = mail;
    }

    /** 先提交领取事务再连接 SMTP。发送过程中不占用数据库连接或行锁。 */
    public boolean deliverNext() {
        var claimed = letters.claimNext();
        if (claimed.isEmpty()) return false;
        var task = claimed.get();
        boolean sent = false;
        int retry = 0;
        if (task.email() != null && task.attempt() <= 4) {
            try {
                mail.send(task.email(), task.subject(), task.body());
                sent = true;
            } catch (RuntimeException failure) {
                retry = switch (task.attempt()) {
                    case 1 -> 60;
                    case 2 -> 300;
                    case 3 -> 1800;
                    default -> 0;
                };
                // 邮件异常原文可能包含地址或信件内容。
                LOG.warn("未来信 {} 第 {} 次投递失败，错误类型 {}", task.id(), task.attempt(),
                        failure.getClass().getSimpleName());
            }
        }
        if (!letters.finish(task, sent, retry)) LOG.warn("未来信 {} 的投递租约已变更", task.id());
        return true;
    }
}
