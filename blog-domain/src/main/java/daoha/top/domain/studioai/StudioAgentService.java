package daoha.top.domain.studioai;

import daoha.top.domain.content.model.entity.ManagedArticle;
import daoha.top.domain.content.model.valobj.ArticleManagementFilter;
import daoha.top.domain.content.service.ArticleManagementService;
import daoha.top.domain.studioai.StudioAgent.*;
import daoha.top.domain.studioai.StudioAiStore.Work;
import daoha.top.types.exception.SiteException;
import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 模型选择工具，站主的会话范围、实际目标和写入事务由服务端负责。 */
@Service
public class StudioAgentService {
    private final StudioAiConversationService conversations;
    private final StudioAgentWriter writer;
    private final StudioFriendLinks friendLinks;
    private final StudioSeries series;
    private final StudioAlbums albums;
    private final StudioShowcase showcase;
    private final StudioArticleSeo articleSeo;
    private final ArticleManagementService articles;
    private final TransactionTemplate tx;

    public StudioAgentService(StudioAiConversationService conversations,StudioAgentWriter writer,
                              ArticleManagementService articles,TransactionTemplate tx, StudioFriendLinks friendLinks,
                              StudioArticleSeo articleSeo, StudioSeries series, StudioAlbums albums, StudioShowcase showcase) {
        this.showcase=showcase;
        this.albums=albums;
        this.series=series;
        this.friendLinks=friendLinks;
        this.articleSeo=articleSeo;
        this.conversations=conversations; this.writer=writer; this.articles=articles; this.tx=tx;
    }

    private static State context(String pending,ManagedArticle article,List<Long> choices,List<Long> images,List<Long> media) {
        return new State(pending,article==null?null:article.id(),article==null?null:article.version(),choices,images,media);
    }
    private void finish(Work work,String text,String slug,State state) {
        conversations.finish(work,text,slug,state);
    }
    private record Target(ManagedArticle article,String question,List<Long> choices) {
        Target(ManagedArticle article) { this(article,null,List.of()); }
        Target(String question) { this(null,question,List.of()); }
    }

    private Target resolve(long owner,StudioArticleReference ref,String request,State previous,boolean follow) {
        Long id=ref.id();
        String target=ref.title();
        if (id==null) {
            if (target.isBlank() || target.length()>200 || !request.toLowerCase(Locale.ROOT).contains(target.toLowerCase(Locale.ROOT)))
                return new Target("你想操作哪一篇？可以直接告诉我文章原来的标题。");
            var result=articles.list(owner,ArticleManagementFilter.from(false,null,null,null,target),1,20);
            var active=result.items();
            if (active.isEmpty()) return new Target("没有找到标题包含「"+target+"」的文章。原来的标题或文章编号是什么？");
            var exact=active.stream().filter(a->a.content().title().equalsIgnoreCase(target)).toList();
            if (result.total()<=active.size() && exact.size()==1) id=exact.get(0).id();
            else if (result.total()==1) id=active.get(0).id();
            else {
                var options=(exact.size()>1?exact:active).stream().limit(6).toList();
                String list=options.stream().map(a->"- #"+a.id()+" 《"+safeTitle(a.content().title())+"》 · "+
                        ("DRAFT".equals(a.status())?"草稿":a.published()?"已发布":"已下线")+" · "+
                        a.updatedAt().atZone(java.time.ZoneId.of("Asia/Shanghai")).toLocalDate()+" · "+
                        "[查看原稿](/admin/articles/"+a.id()+")")
                        .collect(Collectors.joining("\n"));
                return new Target(null,"找到了多篇匹配的文章，你指哪一篇？直接回复编号即可。\n\n"+list,
                        options.stream().map(ManagedArticle::id).toList());
            }
        }
        var article=articles.detail(owner,id);
        article.requireEditable(false);
        if ((follow || ref.id()!=null) && previous.stale(id,article.version()) ||
                follow && !previous.confirmMedia().isEmpty() && !id.equals(previous.articleId()))
            return new Target("这篇文章已变化，本次没有保存或公开文件。请核对最新原稿后重新说明要求。");
        return new Target(article);
    }

    public void run(StudioAgent model,Work work,List<StudioAiStore.Message> history,List<StudioAiModel.ChatLine> recent,
                    StudioAiFileContext files,BiFunction<String,List<Long>,StudioAiModel.Tools> toolsFor,
                    Function<List<Long>,List<StudioAiModel.Image>> readImages) {
        State previous=conversations.previous(work,history);
        if (showcase.handleExplicit(work,previous) || albums.confirm(work,previous) || series.confirm(work,previous)) return;
        String instruction=work.text();
        var referenced=files.select(instruction,work.files(),history,"");
        var direct=work.images().isEmpty() && work.files().isEmpty()
                ? Intent.explicitRelease(work.text(),previous) : Optional.<Intent>empty();
        Decision decision=direct.isPresent() ? direct.get() :
                model.identify(work.model(),recent,previous,work.text(),work.images().size(),referenced.size());
        if (decision instanceof ShowcaseIntent call) {
            showcase.run(work,call,previous);
            return;
        }
        if (decision instanceof AlbumIntent call) {
            albums.run(work,call,previous);
            return;
        }
        if (decision instanceof SeriesIntent call) {
            if (!call.needsAnalysis(work.text())) {
                series.run(work,call,previous);
                return;
            }
            // 只读工具查到目录后按站主问题分析，模型不能再获得写工具。模型调用期间不持有数据库锁。
            var tools=toolsFor.apply(null,referenced);
            String data;
            State state=State.empty();
            try {
                if ("read_series".equals(call.operation())) {
                    var source=series.reference(work,call,previous);
                    data=source.text();
                    state=source.state();
                } else {
                    data=tools.listArticleSeries("",1);
                }
            } catch (SiteException ex) {
                finish(work,ex.getMessage()+"。请核对要查看的专栏。",null,State.empty());
                return;
            }
            var answer=model.respondToIntent(work.model(),recent,instruction,readImages.apply(work.images()),tools,Action.REPLY,data,List.of("专栏"));
            if (answer.operation()!=null && !"ask_user".equals(answer.operation())) throw new StudioAiModel.Unavailable("本次仅允许查看专栏");
            String intro=state.series()==null?"":data+"\n\n**助手分析**\n\n";
            finish(work,intro+answer.text(),null,state);
            return;
        }
        if (decision instanceof FriendIntent link) {
            friendLinks.run(work,link,previous);
            return;
        }
        Intent intent=(Intent)decision;
        boolean follow=!previous.pending().isBlank() && (intent.continuation() ||
                StudioArticleReference.selection(work.text(),previous.choices()));
        boolean wantsFiles=intent.resources().contains("附件");
        var selectedFiles=referenced.isEmpty() && (follow || wantsFiles)
                ? files.select(instruction,work.files(),history,follow?previous.pending():"",wantsFiles) : referenced;
        String request=(follow?previous.pending()+"\n":"")+work.text();
        if (request.length()>24000) {
            finish(work,"补充内容较长，请把最新要求合并成一条消息再发。",null,State.empty());
            return;
        }
        var photos=work.images().isEmpty() && follow ? previous.images() : work.images();
        String articleRequest=intent.seriesTarget().isBlank()?work.text():
                work.text().replaceAll("(?:专栏|專欄|系列)\\s*(?:编号|ID)?\\s*#[0-9]+","专栏");
        var ref=StudioArticleReference.resolve(intent.target(),articleRequest,previous,follow);
        var identified=intent.forTarget(work.text(),ref.id(),previous.articleId());
        boolean lookup=!follow && (identified==Action.REPLY || identified==Action.ASK)
                && StudioArticleReference.explicitLookup(work.text());
        boolean adviceOnly=StudioArticleReference.adviceOnly(work.text());
        // 识别器只知道有附件。缺少的细节可能就在文件中，交给只读生成先核对。
        // 要求再读资料不是对历史写入的确认。
        boolean justRead=!selectedFiles.isEmpty() && StudioAiFileContext.readOnlyRequest(instruction);
        boolean clarifyFiles=!selectedFiles.isEmpty() && identified==Action.ASK && !justRead;
        boolean readFiles=justRead || clarifyFiles;
        var action=lookup || adviceOnly || readFiles ? Action.REPLY : identified;
        if (!action.operations().isEmpty() && ShowcaseIntent.subject(work.text(),previous)) {
            finish(work,"请说明要操作的作品或工具名称及改动内容。没有改动文章。",null,State.empty());
            return;
        }
        if (!action.operations().isEmpty() && StudioArticleReference.albumSubject(request,previous)) {
            finish(work,"请明确本次要处理的相册或照片。没有改动文章。",null,State.empty());
            return;
        }
        if ((action==Action.EDIT || action==Action.VISIBILITY || action==Action.RESTORE)
                && StudioArticleSeo.mentionsSeo(request)) {
            finish(work,"SEO 设置和原稿分别管理。请说明要修改的 SEO 项目，原稿和发布状态均未改变。",null,State.empty());
            return;
        }
        if (action==Action.ASK || !action.operations().isEmpty() &&
                (intent.evidence().isBlank() || !work.text().contains(intent.evidence()))) {
            String question=action==Action.ASK && !intent.question().isBlank() ? intent.question() :
                    "你希望我怎么处理？可以直接说「保存为草稿」「公开发布」或描述想修改的地方。";
            finish(work,question,null,previous.asking(request,follow,ref.id()!=null && ref.id().equals(previous.articleId()),photos));
            return;
        }
        if (follow && !previous.choices().isEmpty() && !action.operations().isEmpty() &&
                (!action.needsTarget() || ref.id()==null)) {
            String options=previous.choices().stream().map(id->"#"+id).collect(Collectors.joining("、"));
            finish(work,"请从 "+options+" 中选一篇，只回复一个编号即可。",null,previous);
            return;
        }
        Target target;
        try {
            target=action.needsTarget()?resolve(work.owner(),ref,request,previous,follow):new Target((ManagedArticle)null);
        } catch(SiteException missing) {
            target=new Target("没找到可以操作的这篇文章。请告诉我当前标题或编号。");
        }
        if (target.question()!=null) {
            finish(work,target.question(),null,context(request,null,target.choices(),photos,List.of()));
            return;
        }
        var article=target.article();
        var seo=action.seo()?articleSeo.read(work.owner(),article.id(),true):null;
        String query=StudioWebSearch.requested(work.text());
        if (query==null && !intent.webQuery().isEmpty()) {
            String keyword=intent.webQuery();
            if (!work.text().contains(keyword) || keyword.length()>100 || keyword.matches("(?is).*(?:@|sk-|bearer |密码|密钥|验证码|[\\r\\n]).*")) {
                finish(work,"需要联网查询哪些公开关键词？请只发要搜索的词。",null,context(request,article,List.of(),photos,List.of()));
                return;
            }
            query=keyword;
        }
        List<Long> selected=intent.useImages()?photos:List.of();
        Result result;
        var literal=direct.isPresent()
                ? Optional.of(new Result("","publish_existing",Map.of())) : intent.literalEdit(request);
        if (article!=null && literal.isPresent() && query==null && photos.isEmpty() && selectedFiles.isEmpty()) {
            result=literal.get();
        } else {
            var tools=toolsFor.apply(query,selectedFiles);
            String original=article==null?"":tools.readArticle(article.id(),0);
            if (seo!=null) original+="\n该稿件的独立 SEO 设置及检查结果如下。\n"+seo.json();
            String prompt=(follow && !readFiles?"继续完成此前要求："+previous.pending()+"\n站主补充：":"")+instruction;
            if (readFiles) prompt+="\n请依据附件回答本轮问题。仅在读过资料仍缺必要信息时追问。本轮没有执行写入或发布。";
            if (!photos.isEmpty()) prompt+="\n这次图片对应的媒体编号，顺序不变："+photos;
            if (query!=null) prompt+="\n本轮公开联网检索词："+query;
            var resources=new LinkedHashSet<>(intent.resources());
            if (adviceOnly) prompt+="\n只给出具体建议。参考对话中已经确定的对象，不要求站主先给出建议。";
            if (lookup) {
                resources.add("文章");
                prompt+="\n工作台要求：请先检索或读取站主所指文章，核对结果后回答。如有多篇同名文章，再请站主选择。";
            }
            result=model.respondToIntent(work.model(),recent,prompt,readImages.apply(photos),tools,action,original,List.copyOf(resources));
            if (action==Action.REPLY && result.operation()==null) {
                // 检索只改变当前会话的指代。没有唯一实读原稿时，不能悄悄沿用上次写入的文章。
                var next=clarifyFiles ? previous.asking(request,follow,ref.id()!=null && ref.id().equals(previous.articleId()),photos)
                        : State.afterReply(tools.singleArticleRead());
                finish(work,result.text(),null,next);
                return;
            }
        }
        if ("ask_user".equals(result.operation())) {
            finish(work,result.text().isBlank()?"还需要补充哪些内容？":result.text(),null,
                    context(request,article,List.of(),photos,List.of()));
            return;
        }
        if (!action.permits(result.operation())) throw new StudioAiModel.Unavailable("模型未选择有效操作，未修改文章。");
        if (seo!=null) {
            try {
                article.requireVersion(seo.version());
                articleSeo.save(work,intent,seo,previous,result);
            } catch (SiteException error) {
                finish(work,error.getMessage()+"。本次没有修改 SEO 设置。",null,State.empty());
            }
            return;
        }
        var fields=new LinkedHashMap<>(result.fields());
        if (article!=null) {
            // 模型不能将已辨认的目标换成从正文或附件读到的另一个 ID。
            if (fields.containsKey("articleId") && !String.valueOf(article.id()).equals(String.valueOf(fields.get("articleId"))) ||
                    fields.containsKey("version") && !String.valueOf(article.version()).equals(String.valueOf(fields.get("version")))) {
                finish(work,"文章编号或版本与读取结果不一致，我没有保存。请告诉我最新的修改要求。",null,State.empty());
                return;
            }
            fields.put("articleId",article.id());
            fields.put("version",article.version());
            if (fields.containsKey("visibility") && !Objects.equals(fields.get("visibility"),intent.visibility())
                    && !Objects.equals(fields.get("visibility"),article.content().visibility())) {
                finish(work,"是否需要同时改变文章可见性？当前还没有提交修改。",null,context(request,article,List.of(),photos,List.of()));
                return;
            }
        }
        Set<Long> allowed=new HashSet<>(selected);
        if (follow && intent.confirmMedia() && article!=null && Objects.equals(previous.articleId(),article.id()))
            allowed.addAll(previous.confirmMedia());
        try {
            tx.executeWithoutResult(status->{
                var destination=series.destination(work,intent,request,previous);
                var saved=writer.apply(work.owner(),result.operation(),fields,selected,allowed,destination);
                boolean visible=saved.published() && saved.content().publicWhenPublished();
                String verb=switch(action) {
                    case DRAFT -> "已保存私密草稿";
                    case PUBLISH_NEW,PUBLISH_EXISTING -> "已公开发布";
                    case RESTORE -> "已恢复历史版本";
                    case VISIBILITY -> saved.content().publicWhenPublished()?"已将可见性设为公开":"已转为私密";
                    case INSERT_IMAGE -> "已插入配图";
                    default -> "已更新";
                };
                String text=verb+"《"+safeTitle(saved.content().title())+"》。[查看原稿](/admin/articles/"+saved.id()+")";
                State state=context("",saved,List.of(),List.of(),List.of());
                if (saved.content().seriesId()!=null) {
                    long id=saved.content().seriesId();
                    state=state.withSeries(series.refreshed(work.owner(),id));
                    text+=" 所属专栏「"+safeTitle(saved.seriesName())+"」。"+StudioSeries.link(id);
                }
                finish(work,text,visible?saved.content().slug():null,state);
            });
        } catch (StudioAgentWriter.MediaQuestion question) {
            finish(work,question.getMessage(),null,context(request,article,List.of(),photos,question.ids()));
        } catch (SiteException error) {
            // 写入事务已完全回滚。只单独保存问题，不能向用户报告写入成功。
            finish(work,error.getMessage()+"。本轮未写入，请补充或更正要求。",null,
                    context(request,article,List.of(),photos,List.of()));
        }
    }

    private static String safeTitle(String text) {
        return text.replaceAll("[\\r\\n\\[\\]<>]"," ");
    }
}
