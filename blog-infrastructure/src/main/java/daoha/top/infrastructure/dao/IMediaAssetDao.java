package daoha.top.infrastructure.dao;

import daoha.top.infrastructure.dao.po.MediaAssetPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 媒体上传、访问、主存储迁移与删除。条件写入返回 0 表示没有记录满足操作条件。 */
@Mapper
public interface IMediaAssetDao {
    /** 建立私密的上传中记录，生成的 ID 回填到 media。 */
    int insertUploading(MediaAssetPO media);

    /** 管理员查看自己的媒体，包括上传中和等待删除的记录。 */
    MediaAssetPO findOwned(@Param("ownerId") long ownerId, @Param("id") long id);

    /** 在事务内锁定媒体。保存正文前按 ID 升序锁定涉及的媒体，核对新引用均为 READY。 */
    MediaAssetPO findOwnedForUpdate(@Param("ownerId") long ownerId, @Param("id") long id);

    /** 访客读取媒体时仅返回已经就绪的公开文件。 */
    MediaAssetPO findPublicReady(@Param("id") long id);

    /** 后台按创建时间倒序分页；状态和可见性可传 null 表示全部。 */
    List<MediaAssetPO> listOwned(@Param("ownerId") long ownerId, @Param("status") String status,
                                 @Param("visibility") String visibility, @Param("offset") long offset,
                                 @Param("limit") int limit);

    /** 统计相同筛选条件下的媒体数，用于后台分页。 */
    long countOwned(@Param("ownerId") long ownerId, @Param("status") String status,
                    @Param("visibility") String visibility);

    /** 上传完成后记录大小、尺寸和时长，仅允许从 UPLOADING 转为 READY。 */
    int completeUpload(@Param("ownerId") long ownerId, @Param("id") long id,
                       @Param("sizeBytes") long sizeBytes, @Param("width") Integer width,
                       @Param("height") Integer height, @Param("durationMs") Long durationMs);

    /** 显式调整已就绪文件的公开或私密状态。 */
    int updateVisibility(@Param("ownerId") long ownerId, @Param("id") long id,
                         @Param("visibility") String visibility);

    /** 文件复制并校验后切换主位置；旧位置摘要防止覆盖其他迁移，媒体 ID 保持稳定。 */
    int moveStorage(@Param("ownerId") long ownerId, @Param("id") long id,
                    @Param("expectedHash") byte[] expectedHash, @Param("provider") String provider,
                    @Param("bucket") String bucket, @Param("objectKey") String objectKey);

    /**
     * 查询全站头像、封面、图标和正文的引用，包含草稿、私密和回收站内容。
     * 结果用于向管理员说明占用情况。是否可以开始删除，以 markDeleting 返回 1 且事务提交为准。
     */
    boolean hasReferences(@Param("id") long id);

    int revokeScheduledDisclosure(@Param("ownerId") long ownerId, @Param("id") long id);

    /**
     * 删除的第一阶段。后台须先确认 UPLOADING 文件的上传任务已停止，再清理此类文件。
     * 在事务内调用 findOwnedForUpdate 锁定媒体，再调用本方法校验引用并标记 DELETING。
     * 返回 1 并成功提交后，才可进入存储清理阶段。
     */
    int markDeleting(@Param("ownerId") long ownerId, @Param("id") long id);

    /**
     * 删除的第二阶段，包括失败后的重试。开启新事务，以 findOwnedForUpdate 重新锁定原媒体 ID。
     * 记录存在且状态为 DELETING 时，按此次读取的存储类型、桶和对象键删除文件，全程持有行锁。
     * 确认文件已删除或已不存在后，调用本方法移除元数据并提交。存储操作失败时回滚，保留记录待重试。
     * 记录已不存在或状态已变更时直接结束，防止并发重试按旧位置误删新文件。
     */
    int deleteAfterStorageRemoval(@Param("ownerId") long ownerId, @Param("id") long id);
}
