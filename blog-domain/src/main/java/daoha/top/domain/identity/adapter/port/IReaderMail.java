package daoha.top.domain.identity.adapter.port;

import daoha.top.domain.identity.model.valobj.ReaderChallenge;

/** 读者验证邮件的投递端口。失败须抛出异常，由调用事务保留此前凭据。 */
public interface IReaderMail {
    void deliver(String email, ReaderChallenge purpose, String code);
}
