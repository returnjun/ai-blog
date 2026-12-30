package daoha.top.domain.studioai;

import daoha.top.domain.content.adapter.repository.IArticleHistory;
import daoha.top.domain.content.adapter.repository.IArticleHistory.Snapshot;
import daoha.top.domain.content.model.entity.ManagedArticle;
import daoha.top.domain.content.model.valobj.ArticleContent;
import daoha.top.domain.content.service.ArticleManagementService;
import daoha.top.domain.content.service.ArticleSeriesService;
import daoha.top.domain.media.adapter.repository.IMediaAssetRepository;
import daoha.top.domain.media.service.MediaReferenceService;
import daoha.top.domain.studioai.StudioEditStore.*;
import daoha.top.types.exception.SiteException;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 手动审稿和对话执行共用改稿校验。旧审稿记录仍可由站主核对、确认或撤销。 */
@Service
public class StudioEditService {
    public record Preview(Ticket ticket, Snapshot before, Snapshot after, String status, List<Picture> expose) {}
    private final StudioEditStore reviews;
    private final ArticleManagementService articles;
    private final IArticleHistory history;
    private final ArticleSeriesService series;
    private final IMediaAssetRepository assets;

    public StudioEditService(StudioEditStore reviews, ArticleManagementService articles, IArticleHistory history,
            IMediaAssetRepository assets, ArticleSeriesService series) {
        this.series=series;
        this.reviews=reviews; this.articles=articles; this.history=history; this.assets=assets;
    }

    public List<Ticket> tickets(long owner,long conversation) { return reviews.byConversation(owner,conversation); }
    public List<Picture> pictures(long owner,String query,int page) { return reviews.pictures(owner,query,page); }
    public List<IArticleHistory.Revision> versions(long owner,long id,Integer before) {
        articles.detail(owner,id).requireEditable(false);
        return history.revisions(owner,id,before==null?Integer.MAX_VALUE:before);
    }

    private ManagedArticle original(long owner,Long id,Integer version) {
        if (id==null) return null;
        var article=articles.detail(owner,id);
        article.requireEditable(false);
        article.requireVersion(version);
        return article;
    }

    record Plan(ManagedArticle original,Snapshot proposed) {}

    private static void requireChange(Snapshot before,Snapshot after) {
        if (after.equals(before)) throw SiteException.invalid("内容没有变化，无需再次保存");
    }

    void requireImage(long owner,long mediaId) {
        var image=assets.owned(owner,mediaId);
        if (image==null || !image.ready() || !Set.of("image/jpeg","image/png","image/webp","image/gif").contains(image.mime()))
            throw SiteException.invalid("请选择自己媒体库中可用的图片");
    }

    Plan plan(long owner,ArticleEdit change,boolean preserveVisibility) {
        var old=change.creating()?null:original(owner,change.articleId(),change.version());
        if ("insert_image".equals(change.operation())) requireImage(owner,change.imageId());
        Snapshot before=old==null?null:Snapshot.of(old);
        Snapshot restore="restore_article".equals(change.operation())?
                restorable(owner,history.read(owner,old.id(),change.restoreVersion())):null;
        Snapshot after=change.propose(before,restore,preserveVisibility);
        requireChange(before,after);
        return new Plan(old,after);
    }

    @Transactional
    public Preview propose(long owner,Long conversation,String request,ArticleEdit change) {
        var plan=plan(owner,change,false);
        var old=plan.original();
        long id=reviews.create(owner,conversation,request,change.operation(),old==null?null:old.id(),
                old==null?null:old.version(),plan.proposed());
        return preview(owner,reviews.get(owner,id,false),old,false);
    }

    @Transactional(readOnly=true)
    public Preview preview(long owner,long id) {
        Review review=reviews.get(owner,id,false);
        var t=review.ticket();
        requirePending(t);
        return preview(owner,review,original(owner,t.articleId(),t.version()),false);
    }

    private Snapshot restorable(long owner,Snapshot snapshot) {
        return new Snapshot(series.restorable(owner,snapshot.content()),snapshot.publishedAt());
    }

    private Preview preview(long owner,Review review,ManagedArticle old,boolean lock) {
        var proposed="restore_article".equals(review.ticket().operation())
                ? restorable(owner,review.proposed()) : review.proposed();
        var content=proposed.content();
        boolean visible=old!=null && old.published() && content.publicWhenPublished();
        var files=privateMedia(owner,content,lock);
        return new Preview(review.ticket(),old==null?null:Snapshot.of(old),proposed,
                old==null?"DRAFT":old.status(),visible?files:List.of());
    }

    List<Picture> privateMedia(long owner,ArticleContent content,boolean lock) {
        List<Picture> files=new ArrayList<>();
        for (long mediaId : MediaReferenceService.references(content.coverMediaId(),content.bodyMarkdown())) {
            var media=lock?assets.lock(owner,mediaId):assets.owned(owner,mediaId);
            if (media==null || !media.ready()) throw SiteException.invalid("正文或封面引用的媒体不可用，请检查后重试");
            if (!media.isPublic()) files.add(new Picture(mediaId,media.name(),media.visibility()));
        }
        return List.copyOf(files);
    }

    private void requirePending(Ticket ticket) {
        if (!"PENDING".equals(ticket.state())) throw SiteException.conflict("此改稿已处理或已过期，请重新生成");
    }

    @Transactional
    public Ticket apply(long owner,long id,Integer baseVersion,List<Long> publicMedia) {
        Review review=reviews.get(owner,id,true);
        Ticket t=review.ticket();
        if ("APPLIED".equals(t.state())) return t;
        requirePending(t);
        if (!Objects.equals(t.version(),baseVersion)) throw SiteException.conflict("请重新打开改稿并确认版本");
        ManagedArticle old=original(owner,t.articleId(),t.version());
        var preview=preview(owner,review,old,true);
        // 旧版待审稿可能仅修改了已移除的字段，不能为无变化的稿件创建新版本。
        requireChange(preview.before(),preview.after());
        var expected=preview.expose().stream().map(Picture::id).toList();
        if (!expected.equals(publicMedia==null?List.of():publicMedia))
            throw SiteException.conflict("待公开的文件已变化或未确认，请重新预览并确认");
        ManagedArticle result=old==null?articles.create(owner,review.proposed().content())
                :articles.applyReview(owner,t.articleId(),t.version(),preview.after(),expected);
        reviews.finish(owner,id,result.id(),result.version());
        return reviews.get(owner,id,true).ticket();
    }

    @Transactional
    public Ticket dismiss(long owner,long id) {
        Ticket current=reviews.get(owner,id,true).ticket();
        if ("DISMISSED".equals(current.state())) return current;
        requirePending(current);
        reviews.finish(owner,id,null,null);
        return reviews.get(owner,id,true).ticket();
    }

    @Transactional public void expire() { reviews.expire(); }
}
