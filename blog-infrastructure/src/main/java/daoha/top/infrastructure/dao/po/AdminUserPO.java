package daoha.top.infrastructure.dao.po;

import lombok.Data;
import lombok.ToString;

import java.time.LocalDateTime;

/** 站主管理员，映射 admin_user。 */
@Data
public class AdminUserPO {

    /** 数据库生成的管理员 ID。 */
    private Long id;

    /** 唯一登录名，保存小写且去除首尾空格。 */
    private String username;

    /** 由应用生成的密码哈希，禁止写入日志。 */
    @ToString.Exclude
    private String passwordHash;

    /** 对外展示的昵称。 */
    private String nickname;

    /** 可为空的联系邮箱。 */
    private String email;

    /** 头像对应的媒体 ID，可为空。 */
    private Long avatarMediaId;

    /** 账号状态，ENABLED 或 DISABLED。 */
    private String status;

    /** 数据库记录的 UTC 创建时间。 */
    private LocalDateTime createdAt;

    /** 数据库维护的 UTC 更新时间。 */
    private LocalDateTime updatedAt;
}
