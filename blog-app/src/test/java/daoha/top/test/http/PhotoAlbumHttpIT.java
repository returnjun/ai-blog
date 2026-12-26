package daoha.top.test.http;

import com.fasterxml.jackson.databind.JsonNode;
import daoha.top.infrastructure.dao.IAdminUserDao;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.LinkedMultiValueMap;

import static org.junit.jupiter.api.Assertions.*;

/** 真实 HTTP、MySQL、文件存储和会话验证。相册授权不扩大源文件访问范围。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PhotoAlbumHttpIT {
    private static final String ADMIN = "/api/v1/admin/albums", PUBLIC = "/api/v1/albums";
    private static final String MEDIA = "/api/v1/admin/media";

    @TempDir static Path uploads;
    @DynamicPropertySource static void mediaStorage(DynamicPropertyRegistry properties) {
        properties.add("personal-site.upload-dir", () -> uploads.toString());
    }

    @Autowired TestRestTemplate http;
    @Autowired IAdminUserDao admins;
    @Autowired JdbcTemplate db;

    @Test void publicationRequiresConsentAndRevokesIndividualPhotoUrlsOnRemovalOrWithdrawal() throws Exception {
        try (var owner = AdminHttpFixture.create(admins, http)) {
            try {
                byte[] pixels = png(0x224466);
                long a = upload(owner, "北京的雪.png", pixels);
                long b = upload(owner, "山间.png", png(0x803441));
                var empty = ok(write(owner, HttpMethod.POST, ADMIN, album(0, "PRIVATE", null, List.of(), List.of())));
                long id = empty.path("id").asLong();
                String manage = ADMIN + "/" + id, album = PUBLIC + "/" + id;
                String first = album + "/photos/" + a, second = album + "/photos/" + b;
                assertEquals(0, empty.path("photoCount").asInt(-1));
                assertFalse(listed(id));
                assertEquals(404, http.getForEntity(album, JsonNode.class).getStatusCode().value());
                var two = List.of(a, b);
                var privateAlbum = ok(write(owner, HttpMethod.PUT, manage, album(1, "PRIVATE", null, two, List.of())));
                assertEquals(a, privateAlbum.path("coverMediaId").asLong());
                assertEquals(2, privateAlbum.path("version").asInt());
                assertEquals(404, read(first).getStatusCode().value());
                assertEquals(409, write(owner, HttpMethod.DELETE, MEDIA + "/" + a, null).getStatusCode().value());
                assertEquals(400, write(owner, HttpMethod.PUT, manage,
                        album(2, "PUBLIC", b, two, List.of(a))).getStatusCode().value());
                assertFalse(listed(id));
                var published = ok(write(owner, HttpMethod.PUT, manage, album(2, "PUBLIC", b, two, two)));
                assertEquals(published, ok(http.getForEntity(album, JsonNode.class)));
                assertTrue(listed(id));
                assertEquals(b, published.path("coverMediaId").asLong());
                assertEquals("照片 1", published.at("/photos/0/caption").asText());
                assertEquals(b, published.at("/photos/1/mediaId").asLong());
                var response = read(first);
                assertEquals(HttpStatus.OK, response.getStatusCode());
                assertEquals("no-store", response.getHeaders().getCacheControl());
                assertEquals(MediaType.IMAGE_PNG, response.getHeaders().getContentType());
                assertArrayEquals(pixels, response.getBody());
                assertEquals(404, read("/media/" + a).getStatusCode().value());
                assertEquals("PRIVATE", db.queryForObject("SELECT visibility FROM media_asset WHERE id=?", String.class, a));
                assertEquals(409, write(owner, HttpMethod.PUT, manage,
                        album(2, "PRIVATE", null, two, List.of())).getStatusCode().value());
                assertEquals(409, write(owner, HttpMethod.DELETE, manage + "?version=2", null).getStatusCode().value());
                ok(write(owner, HttpMethod.PUT, manage, album(3, "PUBLIC", null, List.of(b), List.of())));
                assertEquals(404, read(first).getStatusCode().value());
                assertEquals(200, read(second).getStatusCode().value());
                assertEquals(400, write(owner, HttpMethod.PUT, manage,
                        album(4, "PUBLIC", null, two, List.of())).getStatusCode().value());
                ok(write(owner, HttpMethod.PUT, manage, album(4, "PUBLIC", null, two, List.of(a))));
                assertEquals(200, read(first).getStatusCode().value());
                ok(write(owner, HttpMethod.PUT, manage, album(5, "PRIVATE", null, two, List.of())));
                assertEquals(404, read(first).getStatusCode().value());
                assertEquals(404, read(second).getStatusCode().value());
                assertFalse(listed(id));
                ok(write(owner, HttpMethod.DELETE, manage + "?version=6", null));
                assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM photo_album_item WHERE album_id=?", Integer.class, id));
                assertEquals(7, db.queryForObject("""
                        SELECT COUNT(*) FROM studio_activity WHERE owner_id=? AND resource_id=?
                            AND action IN ('ALBUM_CREATE','ALBUM_EDIT','ALBUM_DELETE')
                        """, Integer.class, owner.id(), id));
                ok(write(owner, HttpMethod.DELETE, MEDIA + "/" + a, null));
                ok(write(owner, HttpMethod.DELETE, MEDIA + "/" + b, null));
            } finally { cleanup(owner); }
        }
    }

    @Test void privatePhotosRequireMembershipAndOwnerAndAllChangesAreAtomic() throws Exception {
        assertEquals(401, http.getForEntity(ADMIN, JsonNode.class).getStatusCode().value());
        try (var owner = AdminHttpFixture.create(admins, http); var other = AdminHttpFixture.create(admins, http)) {
            try {
                long a = upload(owner, "one.png", png(0x312345));
                long b = upload(other, "two.png", png(0x403456));
                long text = upload(owner, "note.txt", "just a note".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                var detail = ok(write(owner, HttpMethod.POST, ADMIN, album(0, "PUBLIC", a, List.of(a), List.of(a))));
                long id = detail.path("id").asLong();
                String path = ADMIN + "/" + id;
                assertEquals(0, ok(write(other, HttpMethod.GET, ADMIN, null)).size());
                assertEquals(404, write(other, HttpMethod.GET, path, null).getStatusCode().value());
                assertEquals(404, write(other, HttpMethod.DELETE, path + "?version=1", null).getStatusCode().value());
                assertEquals(404, write(other, HttpMethod.PUT, path,
                        album(1, "PRIVATE", null, List.of(), List.of())).getStatusCode().value());
                for (var bad : List.of(
                        album(1, "PRIVATE", b, List.of(a), List.of()),
                        album(1, "PUBLIC", a, List.of(a, b), List.of(b)),
                        album(1, "PUBLIC", a, List.of(a, text), List.of(text)),
                        album(1, "PRIVATE", a, List.of(a, a), List.of()),
                        album(1, "PRIVATE", a, List.of(a), List.of(a)))) {
                    assertEquals(400, write(owner, HttpMethod.PUT, path, bad).getStatusCode().value());
                }
                assertEquals(detail, ok(write(owner, HttpMethod.GET, path, null)));
                assertEquals(404, read(PUBLIC + "/" + id + "/photos/" + b).getStatusCode().value());
                assertEquals(404, read(PUBLIC + "/" + id + "/photos/" + text).getStatusCode().value());
                ok(write(owner, HttpMethod.DELETE, path + "?version=1", null));
                assertEquals(404, read(PUBLIC + "/" + id + "/photos/" + a).getStatusCode().value());
            } finally {
                cleanup(owner);
                cleanup(other);
            }
        }
    }

    private void cleanup(AdminHttpFixture user) {
        db.update("DELETE FROM photo_album WHERE owner_id=?", user.id());
        db.update("DELETE FROM media_asset WHERE owner_id=?", user.id());
    }
    private boolean listed(long id) {
        for (var item : ok(http.getForEntity(PUBLIC, JsonNode.class))) if (item.path("id").asLong() == id) return true;
        return false;
    }
    private static Map<String, Object> album(long version, String visibility, Long cover,
                                              List<Long> ids, List<Long> confirmed) {
        var photos = new ArrayList<Map<String, Object>>();
        for (long id : ids) photos.add(Map.of("mediaId", id, "caption", "照片 " + (photos.size() + 1)));
        var form = new HashMap<String, Object>();
        form.put("title", "春日来信");
        form.put("visibility", visibility);
        form.put("description", "两张纪念照");
        form.put("version", version);
        form.put("coverMediaId", cover);
        form.put("photos", photos);
        form.put("publishPhotoIds", confirmed);
        return form;
    }
    private static byte[] png(int color) throws IOException {
        var image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, color);
        var bytes = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, "png", bytes));
        return bytes.toByteArray();
    }
    private long upload(AdminHttpFixture owner, String filename, byte[] bytes) {
        var parts = new LinkedMultiValueMap<String, Object>();
        parts.add("file", new ByteArrayResource(bytes) {
            @Override public String getFilename() { return filename; }
        });
        var headers = owner.headers();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        return ok(http.postForEntity(MEDIA, new HttpEntity<>(parts, headers), JsonNode.class)).path("id").asLong();
    }
    private ResponseEntity<byte[]> read(String path) { return http.getForEntity(path, byte[].class); }
    private ResponseEntity<JsonNode> write(AdminHttpFixture owner, HttpMethod method, String path, Object body) {
        return http.exchange(path, method, new HttpEntity<>(body, owner.headers()), JsonNode.class);
    }
    private static JsonNode ok(ResponseEntity<JsonNode> res) {
        assertEquals(HttpStatus.OK, res.getStatusCode(), () -> String.valueOf(res.getBody()));
        assertNotNull(res.getBody());
        assertEquals("0000", res.getBody().path("code").asText());
        return res.getBody().path("data");
    }
}
