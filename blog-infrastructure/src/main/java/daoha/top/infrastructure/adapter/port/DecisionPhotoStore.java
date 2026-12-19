package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.decision.adapter.port.IDecisionPhotoStore;
import daoha.top.domain.decision.model.valobj.DecisionPhotos;
import daoha.top.domain.media.adapter.repository.IMediaAssetRepository;
import daoha.top.domain.media.model.valobj.StorageLocation;
import daoha.top.domain.media.service.factory.FileStoreFactory;
import daoha.top.infrastructure.dao.IDecisionDao;
import daoha.top.infrastructure.dao.po.DecisionPhotoPO;
import daoha.top.types.exception.SiteException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Locale;

/** 复用媒体存储策略，图片只通过决定的可见性查询提供，独立于站主的文章素材。 */
@Component
public class DecisionPhotoStore implements IDecisionPhotoStore {
    private final IDecisionDao dao;
    private final IMediaAssetRepository assets;
    private final FileStoreFactory stores;

    public DecisionPhotoStore(IDecisionDao dao, IMediaAssetRepository assets, FileStoreFactory stores) {
        this.dao = dao;
        this.assets = assets;
        this.stores = stores;
    }

    @Override
    public void save(long decisionId, DecisionPhotos images) {
        String provider = assets.defaultProvider();
        var store = stores.forProvider(provider);
        int position = 0;
        for (byte[] source : images.files()) {
            String mime = validate(source);
            StorageLocation location = stores.newLocation(provider);
            long size = store.writeNew(location, new ByteArrayInputStream(source));
            // 只清理由本次写入创建的文件，包括后续图片或数据库提交失败的情形。
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) store.delete(location);
                }
            });
            if (size != source.length) throw SiteException.conflict("图片未写入完整，请重试");
            var photo = new DecisionPhotoPO();
            photo.setDecisionId(decisionId);
            photo.setPositionNo(++position);
            photo.setStorageProvider(provider);
            photo.setBucket(location.bucket());
            photo.setObjectKey(location.key());
            photo.setMimeType(mime);
            photo.setByteSize(size);
            dao.insertPhoto(photo);
        }
    }

    @Override
    public Photo open(long decisionId, int position) {
        var row = dao.visiblePhoto(decisionId, position);
        if (row == null) throw SiteException.notFound("图片不存在或决定已撤回");
        var location = new StorageLocation(row.getStorageProvider(), row.getBucket(), row.getObjectKey());
        return new Photo(row.getMimeType(), row.getByteSize(), stores.forProvider(location.provider()).open(location));
    }

    // 不信任上传者声明的 MIME 和文件后缀。先限制像素，再实际解码验证。
    private String validate(byte[] bytes) {
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw invalidImage();
            var reader = readers.next();
            try {
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (!format.equals("jpeg") && !format.equals("png")) throw invalidImage();
                reader.setInput(input, true, true);
                int w = reader.getWidth(0), h = reader.getHeight(0);
                if (w < 1 || h < 1 || (long) w * h > 16_000_000 || Math.max(w, h) > 8192)
                    throw SiteException.invalid("图片像素过大，请缩小后再发布");
                reader.addIIOReadWarningListener((source, warning) -> { throw invalidImage(); });
                var image = reader.read(0);
                if (image == null) throw invalidImage();
                image.flush();
                return "image/" + format;
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException | IndexOutOfBoundsException e) {
            throw invalidImage();
        }
    }

    private SiteException invalidImage() {
        return SiteException.invalid("图片损坏或格式不支持，请重新选择 JPG 或 PNG 图片");
    }
}
