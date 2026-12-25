package daoha.top.domain.media.service;

import daoha.top.domain.activity.service.StudioActivityService;
import daoha.top.domain.media.adapter.port.IFileStore;
import daoha.top.domain.media.adapter.port.IMp4AudioExtractor;
import daoha.top.domain.media.adapter.repository.IMediaAssetRepository;
import daoha.top.domain.media.model.entity.MediaAsset;
import daoha.top.domain.media.model.valobj.StorageLocation;
import daoha.top.domain.media.service.factory.FileStoreFactory;
import daoha.top.types.exception.SiteException;
import java.io.*;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class MediaLibraryService {
    private final IMediaAssetRepository assets;
    private final FileStoreFactory stores;
    private final TransactionTemplate transactions;
    private final IMp4AudioExtractor extractor;
    private final StudioActivityService activity;
    public MediaLibraryService(IMediaAssetRepository assets, FileStoreFactory stores, TransactionTemplate transactions,
                               IMp4AudioExtractor extractor, StudioActivityService activity) {
        this.assets = assets; this.stores = stores; this.transactions = transactions;
        this.extractor = extractor;
        this.activity = activity;
    }

    public MediaAsset upload(long owner, String name, InputStream input) {
        return upload(owner, name, input, false);
    }

    public MediaAsset uploadAudio(long owner, String name, InputStream input) {
        return upload(owner, name, input, true);
    }

    public MediaAsset extractMusic(long owner, long id) {
        MediaAsset source = assets.owned(owner, id);
        if (source == null || !source.ready()) throw SiteException.notFound("视频不存在或尚未就绪");
        if (!"video/mp4".equals(source.mime())) throw SiteException.invalid("请从媒体库选择 MP4 视频");
        try (var input = stores.forProvider(source.location().provider()).open(source.location())) {
            return storeSoundtrack(owner, source.name(), input);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private MediaAsset upload(long owner, String name, InputStream input, boolean audioOnly) {
        if (name == null || name.isBlank() || name.length() > 255 || name.chars().anyMatch(Character::isISOControl))
            throw SiteException.invalid("文件名为空、过长或含控制字符");
        BufferedInputStream stream = new BufferedInputStream(input);
        String mime = detectType(stream);
        if (audioOnly && ("video/mp4".equals(mime)
                || "audio/mp4".equals(mime) && name.toLowerCase(Locale.ROOT).endsWith(".mp4")))
            return storeSoundtrack(owner, name, stream);
        if (audioOnly && !mime.startsWith("audio/"))
            throw SiteException.invalid("请选择有效的音频文件或带声音的 MP4 视频");
        return store(owner, name, mime, stream);
    }

    private MediaAsset storeSoundtrack(long owner, String sourceName, InputStream video) {
        int dot = sourceName.lastIndexOf('.');
        String base = (dot < 0 ? sourceName : sourceName.substring(0, dot)).strip();
        if (base.isEmpty()) base = "视频音轨";
        if (base.length() > 251) base = base.substring(0, Character.isHighSurrogate(base.charAt(250)) ? 250 : 251);
        // Extraction must finish before reserving a media ID or opening a database transaction.
        try (var audio = extractor.extract(video)) {
            return store(owner, base + ".m4a", "audio/mp4", audio);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private MediaAsset store(long owner, String name, String mime, InputStream stream) {
        StorageLocation location = stores.newLocation(assets.defaultProvider());
        // 先提交位置预留。进程中断后，未完成的文件仍能由管理端定位和清理。
        long id = transactions.execute(s -> assets.start(owner,location,name,mime));
        return transactions.execute(s -> {
            MediaAsset reserved = assets.lock(owner,id);
            if (reserved == null || !"UPLOADING".equals(reserved.status())) throw SiteException.conflict("上传已取消");
            // 按预留记录写入，即使管理员此时切换了新文件的默认存储，目标也保持一致。
            StorageLocation reservedLocation = reserved.location();
            IFileStore store = stores.forProvider(reservedLocation.provider());
            long bytes = store.writeNew(reservedLocation, stream);
            assets.complete(owner,id,bytes);
            activity.record(owner, "MEDIA_UPLOAD", id);
            return assets.owned(owner,id);
        });
    }

    static String detectType(BufferedInputStream input) {
        try {
            input.mark(64);
            byte[] header = input.readNBytes(48);
            input.reset();
            // JPEG 以 SOI 和下一个标记的前缀开头，紧随其后的段可以是注释、量化表等。
            if (header.length >= 4 && header[0] == (byte) 0xff && header[1] == (byte) 0xd8
                    && header[2] == (byte) 0xff) return "image/jpeg";
            String detected = URLConnection.guessContentTypeFromStream(input);
            if ("image/png".equals(detected) || "image/gif".equals(detected))
                return detected;
            String signature = new String(header, StandardCharsets.ISO_8859_1);
            if (signature.startsWith("RIFF") && signature.startsWith("WEBP", 8)) return "image/webp";
            if (signature.startsWith("RIFF") && signature.startsWith("WAVE", 8) && header.length >= 44) return "audio/wav";
            if (signature.startsWith("fLaC") && header.length >= 42) return "audio/flac";
            if (signature.startsWith("OggS") && (signature.contains("vorbis") || signature.contains("OpusHead"))) return "audio/ogg";
            if (signature.startsWith("ftypM4A ", 4)) return "audio/mp4";
            if (signature.startsWith("ftyp", 4)) return "video/mp4";
            if (header.length >= 4 && (mp3Frame(header) || signature.startsWith("ID3") && mp3AfterTag(input, header)))
                return "audio/mpeg";
            return "application/octet-stream";
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    private static boolean mp3Frame(byte[] bytes) {
        return bytes.length >= 4 && (bytes[0] & 255) == 255 && (bytes[1] & 0xe6) == 0xe2
                && (bytes[1] & 0x18) != 8 && (bytes[2] & 0xf0) != 0xf0 && (bytes[2] & 12) != 12;
    }

    // Album art can occupy most of the ID3v2 tag. Verify a Layer III frame after the tag.
    private static boolean mp3AfterTag(BufferedInputStream input, byte[] header) throws IOException {
        if (header.length < 10 || header[3] < 2 || header[3] > 4) return false;
        int size = 0;
        for (int i = 6; i < 10; i++) {
            if (header[i] < 0) return false;
            size = (size << 7) | header[i];
        }
        if (size > 25 * 1024 * 1024) return false;
        int offset = size + 10 + (header[3] == 4 && (header[5] & 0x10) != 0 ? 10 : 0);
        input.mark(offset + 8);
        try {
            input.skipNBytes(offset);
            return mp3Frame(input.readNBytes(4));
        } catch (EOFException truncated) {
            return false;
        } finally {
            input.reset();
        }
    }

    public record Listing(List<MediaAsset> items, long total) {}
    public Listing list(long owner, int page, int size) {
        if (page < 1 || size < 1 || size > 100) throw SiteException.invalid("分页参数超出范围");
        return new Listing(assets.list(owner,((long) page - 1) * size,size), assets.count(owner));
    }

    public MediaAsset visibility(long owner, long id, String visibility) {
        return changeVisibility(owner, id, visibility, true);
    }

    /** 随文章公开的配图由发布动作统一计数。 */
    public void publishForArticle(long owner, long id) {
        changeVisibility(owner, id, "PUBLIC", false);
    }

    private MediaAsset changeVisibility(long owner, long id, String visibility, boolean manual) {
        return transactions.execute(s -> {
            MediaAsset current = assets.lock(owner,id);
            if (current == null) throw SiteException.notFound("媒体不存在");
            if (!current.ready()) throw SiteException.conflict("文件尚不可用");
            if (!applyVisibility(current, visibility)) return current;
            if (manual) activity.record(owner, "MEDIA_VISIBILITY", id);
            return assets.owned(owner,id);
        });
    }

    /** 在持有媒体行锁的事务中执行。明确转私密时，即使文件尚未公开也需撤销定时授权。 */
    boolean applyVisibility(MediaAsset current, String visibility) {
        if (!"PUBLIC".equals(visibility) && !"PRIVATE".equals(visibility)) throw SiteException.invalid("访问范围无效");
        if ("PRIVATE".equals(visibility)) assets.revokeScheduledDisclosure(current.ownerId(), current.id());
        if (visibility.equals(current.visibility())) return false;
        if (!assets.visibility(current.ownerId(), current.id(), visibility))
            throw SiteException.conflict("媒体状态已变化，请重新确认");
        return true;
    }

    public record Download(MediaAsset asset, InputStream stream) {}
    public Download open(Long owner, long id) {
        MediaAsset asset = assets.publicReady(id);
        if (asset == null && owner != null) asset = assets.owned(owner,id);
        if (asset == null || !asset.ready()) throw SiteException.notFound("媒体不存在");
        StorageLocation location = asset.location();
        return new Download(asset, stores.forProvider(location.provider()).open(location));
    }

    public void delete(long owner, long id) {
        transactions.executeWithoutResult(s -> {
            MediaAsset current = assets.lock(owner,id);
            if (current == null) throw SiteException.notFound("媒体不存在");
            // 先确认能清理该文件，再把记录标为删除中。
            stores.forProvider(current.location().provider());
            if (!"DELETING".equals(current.status()) && !assets.markDeleting(owner,id))
                throw SiteException.conflict("媒体仍有引用，请先移除引用");
        });
        transactions.executeWithoutResult(s -> {
            MediaAsset current = assets.lock(owner,id);
            if (current == null) return;
            if (!"DELETING".equals(current.status())) throw SiteException.conflict("媒体状态已改变");
            if (!assets.remove(owner,id)) throw SiteException.conflict("媒体仍有引用");
            activity.record(owner, "MEDIA_DELETE", id);
            // 元数据删除尚未提交，行锁持续到文件清理成功，失败时回滚为 DELETING。
            StorageLocation location = current.location();
            stores.forProvider(location.provider()).delete(location);
        });
    }
}
