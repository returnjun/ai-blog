package daoha.top.test.dao;

import daoha.top.infrastructure.dao.IMediaAssetDao;
import daoha.top.infrastructure.dao.po.MediaAssetPO;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 在真实 MySQL 上验证上传、访问范围、主存储迁移和跨表引用保护。 */
class MediaAssetMapperIT extends MapperIntegrationSupport {

    private MediaAssetPO startUpload(IMediaAssetDao media, long ownerId) {
        MediaAssetPO upload = new MediaAssetPO();
        upload.setOwnerId(ownerId);
        upload.setObjectKey("验证/" + UUID.randomUUID() + ".png");
        upload.setOriginalName("封面图.png");
        upload.setMimeType("image/png");
        assertEquals(1, media.insertUploading(upload));
        assertNotNull(upload.getId());
        return upload;
    }

    @Test
    void uploadVisibilityPaginationAndStorageMigration() {
        IMediaAssetDao media = mapper(IMediaAssetDao.class);
        long owner = ownerId();
        long other = otherOwnerId();
        long before = media.countOwned(owner, null, null);
        MediaAssetPO upload = startUpload(media, owner);
        long id = upload.getId();
        MediaAssetPO pending = media.findOwnedForUpdate(owner, id);
        assertNotNull(pending);
        assertEquals("LOCAL", pending.getStorageProvider());
        assertNull(pending.getBucket());
        assertEquals("PRIVATE", pending.getVisibility());
        assertEquals("UPLOADING", pending.getStatus());
        assertEquals("封面图.png", pending.getOriginalName());
        assertEquals("image/png", pending.getMimeType());
        assertEquals(upload.getObjectKey(), pending.getObjectKey());
        assertNotNull(pending.getCreatedAt());
        assertNotNull(pending.getUpdatedAt());
        assertNull(media.findOwned(other, id));
        assertNull(media.findOwnedForUpdate(other, id));
        assertNull(media.findPublicReady(id));
        assertEquals(0, media.updateVisibility(owner, id, "PUBLIC"));
        assertEquals(0, media.completeUpload(other, id, 7, null, null, null));

        assertEquals(1, media.completeUpload(owner, id, 312, 21, 34, 500L));
        assertEquals(0, media.completeUpload(owner, id, 999, null, null, null));
        assertNull(media.findPublicReady(id));
        assertEquals(0, media.updateVisibility(other, id, "PUBLIC"));
        assertEquals(1, media.updateVisibility(owner, id, "PUBLIC"));
        MediaAssetPO ready = media.findPublicReady(id);
        assertEquals("READY", ready.getStatus());
        assertEquals(312L, ready.getSizeBytes().longValue());
        assertEquals(21, ready.getWidth().intValue());
        assertEquals(34, ready.getHeight().intValue());
        assertEquals(500L, ready.getDurationMs().longValue());
        assertEquals(owner, ready.getOwnerId().longValue());

        byte[] oldLocation = ready.getStorageLocationHash();
        assertEquals(32, oldLocation.length);
        String cloudKey = "uploads/" + UUID.randomUUID();
        assertEquals(0, media.moveStorage(other, id, oldLocation, "COS", "photos", cloudKey));
        assertEquals(1, media.moveStorage(owner, id, oldLocation, "COS", "photos", cloudKey));
        assertEquals(0, media.moveStorage(owner, id, oldLocation, "COS", "other", cloudKey));
        MediaAssetPO moved = media.findPublicReady(id);
        assertEquals(id, moved.getId().longValue());
        assertEquals("COS", moved.getStorageProvider());
        assertEquals("photos", moved.getBucket());
        assertEquals(cloudKey, moved.getObjectKey());
        assertFalse(Arrays.equals(oldLocation, moved.getStorageLocationHash()));

        MediaAssetPO newer = startUpload(media, owner);
        assertEquals(before + 2, media.countOwned(owner, null, null));
        List<MediaAssetPO> firstPage = media.listOwned(owner, null, null, 0, 1);
        assertEquals(newer.getId(), firstPage.get(0).getId());
        assertEquals(id, media.listOwned(owner, null, null, 1, 1).get(0).getId().longValue());
        assertTrue(media.listOwned(owner, "READY", "PUBLIC", 0, 100)
                        .stream().anyMatch(item -> item.getId().equals(id)));
        assertTrue(media.countOwned(owner, "READY", "PUBLIC") >= 1);
        assertEquals(1, media.updateVisibility(owner, id, "PRIVATE"));
        assertNull(media.findPublicReady(id));
    }

    @Test
    void deletionRejectsEveryReferenceIncludingPrivateDraftsAndTrash() {
        IMediaAssetDao media = mapper(IMediaAssetDao.class);
        long owner = ownerId();
        long other = otherOwnerId();
        long id = startUpload(media, owner).getId();
        assertEquals(1, media.completeUpload(owner, id, 17, null, null, null));
        assertNotNull(media.findOwnedForUpdate(owner, id));
        String slug = "ref-" + UUID.randomUUID();
        String link = "![图](/media/" + id + "?size=small)";
        // 用另一个账号创建私密草稿并移入回收站，所有者和可见性均不能掩盖跨表引用。
        jdbc().update("INSERT INTO article(owner_id, slug, article_type, body_markdown, deleted_at) "
                      + "VALUES (?, ?, 'DIARY', ?, UTC_TIMESTAMP(6))", other, slug, link);
        assertProtected(media, owner, id);
        jdbc().update("UPDATE article SET body_markdown = ?, cover_media_id = ? WHERE slug = ?",
                      "/media/" + id + "0", id, slug);
        assertProtected(media, owner, id);
        jdbc().update("UPDATE article SET cover_media_id = NULL WHERE slug = ?", slug);
        assertFalse(media.hasReferences(id), "较长 ID 的前缀不能被当成同一个文件");

        jdbc().update("INSERT INTO project(owner_id, slug, body_markdown, deleted_at) "
                      + "VALUES (?, ?, ?, UTC_TIMESTAMP(6))", other, slug, "/media/0" + id);
        assertProtected(media, owner, id);
        jdbc().update("UPDATE project SET body_markdown = '', cover_media_id = ? WHERE slug = ?", id, slug);
        assertProtected(media, owner, id);
        jdbc().update("UPDATE project SET cover_media_id = NULL WHERE slug = ?", slug);

        jdbc().update("INSERT INTO tool_catalog(owner_id, slug, description, deleted_at) "
                      + "VALUES (?, ?, ?, UTC_TIMESTAMP(6))", other, slug, link);
        assertProtected(media, owner, id);
        jdbc().update("UPDATE tool_catalog SET description = '', icon_media_id = ? WHERE slug = ?", id, slug);
        assertProtected(media, owner, id);
        jdbc().update("UPDATE tool_catalog SET icon_media_id = NULL WHERE slug = ?", slug);
        jdbc().update("UPDATE admin_user SET avatar_media_id = ? WHERE id = ?", id, other);
        assertProtected(media, owner, id);
        jdbc().update("UPDATE admin_user SET avatar_media_id = NULL WHERE id = ?", other);
        assertFalse(media.hasReferences(id));

        assertEquals(0, media.deleteAfterStorageRemoval(owner, id));
        assertEquals(0, media.markDeleting(other, id));
        assertEquals(1, media.markDeleting(owner, id));
        assertEquals("DELETING", media.findOwned(owner, id).getStatus());
        assertNull(media.findPublicReady(id));
        assertEquals(0, media.markDeleting(owner, id));
        assertEquals(0, media.completeUpload(owner, id, 17, null, null, null));
        assertEquals(0, media.updateVisibility(owner, id, "PUBLIC"));
        assertEquals(0, media.deleteAfterStorageRemoval(other, id));
        // 模拟旧写入方直接保存了引用，最终清理也会重新检查实际正文。
        jdbc().update("UPDATE article SET body_markdown = ? WHERE slug = ?", link, slug);
        assertEquals(0, media.deleteAfterStorageRemoval(owner, id));
        jdbc().update("UPDATE article SET body_markdown = '' WHERE slug = ?", slug);
        assertEquals(1, media.deleteAfterStorageRemoval(owner, id));
        assertNull(media.findOwned(owner, id));
        assertEquals(0, media.deleteAfterStorageRemoval(owner, id));
    }

    private void assertProtected(IMediaAssetDao media, long owner, long id) {
        assertTrue(media.hasReferences(id));
        assertEquals(0, media.markDeleting(owner, id));
    }
}
