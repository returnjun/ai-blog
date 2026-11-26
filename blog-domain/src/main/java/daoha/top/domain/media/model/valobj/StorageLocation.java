package daoha.top.domain.media.model.valobj;

/** 媒体的实际存储位置。本地文件的 bucket 为空，云文件需保留上传时使用的桶。 */
public record StorageLocation(String provider, String bucket, String key) {}
