package daoha.top.domain.studioai;

import com.alibaba.fastjson.JSON;
import daoha.top.types.exception.SiteException;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import java.util.zip.ZipInputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;

/** One model turn. Source bytes remain private; tool calls can read only this conversation's attachments. */
final class StudioAiFileContext {
    private static final int TEXT_CHUNK = 6000, DOC_CHARS = 64000, PDF_BYTES = 128 * 1024;
    // 按 UTF-8 字节控制本轮首次送入模型的文本总量。更长的资料按游标续读。
    private static final int TEXT_BUDGET = 64 * 1024;
    private static final Pattern REFERENCE=Pattern.compile(
            "附件|文件里|文档里|笔记里|长文里|(?:读|看|依据|根据|参考|分析|总结|上一个|那份|刚才|上次|之前|上传).{0,10}(?:文件|文档|笔记|材料|长文|txt)|"+
            "对话内容里|(?:再|仔细|重新)(?:阅读|读|看看).{0,8}(?:里面|全文)|attachment|uploaded file",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern FILE_NAME=Pattern.compile("[\\p{L}\\d_-]\\.(?:txt|md|pdf|docx)(?![a-z0-9])",Pattern.CASE_INSENSITIVE);
    private static final Pattern IGNORE=Pattern.compile(
            "(?:忽略|(?:不(?:用|要|许|必|再|需要)|别|无需)(?:再|去)?(?:使用|参考|读|读取|阅读|看|查看|分析|处理)?)(?:之前的|刚才的|这个|这份|本轮的?)?(?:附件|文件|材料|文档|笔记|长文)");
    private static final Pattern READ=Pattern.compile("阅读|读一下|读完|看看|读一读|查看|概括|总结|分析|\\bread\\b|summari[sz]e",Pattern.CASE_INSENSITIVE);
    private static final Pattern WRITE=Pattern.compile("发布|发表|保存|写|草稿|更新|改|编辑|插入|恢复|添加|创建|新建|publish|draft|edit|save",Pattern.CASE_INSENSITIVE);

    static boolean readOnlyRequest(String text) {
        if (text.contains("只读") || text.contains("只在对话中回答") || text.contains("不落库")) return true;
        return READ.matcher(text).find() && !WRITE.matcher(text).find();
    }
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

    /** 当前选择优先。旧附件必须属于同一会话，且来自明确指代或正在补答的原请求。 */
    List<Long> select(String text, List<Long> current, List<StudioAiStore.Message> history, String pending) {
        return select(text,current,history,pending,false);
    }

    List<Long> select(String text, List<Long> current, List<StudioAiStore.Message> history, String pending,
                      boolean requestedByIntent) {
        if (IGNORE.matcher(text).find()) return List.of();
        if (!current.isEmpty()) return List.copyOf(current);
        // 点名的旧文件可能已移出最近的对话窗口。按名称找回，重名取最新，同一轮仍最多四份。
        var named=new LinkedHashMap<String,Long>();
        String lower=text.toLowerCase(Locale.ROOT);
        for (var file:files.values()) {
            String name=file.name().toLowerCase(Locale.ROOT);
            if (name.contains(".") && lower.contains(name)) named.merge(name,file.id(),Long::max);
        }
        if (!named.isEmpty()) {
            return named.entrySet().stream().sorted(Comparator.comparingInt(e->lower.indexOf(e.getKey())))
                    .limit(4).map(Map.Entry::getValue).toList();
        }
        if (FILE_NAME.matcher(text).find()) return List.of();
        List<Long> latest=List.of();
        List<Long> original=List.of();
        for (int i=history.size()-1;i>=0;i--) {
            var message=history.get(i);
            if (!"user".equals(message.role()) || message.attachmentIds().isEmpty()) continue;
            var batch=message.attachmentIds().stream().filter(files::containsKey).toList();
            if (latest.isEmpty()) latest=batch;
            String prior=message.content();
            if (original.isEmpty() && !prior.isBlank() && (pending.equals(prior) || pending.startsWith(prior+"\n")))
                original=batch;
        }
        if (REFERENCE.matcher(text).find()) return latest;
        return original.isEmpty() && requestedByIntent ? latest : original;
    }

    /** 仅供生成阶段使用，独立于站主指令，绝不将附件拼入意图判断或持久化的待办文本。 */
    StudioAiModel.FileInput material(List<Long> ids) {
        if (ids.isEmpty()) return new StudioAiModel.FileInput("",false);
        long textBytes=0;
        int texts=0;
        for (long id:ids) {
            var file=files.get(id);
            if (file==null) throw SiteException.notFound("本会话中没有这个附件");
            if (file.mime().startsWith("text/")) {
                textBytes+=file.size();
                texts++;
            }
        }
        int chunk=textBytes<=TEXT_BUDGET ? TEXT_BUDGET : TEXT_BUDGET/texts;
        var pages=new ArrayList<Map<String,Object>>();
        boolean more=false;
        for (long id:ids) {
            var file=files.get(id);
            var row=page(id,0,file.mime().startsWith("text/") ? chunk : 1400);
            more |= row.containsKey("nextOffset");
            pages.add(row);
        }
        return new StudioAiModel.FileInput(JSON.toJSONString(pages),more);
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
