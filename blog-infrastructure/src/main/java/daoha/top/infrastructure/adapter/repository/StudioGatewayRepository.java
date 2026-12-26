package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.studioai.StudioGateway;
import daoha.top.domain.studioai.StudioGatewayStore;
import daoha.top.types.exception.SiteException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class StudioGatewayRepository implements StudioGatewayStore {
    private static final Path KEY_FILE = Path.of("data", "private", "studio-gateway.key");
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();
    private final JdbcTemplate jdbc;

    public StudioGatewayRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override public Optional<StudioGateway> find(long owner) {
        return jdbc.query("""
                SELECT endpoint, protocol, api_key_ciphertext, default_model, follow_last, version
                FROM studio_ai_gateway WHERE owner_id=?
                """, (rs, n) -> {
            String endpoint = rs.getString("endpoint");
            String protocol = rs.getString("protocol");
            String key = decrypt(owner, endpoint, protocol, rs.getBytes("api_key_ciphertext"));
            return new StudioGateway(endpoint, protocol, key, rs.getString("default_model"),
                    rs.getBoolean("follow_last"), rs.getLong("version"));
        }, owner).stream().findFirst();
    }

    // 尚未保存过配置时没有网关行可锁，入队和保存都先锁相同的站主行。
    private void lockOwner(long owner, boolean saving) {
        String sql = saving ? "SELECT id FROM admin_user WHERE id=? FOR UPDATE"
                : "SELECT id FROM admin_user WHERE id=? FOR SHARE";
        if (jdbc.queryForList(sql, Long.class, owner).isEmpty()) throw SiteException.notFound("站主账号不存在");
    }

    @Override @Transactional(propagation = Propagation.MANDATORY)
    public void assertCurrent(long owner, long version) {
        lockOwner(owner, false);
        long current = jdbc.query("SELECT version FROM studio_ai_gateway WHERE owner_id=? FOR SHARE",
                rs -> { return rs.next() ? rs.getLong(1) : 0L; }, owner);
        if (current != version) throw SiteException.conflict("模型连接设置已更新，请刷新后重新发送。");
    }

    @Override @Transactional(isolation = Isolation.READ_COMMITTED)
    public void save(long owner, StudioGateway value) {
        lockOwner(owner, true);
        // 入队已被站主锁阻塞，只读已提交的任务，避免与正在完成任务并写入活动记录的事务互相等待。
        boolean busy = jdbc.query("""
                SELECT 1 FROM studio_ai_conversation c JOIN studio_ai_turn t ON t.conversation_id=c.id
                WHERE c.owner_id=? AND (t.state='QUEUED' OR (t.state='RUNNING' AND t.expires_at>UTC_TIMESTAMP(6)))
                LIMIT 1
                """, rs -> { return rs.next(); }, owner);
        if (busy) throw SiteException.conflict("还有对话正在排队或生成，请等待任务完成后再保存模型连接。");
        byte[] ciphertext = encrypt(owner, value);
        if (value.version() == 0) {
            try {
                jdbc.update("""
                        INSERT INTO studio_ai_gateway
                            (owner_id, endpoint, protocol, api_key_ciphertext, default_model, follow_last, version)
                        VALUES (?,?,?,?,?,?,1)
                        """, owner, value.endpoint(), value.protocol(), ciphertext, value.defaultModel(), value.followLast());
            } catch (DuplicateKeyException ex) {
                throw conflict();
            }
            return;
        }
        int rows = jdbc.update("""
                UPDATE studio_ai_gateway
                SET endpoint=?, protocol=?, api_key_ciphertext=?, default_model=?, follow_last=?, version=version+1
                WHERE owner_id=? AND version=?
                """, value.endpoint(), value.protocol(), ciphertext, value.defaultModel(),
                value.followLast(), owner, value.version());
        if (rows != 1) throw conflict();
    }

    private static SiteException conflict() {
        return SiteException.conflict("模型连接设置已更新，请刷新后重新保存。");
    }

    private byte[] encrypt(long owner, StudioGateway value) {
        if (value.apiKey() == null || value.apiKey().isBlank()) return null;
        byte[] nonce = new byte[NONCE_BYTES];
        RANDOM.nextBytes(nonce);
        try {
            Cipher cipher = cipher(Cipher.ENCRYPT_MODE, nonce, owner, value.endpoint(), value.protocol());
            byte[] sealed = cipher.doFinal(value.apiKey().getBytes(StandardCharsets.UTF_8));
            return ByteBuffer.allocate(nonce.length + sealed.length).put(nonce).put(sealed).array();
        } catch (GeneralSecurityException ex) {
            throw SiteException.invalid("无法加密网关 API Key，请检查主密钥配置。");
        }
    }

    private String decrypt(long owner, String endpoint, String protocol, byte[] stored) {
        if (stored == null) return "";
        if (stored.length <= NONCE_BYTES + TAG_BITS / 8) throw SiteException.invalid("网关密钥数据已损坏。");
        byte[] nonce = new byte[NONCE_BYTES];
        ByteBuffer.wrap(stored).get(nonce);
        try {
            Cipher cipher = cipher(Cipher.DECRYPT_MODE, nonce, owner, endpoint, protocol);
            return new String(cipher.doFinal(stored, NONCE_BYTES, stored.length - NONCE_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException ex) {
            throw SiteException.invalid("无法解密网关 API Key，请检查主密钥和连接设置。");
        }
    }

    private Cipher cipher(int mode, byte[] nonce, long owner, String endpoint, String protocol)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, masterKey(mode == Cipher.ENCRYPT_MODE), new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD((owner + ":" + protocol.length() + ":" + protocol + endpoint).getBytes(StandardCharsets.UTF_8));
        return cipher;
    }

    private SecretKeySpec masterKey(boolean create) {
        try {
            String encoded = System.getenv("PERSONAL_SITE_AI_MASTER_KEY");
            if (encoded == null) {
                if (create && Files.notExists(KEY_FILE, LinkOption.NOFOLLOW_LINKS)) {
                    Boolean inUse = jdbc.queryForObject(
                            "SELECT EXISTS(SELECT 1 FROM studio_ai_gateway WHERE api_key_ciphertext IS NOT NULL)",
                            Boolean.class);
                    if (Boolean.FALSE.equals(inUse)) createLocalKey();
                }
                if (!Files.isRegularFile(KEY_FILE, LinkOption.NOFOLLOW_LINKS)) {
                    throw SiteException.invalid("缺少网关主密钥，请恢复原密钥文件或配置环境变量。");
                }
                encoded = Files.readString(KEY_FILE, StandardCharsets.US_ASCII);
            }
            byte[] bytes = Base64.getDecoder().decode(encoded.strip());
            if (bytes.length != 32) throw new IllegalArgumentException();
            return new SecretKeySpec(bytes, "AES");
        } catch (IllegalArgumentException ex) {
            throw SiteException.invalid("网关主密钥须为 32 字节的 Base64 编码。");
        } catch (IOException | UnsupportedOperationException | SecurityException ex) {
            throw SiteException.invalid("无法读写网关主密钥，请检查 data/private 目录权限或配置环境变量。");
        }
    }

    private static void createLocalKey() throws IOException {
        Path directory = Files.createDirectories(KEY_FILE.getParent());
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) throw new IOException();
        Path temp = Files.createTempFile(directory, "studio-gateway-", ".key");
        try {
            // 先收紧权限再写密钥。用硬链接一次性发布完整文件，并发创建时绝不替换已有密钥。
            AclFileAttributeView acl = Files.getFileAttributeView(temp, AclFileAttributeView.class);
            if (acl != null) {
                acl.setAcl(List.of(AclEntry.newBuilder().setType(AclEntryType.ALLOW)
                        .setPrincipal(acl.getOwner()).setPermissions(EnumSet.allOf(AclEntryPermission.class)).build()));
            } else {
                Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-------"));
            }
            byte[] key = new byte[32];
            RANDOM.nextBytes(key);
            Files.write(temp, Base64.getEncoder().encode(key));
            try {
                Files.createLink(KEY_FILE, temp);
            } catch (FileAlreadyExistsException otherWriterWon) {
                // 所有进程从同一份最终文件读取。
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
