package daoha.top.domain.studioai;

import com.alibaba.fastjson.JSON;
import daoha.top.types.exception.SiteException;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.ZipInputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;

/** One model turn. Source bytes remain private; tool calls can read only this conversation's attachments. */
final class StudioAiFileContext {
    private static final int TEXT_CHUNK = 6000, DOC_CHARS = 64000, PDF_BYTES = 128 * 1024;
    private static final Semaphore PDF_SLOTS = new Semaphore(2);
    private static final ExecutorService PIPES = Executors.newFixedThreadPool(4, task -> {
        var thread = new Thread(task, "studio-ai-pdf-pipe");
        thread.setDaemon(true);
        return thread;
    });
    private final long owner;
    private final StudioAiAttachments source;
    private final Map<Long,StudioAiAttachments.Info> files;
    private final Map<Long, Document> documents = new HashMap<>();
    private record Document(String text, String scope) {}

    StudioAiFileContext(long owner, StudioAiAttachments source, Map<Long,StudioAiAttachments.Info> files) {
        this.owner = owner;
        this.source = source;
        this.files = files;
    }

    String instruction(String instruction, List<Long> ids) {
        if (ids.isEmpty()) return instruction;
        return instruction + "\n\n本轮私有附件参考资料（JSON）\n" +
                JSON.toJSONString(ids.stream().map(id -> page(id, 0, 1400)).toList());
    }

    String read(long id, int offset) { return JSON.toJSONString(page(id, offset, TEXT_CHUNK)); }

    private Map<String,Object> page(long id, int offset, int chunk) {
        var file = files.get(id);
        if (file == null) throw SiteException.notFound("本会话中没有这个附件");
        if (offset < 0) throw SiteException.invalid("附件偏移不能为负");
        Map<String,Object> row = new LinkedHashMap<>();
        row.put("fileId", id); row.put("name", file.name()); row.put("mime", file.mime()); row.put("size", file.size());
        row.put("offset", offset);
        try {
            if (file.mime().startsWith("text/")) {
                if (offset > file.size()) throw SiteException.invalid("附件偏移超过文件长度");
                // Slice offsets are raw UTF-8 byte boundaries. Do not split a code point between pages.
                byte[] bytes = source.slice(owner, id, offset, chunk + 4);
                int end = Math.min(bytes.length, chunk);
                while (end < bytes.length && end > 0 && (bytes[end] & 0xc0) == 0x80) end--;
                String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, 0, end)).toString();
                if (text.indexOf('\0') >= 0) return unavailable(row, "无法可靠解码为 UTF-8 文本");
                row.put("text", offset == 0 && text.startsWith("\ufeff") ? text.substring(1) : text);
                if (end > 0 && (long)offset + end < file.size()) row.put("nextOffset", offset + end);
            } else if ("application/pdf".equals(file.mime()) ||
                    (file.name().toLowerCase(Locale.ROOT).endsWith(".docx") &&
                    ("application/zip".equals(file.mime()) || file.mime().endsWith("wordprocessingml.document")))) {
                Document doc = documents.computeIfAbsent(id, ignored -> extract(file));
                row.put("scope", doc.scope());
                if (doc.text().isBlank()) return unavailable(row, doc.scope());
                if (offset > doc.text().length()) throw SiteException.invalid("附件偏移超过可读正文");
                int end = Math.min(doc.text().length(), offset + chunk);
                if (end < doc.text().length() && Character.isHighSurrogate(doc.text().charAt(end-1))) end--;
                row.put("text", doc.text().substring(offset,end));
                if (end < doc.text().length()) row.put("nextOffset",end);
            } else return unavailable(row, "此格式仅支持保留和下载，未读取文件正文");
            row.put("status", "readable");
            return row;
        } catch (CharacterCodingException ex) { return unavailable(row, "无法可靠解码为 UTF-8 文本"); }
    }

    private static Map<String,Object> unavailable(Map<String,Object> row, String note) {
        row.put("status", "metadata_only"); row.put("note", note); return row;
    }

    private Document extract(StudioAiAttachments.Info file) {
        try (var input = documentStream(file)) {
            return "application/pdf".equals(file.mime()) ? pdf(input) : docx(input);
        } catch (IOException | XMLStreamException | IllegalArgumentException ex) {
            return new Document("", "无法取得可靠的正文，原附件仍可下载");
        }
    }

    /** Feed document converters in fixed-size slices, including when a server limits individual SQL packets. */
    private InputStream documentStream(StudioAiAttachments.Info file) {
        return new InputStream() {
            private long fetched;
            private byte[] chunk = new byte[0];
            private int cursor;
            private volatile boolean closed;
            private boolean availableChunk() throws IOException {
                if (closed || Thread.currentThread().isInterrupted()) throw new IOException("附件读取已终止");
                if (cursor < chunk.length) return true;
                if (fetched == file.size()) return false;
                int size = (int)Math.min(64 * 1024, file.size() - fetched);
                chunk = source.slice(owner, file.id(), fetched, size);
                if (chunk.length != size) throw new IOException("附件片段不完整");
                fetched += size;
                cursor = 0;
                return true;
            }
            @Override public int read() throws IOException { return availableChunk() ? chunk[cursor++] & 255 : -1; }
            @Override public int read(byte[] target, int offset, int length) throws IOException {
                Objects.checkFromIndexSize(offset,length,target.length);
                if (length == 0) return 0;
                if (!availableChunk()) return -1;
                int size = Math.min(length, chunk.length - cursor);
                System.arraycopy(chunk,cursor,target,offset,size);
                cursor += size;
                return size;
            }
            @Override public void close() { closed = true; }
        };
    }

    private static Document docx(InputStream input) throws IOException, XMLStreamException {
        int total = 0, count = 0;
        byte[] buffer = new byte[8192];
        try (var zip = new ZipInputStream(input)) {
            for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (++count > 512) break;
                boolean main = "word/document.xml".equals(entry.getName());
                var xml = main ? new ByteArrayOutputStream() : null;
                for (int size; (size = zip.read(buffer)) != -1;) {
                    total += size;
                    if (total > 16 * 1024 * 1024 || main && xml.size() + size > 3 * 1024 * 1024)
                        return new Document("", "文档展开后超过读取上限");
                    if (main) xml.write(buffer,0,size);
                }
                if (main) return wordXml(xml.toByteArray());
            }
        }
        return new Document("", "未找到可读的 DOCX 正文");
    }

    private static Document wordXml(byte[] xml) throws XMLStreamException {
        var factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        var r = factory.createXMLStreamReader(new ByteArrayInputStream(xml));
        var text = new StringBuilder(); boolean writing = false;
        try {
            while (r.hasNext() && text.length() <= DOC_CHARS) {
                int event = r.next();
                if (event == XMLStreamConstants.DTD || event == XMLStreamConstants.ENTITY_REFERENCE)
                    return new Document("", "文档正文包含不支持的实体");
                if (event == XMLStreamConstants.START_ELEMENT || event == XMLStreamConstants.END_ELEMENT) {
                    String ns = r.getNamespaceURI();
                    if (!"http://schemas.openxmlformats.org/wordprocessingml/2006/main".equals(ns)
                            && !"http://purl.oclc.org/ooxml/wordprocessingml/main".equals(ns)) continue;
                    String name = r.getLocalName();
                    if (name.equals("t")) writing = event == XMLStreamConstants.START_ELEMENT;
                    if (event == XMLStreamConstants.END_ELEMENT && (name.equals("p") || name.equals("br"))) text.append('\n');
                    if (event == XMLStreamConstants.START_ELEMENT && name.equals("tab")) text.append('\t');
                } else if (writing && (event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA)) {
                    String run = r.getText();
                    text.append(run, 0, Math.min(run.length(), DOC_CHARS + 1 - text.length()));
                }
            }
        } finally { r.close(); }
        String scope = text.length() > DOC_CHARS ? "仅 DOCX 正文前 64000 个字符，不含图像" : "DOCX 正文文字，不含图像、页眉与批注";
        if (text.length() > DOC_CHARS) text.setLength(Character.isHighSurrogate(text.charAt(DOC_CHARS-1)) ? DOC_CHARS-1 : DOC_CHARS);
        return new Document(text.toString(),scope);
    }

    // Fixed executable/arguments and private pipes; no shell, local filenames, URLs or temporary document copies.
    private static Document pdf(InputStream input) {
        if (!PDF_SLOTS.tryAcquire()) return new Document("", "PDF 文字提取繁忙，本轮未读取");
        Process process = null; Future<?> writer = null; Future<byte[]> reader = null;
        try {
            var child = new ProcessBuilder("pdftotext","-f","1","-l","24","-enc","UTF-8","-","-")
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            process = child;
            writer = PIPES.submit(() -> { try (var out = child.getOutputStream()) { input.transferTo(out); } return null; });
            reader = PIPES.submit(() -> { try (var out = child.getInputStream()) { return out.readNBytes(PDF_BYTES + 1); } });
            var bytes = reader.get(6, TimeUnit.SECONDS);
            boolean clipped = bytes.length > PDF_BYTES;
            if (!clipped && (!child.waitFor(250,TimeUnit.MILLISECONDS) || child.exitValue() != 0))
                return new Document("", "PDF 无法提取文字（可能已加密或不受支持）");
            int length = Math.min(bytes.length, PDF_BYTES);
            while (length < bytes.length && length > 0 && (bytes[length] & 0xc0) == 0x80) length--;
            String text = new String(bytes,0,length,StandardCharsets.UTF_8).replace('\f','\n').strip();
            return new Document(text, text.isBlank() ? "未提取到 PDF 文本层；未执行 OCR"
                    : "仅 PDF 前 24 页的文本层，未执行 OCR" + (clipped ? "，输出已截断" : ""));
        } catch (IOException | ExecutionException | TimeoutException ex) {
            return new Document("", "PDF 文字提取工具不可用、处理超时或未能读取");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new Document("", "PDF 文字提取已中断");
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
            if (writer != null) writer.cancel(true);
            if (reader != null) reader.cancel(true);
            PDF_SLOTS.release();
        }
    }
}
