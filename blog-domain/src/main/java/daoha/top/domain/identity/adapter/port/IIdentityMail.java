package daoha.top.domain.identity.adapter.port;

import daoha.top.domain.identity.model.valobj.ReaderChallenge;
import daoha.top.domain.identity.model.valobj.AdminChallenge;

/** 站主与读者共用 SMTP 投递，验证码的签发、核销与用途分别隔离。 */
public interface IIdentityMail {
    void deliver(String email, ReaderChallenge purpose, String code);
    void deliver(String email, AdminChallenge purpose, String code);
}
