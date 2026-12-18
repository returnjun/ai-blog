package daoha.top.domain.media.service;

import daoha.top.domain.media.adapter.repository.IMediaAssetRepository;
import daoha.top.domain.media.service.factory.FileStoreFactory;
import daoha.top.types.exception.SiteException;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 在内容写入事务内依照 ID 升序锁媒体，与媒体删除共用一套锁顺序。 */
@Service
public class MediaReferenceService {
    // 本地根路径才参与公开确认，外站 URL 和 /media/123.jpg 不是本站的文件编号。
    private static final Pattern REFERENCE = Pattern.compile("(?:^|[\\s(<\"'])/media/([0-9]+)(?![0-9A-Za-z_/%-]|\\.[0-9A-Za-z])");

    public static boolean hasLocalReference(String markdown) {
        return markdown != null && REFERENCE.matcher(markdown).find();
    }
    private final IMediaAssetRepository assets;
    private final FileStoreFactory stores;

    public MediaReferenceService(IMediaAssetRepository assets, FileStoreFactory stores) {
        this.assets = assets;
        this.stores = stores;
    }

    public static java.util.SortedSet<Long> references(Long coverMediaId, String markdown) {
        var ids = new TreeSet<Long>();
        if (coverMediaId != null) ids.add(coverMediaId);
        var links = REFERENCE.matcher(markdown == null ? "" : markdown);
        while (links.find()) {
            try { ids.add(Long.parseLong(links.group(1))); }
            catch (NumberFormatException e) { throw SiteException.invalid("正文媒体 ID 无效"); }
        }
        return ids;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void check(long ownerId, Long coverMediaId, String markdown, boolean requirePublic) {
        check(ownerId, coverMediaId, markdown, requirePublic, List.of());
    }

    /** 在内容事务内锁定真实引用，确认清单必须与仍需公开的文件完全一致。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void check(long ownerId, Long coverMediaId, String markdown, boolean requirePublic, List<Long> publicMedia) {
        check(ownerId, coverMediaId, markdown, requirePublic, publicMedia, Disclosure.IMMEDIATE);
    }

    public enum Disclosure { IMMEDIATE, PLAN, DUE }

    /** 预约只核对授权。到期时文件可能已被其他文章公开，仍为私密的每个文件都必须有原授权。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void check(long ownerId, Long coverMediaId, String markdown, boolean requirePublic,
                      List<Long> publicMedia, Disclosure disclosure) {
        var approved = publicMedia == null ? List.<Long>of() : publicMedia;
        var pending = new TreeSet<Long>();
        for (long id : references(coverMediaId, markdown)) {
            var asset = assets.lock(ownerId, id);
            if (asset == null || !asset.ready()) throw SiteException.invalid("引用的媒体不可用");
            if (requirePublic) {
                if (!asset.isPublic()) pending.add(id);
                // 历史媒体可能来自本次部署尚未启用的存储。向访客展示前核对读取能力。
                if (!stores.isEnabled(asset.location().provider())) {
                    throw SiteException.invalid("媒体 /media/" + id + " 的存储方式尚未启用，请更换引用或启用该存储");
                }
            }
        }
        if (!pending.isEmpty() && approved.isEmpty()) throw SiteException.invalid("请先明确公开所引用的媒体");
        if ((disclosure != Disclosure.DUE && approved.size() != pending.size())
                || !new java.util.HashSet<>(approved).containsAll(pending))
            throw SiteException.invalid("待公开的文件已变化，请重新核对文章引用");
        if (disclosure == Disclosure.PLAN) return;
        for (long id : pending) {
            if (!assets.visibility(ownerId, id, "PUBLIC")) throw SiteException.conflict("媒体状态已变化，请重新确认");
        }
    }
}
