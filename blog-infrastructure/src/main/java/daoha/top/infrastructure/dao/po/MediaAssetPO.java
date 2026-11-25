package daoha.top.infrastructure.dao.po;

import lombok.Data;

import java.time.LocalDateTime;

/** 对应 media_asset，记录一个文件的主存储位置和访问状态。 */
@Data
public class MediaAssetPO {
    /** 数据库分配的媒体 ID，正文通过 /media/{id} 引用。 */
    private Long id;
    /** 上传者的管理员 ID。 */
    private Long ownerId;
    /** 主存储类型，可取 LOCAL、COS 或 ALIYUN_OSS。 */
    private String storageProvider;
    /** 云存储桶名，本地文件取 null。 */
    private String bucket;
    /** 本地相对路径或完整的云对象键，区分大小写。 */
    private String objectKey;
    /** 数据库从存储类型、桶和对象键生成的 32 字节摘要，只读。 */
    private byte[] storageLocationHash;
    /** 上传时的原始文件名。 */
    private String originalName;
    /** 文件 MIME 类型。 */
    private String mimeType;
    /** 实际文件大小，单位为字节。 */
    private Long sizeBytes;
    /** 图像或视频宽度（像素），与高度同时有值或同时为空。 */
    private Integer width;
    /** 图像或视频高度（像素）。 */
    private Integer height;
    /** 音视频时长（毫秒），可空。 */
    private Long durationMs;
    /** 访问范围，可取 PRIVATE 或 PUBLIC。 */
    private String visibility;
    /** 文件状态，可取 UPLOADING、READY 或 DELETING。 */
    private String status;
    /** 创建时间，UTC。 */
    private LocalDateTime createdAt;
    /** 数据库维护的最近修改时间，UTC。 */
    private LocalDateTime updatedAt;
}
