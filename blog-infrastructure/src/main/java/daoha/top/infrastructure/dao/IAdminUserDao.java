package daoha.top.infrastructure.dao;

import daoha.top.infrastructure.dao.po.AdminUserPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 管理员账号的持久化操作。 */
@Mapper
public interface IAdminUserDao {

    /** 首次建号时，取得当前数据库专用的连接级互斥锁。 */
    Boolean acquireInitializationLock();

    /** 在获取锁的同一数据库连接上释放。 */
    Boolean releaseInitializationLock();

    /** 创建无头像的账号并回填自增 ID，昵称和状态可采用默认值。 */
    int insert(AdminUserPO admin);

    /** 按 ID 读取账号资料，密码哈希只在登录查询中读取。 */
    AdminUserPO findById(@Param("id") long id);

    /** 按规范化登录名读取启用账号及其密码哈希。 */
    AdminUserPO findEnabledByUsername(@Param("username") String username);

    /** 按 ID 稳定分页列出管理资料，支持按账号状态筛选。 */
    List<AdminUserPO> list(@Param("status") String status, @Param("offset") long offset, @Param("limit") int limit);

    /** 保存昵称、邮箱和头像，传入空值可移除邮箱或头像。更换头像前在同一事务锁定并校验新媒体。 */
    int updateProfile(AdminUserPO admin);

    /** 仅允许仍启用、版本与凭据都未变的账号更新密码。 */
    int changePassword(@Param("id") long id, @Param("revision") LocalDateTime revision,
                       @Param("oldHash") String oldHash, @Param("newHash") String newHash);

    /** 启用或停用指定管理员。 */
    int updateStatus(@Param("id") long id, @Param("status") String status);

    /** 删除已停用的账号，仍拥有内容或媒体时由外键阻止删除。 */
    int deleteDisabled(@Param("id") long id);
}
