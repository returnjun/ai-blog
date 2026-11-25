package daoha.top.test.dao;

import daoha.top.infrastructure.dao.IAdminUserDao;
import daoha.top.infrastructure.dao.ICategoryDao;
import daoha.top.infrastructure.dao.ISiteSettingDao;
import daoha.top.infrastructure.dao.po.AdminUserPO;
import daoha.top.infrastructure.dao.po.CategoryPO;
import daoha.top.infrastructure.dao.po.SiteSettingPO;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** 验证账号凭据、公开分类统计以及 MySQL JSON 配置的真实读写。 */
class AdminCategorySettingMapperIT extends MapperIntegrationSupport {

    @Test
    void accountCredentialAndProfileAreReadSeparately() {
        IAdminUserDao users = mapper(IAdminUserDao.class);
        AdminUserPO profile = users.findById(ownerId());
        assertNull(profile.getPasswordHash());
        assertNotNull(profile.getCreatedAt());
        assertNotNull(profile.getUpdatedAt());
        AdminUserPO credential = users.findEnabledByUsername(profile.getUsername());
        assertEquals(64, credential.getPasswordHash().length());
        assertFalse(credential.toString().contains(credential.getPasswordHash()));
        assertEquals(0, users.deleteDisabled(ownerId()));

        // 账号自增 ID 在插入后才生成，头像须在建号后由本账号登记。
        String objectKey = "avatar/" + UUID.randomUUID();
        jdbc().update("INSERT INTO media_asset (owner_id, object_key, original_name, mime_type) VALUES (?, ?, '头像', 'image/png')",
                ownerId(), objectKey);
        Long avatar = jdbc().queryForObject("SELECT id FROM media_asset WHERE owner_id = ? AND object_key = ?",
                Long.class, ownerId(), objectKey);
        AdminUserPO another = new AdminUserPO();
        another.setUsername("it-" + UUID.randomUUID());
        another.setPasswordHash(credential.getPasswordHash());
        another.setAvatarMediaId(avatar);
        users.insert(another);
        assertNull(users.findById(another.getId()).getAvatarMediaId());
        profile.setAvatarMediaId(avatar);
        assertEquals(0, users.updateProfile(profile));
        jdbc().update("UPDATE media_asset SET status = 'READY' WHERE id = ?", avatar);
        another.setNickname("测试账号");
        assertEquals(0, users.updateProfile(another));
        profile.setNickname("站主");
        profile.setEmail("owner@example.test");
        assertEquals(1, users.updateProfile(profile));
        assertEquals("站主", users.findById(ownerId()).getNickname());
        assertEquals(avatar, users.findById(ownerId()).getAvatarMediaId());
        profile.setAvatarMediaId(null);
        profile.setEmail(null);
        users.updateProfile(profile);
        assertNull(users.findById(ownerId()).getEmail());
        jdbc().update("DELETE FROM media_asset WHERE id = ? AND owner_id = ?", avatar, ownerId());
        String nextHash = jdbc().queryForObject("SELECT SHA2(UUID(), 256)", String.class);
        assertEquals(1, users.changePassword(ownerId(), credential.getPasswordHash(), nextHash));
        assertEquals(0, users.changePassword(ownerId(), credential.getPasswordHash(), nextHash));
        assertEquals(nextHash, users.findEnabledByUsername(profile.getUsername()).getPasswordHash());
        assertEquals(1, users.updateStatus(ownerId(), "DISABLED"));
        assertNull(users.findEnabledByUsername(profile.getUsername()));
        assertTrue(users.list("DISABLED", 0, 20).stream()
                .anyMatch(row -> row.getId() == ownerId() && row.getPasswordHash() == null));
        assertEquals(1, users.deleteDisabled(ownerId()));
        assertNull(users.findById(ownerId()));
    }

    @Test
    void publicCategoryCountsOmitDraftsPrivateTrashAndPages() {
        ICategoryDao categories = mapper(ICategoryDao.class);
        String slug = "it-" + UUID.randomUUID();
        CategoryPO category = new CategoryPO();
        category.setName("数据库-" + slug);
        category.setSlug(slug);
        assertEquals(1, categories.insert(category));
        long id = category.getId();
        assertEquals(id, categories.findBySlug(slug).getId());
        assertEquals(0, categories.findById(id).getSortOrder());
        assertTrue(categories.listAll().stream().anyMatch(row -> row.getId() == id));
        assertTrue(categories.listPublic().stream().noneMatch(row -> row.getId() == id));
        category.setName("技术-" + slug);
        category.setSortOrder(7);
        assertEquals(1, categories.update(category));
        assertEquals(7, categories.findById(id).getSortOrder());

        String fixture = """
                INSERT INTO article (owner_id, category_id, slug, title, article_type, status,
                                     visibility, published_at, deleted_at)
                VALUES (?, ?, ?, '公开分类统计', ?, ?, ?, UTC_TIMESTAMP(6), ?)
                """;
        for (List<String> row : List.of(List.of("TECH", "PUBLISHED", "PUBLIC"),
                List.of("PAGE", "PUBLISHED", "PUBLIC"), List.of("DIARY", "PUBLISHED", "PRIVATE"),
                List.of("LIFE", "DRAFT", "PUBLIC"), List.of("TECH", "OFFLINE", "PUBLIC"))) {
            jdbc().update(fixture, ownerId(), id, UUID.randomUUID().toString(), row.get(0), row.get(1), row.get(2), null);
        }
        jdbc().update(fixture, ownerId(), id, UUID.randomUUID().toString(), "TECH", "PUBLISHED", "PUBLIC", "2026-01-01");
        assertEquals(1, categories.countPublicArticles(id));
        assertTrue(categories.listPublic().stream().anyMatch(row -> row.getId() == id));
        assertThrows(DataAccessException.class, () -> categories.deleteById(id));
        jdbc().update("DELETE FROM article WHERE owner_id = ? AND category_id = ?", ownerId(), id);
        assertEquals(1, categories.deleteById(id));
        assertNull(categories.findById(id));
    }

    @Test
    void settingsKeepTheirJsonTypesAndRespectInsertAndUpdateSemantics() {
        ISiteSettingDao settings = mapper(ISiteSettingDao.class);
        assertNotNull(settings.findByKey("site_timezone").getUpdatedAt());
        assertTrue(settings.listAll().stream().anyMatch(row -> "page_size".equals(row.getSettingKey())));
        SiteSettingPO value = new SiteSettingPO();
        value.setSettingKey("it-" + UUID.randomUUID());
        value.setSettingValue("10");
        assertEquals(0, settings.update(value));
        assertEquals(1, settings.insert(value));
        assertThrows(DataAccessException.class, () -> settings.insert(value));
        assertEquals("10", settings.findByKey(value.getSettingKey()).getSettingValue());
        value.setSettingValue("\"中文🐼\"");
        assertEquals(1, settings.update(value));
        assertEquals(value.getSettingValue(), settings.findByKey(value.getSettingKey()).getSettingValue());
        value.setSettingValue("true");
        settings.upsert(value);
        assertEquals("true", settings.findByKey(value.getSettingKey()).getSettingValue());
        assertEquals(1, settings.deleteByKey(value.getSettingKey()));
        assertNull(settings.findByKey(value.getSettingKey()));
        value.setSettingValue("[1]");
        settings.upsert(value);
        assertEquals("[1]", settings.findByKey(value.getSettingKey()).getSettingValue());
        value.setSettingValue("invalid JSON");
        assertThrows(DataAccessException.class, () -> settings.update(value));
    }
}
