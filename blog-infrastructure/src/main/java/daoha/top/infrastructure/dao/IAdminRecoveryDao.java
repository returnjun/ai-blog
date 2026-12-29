package daoha.top.infrastructure.dao;

import daoha.top.infrastructure.dao.po.AdminUserPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/** 站主找回密码所需的行锁、已验证邮箱与临时凭据。 */
@Mapper
public interface IAdminRecoveryDao {
    AdminUserPO lockEnabled(@Param("username") String username);
    String verifiedEmail(@Param("id") long id);
    void bind(@Param("id") long id, @Param("email") String email);
    boolean coolingDown(@Param("id") long id, @Param("purpose") String purpose);
    String previousHash(@Param("id") long id, @Param("purpose") String purpose);
    void replace(@Param("id") long id, @Param("revision") LocalDateTime revision,
                 @Param("purpose") String purpose, @Param("email") String email, @Param("hash") String hash);
    String activeHash(@Param("id") long id, @Param("revision") LocalDateTime revision,
                      @Param("purpose") String purpose, @Param("email") String email);
    void failedAttempt(@Param("id") long id, @Param("purpose") String purpose);
    void clear(@Param("id") long id);
}
