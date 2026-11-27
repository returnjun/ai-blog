package daoha.top.infrastructure.dao.po;

import lombok.Data;

/** 读者账户表记录，密码哈希只进入身份服务。 */
@Data
public class ReaderAccountPO {
    private Long id;
    private String email;
    private String nickname;
    private String passwordHash;
    private String status;
}
