package daoha.top.domain.media.model.entity;

import daoha.top.domain.media.model.valobj.StorageLocation;

/** 存储位置用于服务端读取，页面和正文始终引用稳定的媒体 ID。 */
public record MediaAsset(long id, long ownerId, String name, String mime, long size, String visibility,
                         String status, StorageLocation location) {
    public boolean ready() { return "READY".equals(status); }
    public boolean isPublic() { return "PUBLIC".equals(visibility); }
}
