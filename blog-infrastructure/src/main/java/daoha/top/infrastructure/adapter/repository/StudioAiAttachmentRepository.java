package daoha.top.infrastructure.adapter.repository;

import daoha.top.domain.studioai.StudioAiAttachments;
import daoha.top.types.exception.SiteException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.sql.Statement;
import java.util.List;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Objects;

@Repository
public class StudioAiAttachmentRepository implements StudioAiAttachments {
    private static final int CHUNK_BYTES = 256 * 1024;
    private static final String FIELDS = "id, original_name, mime_type, byte_size";
    private static final RowMapper<Info> INFO = (r, n) ->
            new Info(r.getLong("id"), r.getString("original_name"), r.getString("mime_type"), r.getLong("byte_size"));
    private final JdbcTemplate db;
    public StudioAiAttachmentRepository(JdbcTemplate db) { this.db = db; }

    @Override @Transactional
    public Info upload(long owner, String name, InputStream input) {
        if (name == null || name.isBlank() || name.codePointCount(0, name.length()) > 255
                || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0
                || name.codePoints().anyMatch(c -> Character.isISOControl(c) || c == 0x2028 || c == 0x2029
                || c >= 0x202a && c <= 0x202e || c >= 0x2066 && c <= 0x2069))
            throw SiteException.invalid("文件名为空、过长或含不支持的字符");
        final byte[] bytes;
        try { bytes = input.readNBytes(MAX_BYTES + 1); }
        catch (IOException e) { throw new UncheckedIOException("读取附件失败", e); }
        if (bytes.length == 0 || bytes.length > MAX_BYTES) throw SiteException.invalid("请选择非空且不超过 12 MiB 的附件");
        String mime = detect(bytes);
        var key = new GeneratedKeyHolder();
        db.update(c -> {
            var p = c.prepareStatement("""
                    INSERT INTO studio_ai_attachment(owner_id,original_name,mime_type,byte_size)
                    VALUES(?,?,?,?)
                    """, Statement.RETURN_GENERATED_KEYS);
            p.setLong(1,owner); p.setString(2,name); p.setString(3,mime);
            p.setInt(4,bytes.length);
            return p;
        }, key);
        long id = Objects.requireNonNull(key.getKey()).longValue();
        for (int start=0; start<bytes.length; start+=CHUNK_BYTES) {
            byte[] part = Arrays.copyOfRange(bytes,start,Math.min(bytes.length,start+CHUNK_BYTES));
            db.update("INSERT INTO studio_ai_attachment_chunk(attachment_id,part_no,bytes) VALUES(?,?,?)",
                    id,start/CHUNK_BYTES,part);
        }
        return new Info(id, name, mime, bytes.length);
    }

    // Treat unknown bytes as an archive. A declared MIME or file extension never enables inline execution.
    static String detect(byte[] b) {
        if (b.length >= 5 && b[0]=='%' && b[1]=='P' && b[2]=='D' && b[3]=='F' && b[4]=='-') return "application/pdf";
        if (b.length >= 4 && b[0]=='P' && b[1]=='K' && (b[2]==3 && b[3]==4 || b[2]==5 && b[3]==6)) return "application/zip";
        var utf8 = StandardCharsets.UTF_8.newDecoder();
        var input = ByteBuffer.wrap(b);
        var text = CharBuffer.allocate(2048);
        while (true) {
            var result = utf8.decode(input, text, true);
            if (result.isError()) return "application/octet-stream";
            text.flip();
            while (text.hasRemaining()) {
                char ch = text.get();
                if (Character.isISOControl(ch) && ch!='\t' && ch!='\r' && ch!='\n') return "application/octet-stream";
            }
            if (result.isUnderflow()) return "text/plain";
            text.clear();
        }
    }
    private static <T> T require(List<T> rows) {
        if (rows.isEmpty()) throw SiteException.notFound("附件不存在");
        return rows.get(0);
    }
    @Override public Info owned(long owner, long id) {
        return require(db.query("SELECT "+FIELDS+" FROM studio_ai_attachment WHERE owner_id=? AND id=?", INFO, owner,id));
    }

    @Override @Transactional
    public Info bind(long owner, long conversationId, long id) {
        // Same lock order as the turn writer. The composite foreign key enforces ownership for every stored binding.
        require(db.query("SELECT id FROM studio_ai_conversation WHERE owner_id=? AND id=? FOR UPDATE",
                (r,n)->r.getLong(1),owner,conversationId));
        record Binding(Info info, Long conversation) {}
        var entry = require(db.query("SELECT "+FIELDS+",conversation_id FROM studio_ai_attachment WHERE owner_id=? AND id=? FOR UPDATE",
                (r,n)->new Binding(INFO.mapRow(r,n), r.getObject("conversation_id",Long.class)),owner,id));
        if (entry.conversation() == null) {
            db.update("UPDATE studio_ai_attachment SET conversation_id=? WHERE owner_id=? AND id=?", conversationId,owner,id);
        } else if (entry.conversation() != conversationId) throw SiteException.notFound("附件不存在");
        return entry.info();
    }

    @Override public List<Info> forConversation(long owner, long conversationId) {
        return db.query("SELECT "+FIELDS+" FROM studio_ai_attachment WHERE owner_id=? AND conversation_id=? ORDER BY id",
                INFO, owner,conversationId);
    }
    @Override @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Download open(long owner, long id) {
        var file = owned(owner,id);
        var streams = parts(file,0,file.size()).stream().map(ByteArrayInputStream::new).toList();
        return new Download(file,new SequenceInputStream(Collections.enumeration(streams)));
    }
    @Override @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public byte[] slice(long owner, long id, long offset, int maximum) {
        if (offset < 0 || offset > MAX_BYTES || maximum < 0 || maximum > MAX_BYTES)
            throw SiteException.invalid("读取的附件范围无效");
        var file = owned(owner,id);
        int length = (int)Math.max(0,Math.min(maximum,file.size()-offset));
        if (length == 0) return new byte[0];
        var chunks = parts(file,offset,offset+length);
        if (chunks.size()==1) return chunks.get(0);
        byte[] result = new byte[length];
        int at = 0;
        for (byte[] chunk : chunks) {
            System.arraycopy(chunk,0,result,at,chunk.length);
            at+=chunk.length;
        }
        return result;
    }
    // The primary key locates only the intersecting chunks. SUBSTRING limits the bytes sent for a text excerpt.
    private List<byte[]> parts(Info file,long from,long to) {
        int first = (int)(from/CHUNK_BYTES), last = (int)((to-1)/CHUNK_BYTES);
        var result = new ArrayList<byte[]>(last-first+1);
        db.query("""
                SELECT part_no,OCTET_LENGTH(bytes) AS stored_size,
                       SUBSTRING(bytes, GREATEST(0,? - CAST(part_no AS SIGNED) * ?) + 1,
                         LEAST(?,(part_no+1)*?) - GREATEST(?,part_no*?)) AS section_bytes
                FROM studio_ai_attachment_chunk WHERE attachment_id=? AND part_no BETWEEN ? AND ?
                ORDER BY part_no
                """, r -> {
            int n = r.getInt("part_no");
            long start = (long)n*CHUNK_BYTES;
            byte[] bytes = r.getBytes("section_bytes");
            if (n != first+result.size() || r.getInt("stored_size") != Math.min(CHUNK_BYTES,file.size()-start)
                    || bytes.length != Math.min(to,start+CHUNK_BYTES)-Math.max(from,start))
                throw new IllegalStateException("附件原件不完整");
            result.add(bytes);
        },from,CHUNK_BYTES,to,CHUNK_BYTES,from,CHUNK_BYTES,file.id(),first,last);
        if (result.size()!=last-first+1) throw new IllegalStateException("附件原件不完整");
        return result;
    }
    @Override @Transactional
    public void removePending(long owner, long id) {
        var bound = require(db.query("SELECT conversation_id IS NOT NULL FROM studio_ai_attachment WHERE owner_id=? AND id=? FOR UPDATE",
                (r,n)->r.getBoolean(1),owner,id));
        if (bound) throw SiteException.conflict("已进入会话的附件不能删除");
        db.update("DELETE FROM studio_ai_attachment WHERE id=? AND owner_id=? AND conversation_id IS NULL",id,owner);
    }
    @Override public int purgeExpired() {
        return db.update("""
                DELETE FROM studio_ai_attachment WHERE conversation_id IS NULL AND created_at < UTC_TIMESTAMP(6) - INTERVAL 7 DAY
                ORDER BY created_at,id LIMIT 32
                """);
    }
}
