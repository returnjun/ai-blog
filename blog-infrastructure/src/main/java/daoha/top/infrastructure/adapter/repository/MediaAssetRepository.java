package daoha.top.infrastructure.adapter.repository;

import com.alibaba.fastjson.JSON;
import daoha.top.domain.media.adapter.repository.IMediaAssetRepository;
import daoha.top.domain.media.model.entity.MediaAsset;
import daoha.top.infrastructure.dao.IMediaAssetDao;
import daoha.top.infrastructure.dao.ISiteSettingDao;
import daoha.top.infrastructure.dao.po.MediaAssetPO;
import java.util.List;
import org.springframework.stereotype.Repository;

@Repository
public class MediaAssetRepository implements IMediaAssetRepository {
    private final IMediaAssetDao dao;
    private final ISiteSettingDao settings;
    public MediaAssetRepository(IMediaAssetDao dao, ISiteSettingDao settings) {
        this.dao = dao;
        this.settings = settings;
    }
    public String defaultProvider() {
        var setting = settings.findByKey("media_default_storage");
        return setting == null ? "LOCAL" : JSON.parseObject(setting.getSettingValue(), String.class);
    }
    public long start(long owner, String key, String name, String mime) {
        var row = new MediaAssetPO();
        row.setOwnerId(owner);
        row.setStorageProvider("LOCAL");
        row.setObjectKey(key);
        row.setOriginalName(name);
        row.setMimeType(mime);
        dao.insertUploading(row);
        return row.getId();
    }
    public void complete(long owner, long id, long bytes) {
        if (dao.completeUpload(owner,id,bytes,null,null,null) != 1) throw new IllegalStateException("上传状态已改变");
    }
    public MediaAsset owned(long owner,long id) { return model(dao.findOwned(owner,id)); }
    public MediaAsset publicReady(long id) { return model(dao.findPublicReady(id)); }
    public MediaAsset lock(long owner,long id) { return model(dao.findOwnedForUpdate(owner,id)); }
    public long count(long owner) { return dao.countOwned(owner,null,null); }
    public List<MediaAsset> list(long owner,long offset,int size) {
        return dao.listOwned(owner,null,null,offset,size).stream().map(this::model).toList();
    }
    public boolean visibility(long owner,long id,String visibility) { return dao.updateVisibility(owner,id,visibility)==1; }
    public boolean markDeleting(long owner,long id) { return dao.markDeleting(owner,id)==1; }
    public boolean remove(long owner,long id) { return dao.deleteAfterStorageRemoval(owner,id)==1; }
    private MediaAsset model(MediaAssetPO p) {
        return p == null ? null : new MediaAsset(p.getId(),p.getOwnerId(),p.getOriginalName(),p.getMimeType(),
                p.getSizeBytes(),p.getVisibility(),p.getStatus(),p.getStorageProvider(),p.getObjectKey());
    }
}
