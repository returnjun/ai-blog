package daoha.top.domain.media.service;

import daoha.top.domain.media.adapter.repository.IMediaAssetRepository;
import daoha.top.domain.media.service.factory.FileStoreFactory;
import daoha.top.types.exception.SiteException;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 在内容写入事务内依照 ID 升序锁媒体，与媒体删除共用一套锁顺序。 */
@Service
public class MediaReferenceService {
    private static final Pattern REFERENCE = Pattern.compile("/media/([0-9]+)");
    private final IMediaAssetRepository assets;
    private final FileStoreFactory stores;

    public MediaReferenceService(IMediaAssetRepository assets, FileStoreFactory stores) {
        this.assets = assets;
        this.stores = stores;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void check(long ownerId, Long coverMediaId, String markdown, boolean requirePublic) {
        var ids = new TreeSet<Long>();
        if (coverMediaId != null) ids.add(coverMediaId);
        var links = REFERENCE.matcher(markdown == null ? "" : markdown);
        while (links.find()) {
            try { ids.add(Long.parseLong(links.group(1))); }
            catch (NumberFormatException e) { throw SiteException.invalid("正文媒体 ID 无效"); }
        }
        for (long id : ids) {
            var asset = assets.lock(ownerId, id);
            if (asset == null || !asset.ready()) throw SiteException.invalid("引用的媒体不可用");
            if (requirePublic) {
                if (!asset.isPublic()) throw SiteException.invalid("请先明确公开所引用的媒体");
                // 历史媒体可能来自本次部署尚未启用的存储。向访客展示前核对读取能力。
                if (!stores.isEnabled(asset.location().provider())) {
                    throw SiteException.invalid("媒体 /media/" + id + " 的存储方式尚未启用，请更换引用或启用该存储");
                }
            }
        }
    }
}
