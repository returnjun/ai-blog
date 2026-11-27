package daoha.top.domain.media.service;

import daoha.top.domain.media.adapter.port.IFileStore;
import daoha.top.domain.media.adapter.repository.IMediaAssetRepository;
import daoha.top.domain.media.model.entity.MediaAsset;
import daoha.top.domain.media.model.valobj.StorageLocation;
import daoha.top.domain.media.service.factory.FileStoreFactory;
import daoha.top.types.exception.SiteException;
import java.io.*;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class MediaLibraryService {
    private final IMediaAssetRepository assets;
    private final FileStoreFactory stores;
    private final TransactionTemplate transactions;
    public MediaLibraryService(IMediaAssetRepository assets, FileStoreFactory stores, TransactionTemplate transactions) {
        this.assets = assets; this.stores = stores; this.transactions = transactions;
    }

    public MediaAsset upload(long owner, String name, InputStream input) {
        if (name == null || name.isBlank() || name.length() > 255 || name.chars().anyMatch(Character::isISOControl))
            throw SiteException.invalid("文件名为空、过长或含控制字符");
        StorageLocation location = stores.newLocation(assets.defaultProvider());
        BufferedInputStream stream = new BufferedInputStream(input);
        String mime = detectType(stream);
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
            return assets.owned(owner,id);
        });
    }

    static String detectType(BufferedInputStream input) {
        try {
            input.mark(64);
            byte[] header = input.readNBytes(16);
            input.reset();
            // JPEG 以 SOI 和下一个标记的前缀开头，紧随其后的段可以是注释、量化表等。
            if (header.length >= 4 && header[0] == (byte) 0xff && header[1] == (byte) 0xd8
                    && header[2] == (byte) 0xff) return "image/jpeg";
            String detected = URLConnection.guessContentTypeFromStream(input);
            if ("image/png".equals(detected) || "image/gif".equals(detected))
                return detected;
            String signature = new String(header, StandardCharsets.ISO_8859_1);
            if (signature.startsWith("RIFF") && signature.startsWith("WEBP", 8)) return "image/webp";
            if (signature.startsWith("ftyp", 4)) return "video/mp4";
            return "application/octet-stream";
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    public record Listing(List<MediaAsset> items, long total) {}
    public Listing list(long owner, int page, int size) {
        if (page < 1 || size < 1 || size > 100) throw SiteException.invalid("分页参数超出范围");
        return new Listing(assets.list(owner,((long) page - 1) * size,size), assets.count(owner));
    }

    public MediaAsset visibility(long owner, long id, String visibility) {
        if (!"PUBLIC".equals(visibility) && !"PRIVATE".equals(visibility)) throw SiteException.invalid("访问范围无效");
        return transactions.execute(s -> {
            MediaAsset current = assets.lock(owner,id);
            if (current == null) throw SiteException.notFound("媒体不存在");
            if (!current.ready()) throw SiteException.conflict("文件尚不可用");
            assets.visibility(owner,id,visibility);
            return assets.owned(owner,id);
        });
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
            // 元数据删除尚未提交，行锁持续到文件清理成功，失败时回滚为 DELETING。
            StorageLocation location = current.location();
            stores.forProvider(location.provider()).delete(location);
        });
    }
}
