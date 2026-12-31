package daoha.top.domain.studioai;

import daoha.top.domain.content.model.entity.ArticleSeries;
import daoha.top.domain.content.model.entity.ArticleSeries.Detail;
import daoha.top.domain.content.model.entity.ManagedArticle;
import daoha.top.domain.content.service.ArticleManagementService;
import daoha.top.domain.content.service.ArticleSeriesService;
import daoha.top.domain.studioai.StudioAgent.*;
import daoha.top.domain.studioai.StudioAiStore.Work;
import daoha.top.types.exception.SiteException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** 站主专栏操作共用管理页的领域服务，每次变更和该轮会话的成功回执在同一事务内提交。 */
@Service
public class StudioSeries {
    private final ArticleSeriesService series;
    private final ArticleManagementService articles;
    private final StudioAiConversationService conversations;
    private final TransactionTemplate tx;
    private static final String CREATE="新建|创建|建一|建个|建专栏|开设|开一|开个|新增|建立|create";
    static final String ADD="加[入进到]|放[进到入在]|归[到入类]|收[录入]|移[到入至进]|转[到至入]|挪[至到进]|添加|纳入|列入|添加到|分配|设为|add|assign";
    private static final String REMOVE="移出|移除|拿出|解除|取消归属|去掉|撤出|普通博客|普通文章|remove";
    private static final String INDEX="[专栏管理](/admin/series)";

    public StudioSeries(ArticleSeriesService series, ArticleManagementService articles,
                        StudioAiConversationService conversations, TransactionTemplate tx) {
        this.series=series;
        this.articles=articles;
        this.conversations=conversations;
        this.tx=tx;
    }

    record Reply(String text, State state) {}
    private static String safe(String value) { return value.replaceAll("[\\r\\n\\[\\]<>]"," "); }
    static String link(long id) { return "[专栏管理](/admin/series?id="+id+")"; }
    private static String label(Detail d) { return "专栏「"+safe(d.name())+"」"; }
    private static String version(Detail d) { return Long.toString(d.version()); }
    static SeriesRef ref(Detail d) { return new SeriesRef(d.id(),d.version(),false); }
    private static Reply result(Detail d, String text) {
        return new Reply(text+" "+link(d.id()),State.empty().withSeries(ref(d)));
    }

    private void complete(Work work, Supplier<Reply> operation) {
        try {
            tx.executeWithoutResult(status -> {
                var reply=operation.get();
                conversations.finish(work,reply.text(),null,reply.state());
            });
        } catch (SiteException error) {
            conversations.finish(work,error.getMessage()+"。本次没有修改专栏或文章。",null,State.empty());
        }
    }

    // 只有同一会话紧接上轮的纯文字确认有效。不能由模型、引用、附件或另一篇文章的编号代为确认。
    public boolean confirm(Work work, State previous) {
        var pending=previous.series();
        String answer=work.text().strip();
        boolean confirmed=answer.matches("确认删除[。！!]?");
        if (confirmed && (pending==null || !pending.deletePending() || !work.files().isEmpty() || !work.images().isEmpty()
                || !conversations.followsDeletionPrompt(work,pending))) {
            conversations.finish(work,"当前没有可以直接确认的专栏删除请求。请重新指定要删除的专栏。",null,State.empty());
            return true;
        }
        if (pending==null || !pending.deletePending()) return false;
        if (answer.matches("(?:取消|不删了?|取消删除|不要确认删除|算了)[。！!]?")) {
            conversations.finish(work,"已取消删除，专栏和文章均已保留。",null,State.empty().withSeries(pending.current()));
            return true;
        }
        if (!confirmed) return false;
        complete(work,()->{
            var d=series.detail(work.owner(),pending.id());
            series.delete(work.owner(),d.id(),Long.toString(pending.version()));
            return new Reply("已删除"+label(d)+"。原有 "+d.articles().size()+" 篇文章全部保留，发布状态和可见性不变。"+INDEX,State.empty());
        });
        return true;
    }

    Reply reference(Work work, SeriesIntent call, State previous) {
        var d=new SeriesReferences(work.owner(),work.text(),previous,series,articles).resolve(call.target(),false);
        return catalogue(d,"**当前目录** · #"+d.id()+" ",StudioAiSeriesReader.PAGE_SIZE);
    }

    public void run(Work work, SeriesIntent call, State previous) {
        complete(work,()->process(work,call,previous));
    }

    private Reply process(Work work, SeriesIntent call, State previous) {
        long owner=work.owner();
        String text=work.text();
        String op=call.operation();
        if (!SeriesIntent.relevant(text,previous)) throw SiteException.invalid("请说明想管理哪个专栏");
        if ("list_series".equals(op)) {
            var all=series.owned(owner);
            if (all.isEmpty()) return new Reply("还没有专栏。可以告诉我要新建的专栏名称。"+INDEX,State.empty());
            String lines=all.stream().map(s -> "- #"+s.id()+" 「"+safe(s.name())+"」 "+link(s.id())).collect(Collectors.joining("\n"));
            State context=all.size()==1?State.empty().withSeries(ref(series.detail(owner,all.get(0).id()))):State.empty();
            return new Reply("共 "+all.size()+" 个专栏。\n\n"+lines,context);
        }
        var refs=new SeriesReferences(owner,text,previous,series,articles);
        if ("read_series".equals(op)) return catalogue(refs.resolve(call.target(),false),"");
        var fields=call.fields();
        String verb=switch (op) {
            case "create_series" -> CREATE;
            case "rename_series" -> "改名|重命名|更名|改成|改为|改叫|换名|换成|修改.{0,8}名|rename";
            case "delete_series" -> "删除|删掉|删了|解散|delete";
            case "reorder_series" -> "重排|排序|顺序|按|排列|次序|调整|order";
            case "move_series_article" -> "移|调|挪|放|排|提前|往|置顶|置底|move";
            case "set_article_series" -> ADD;
            case "remove_series_articles" -> REMOVE;
            default -> throw SiteException.invalid("无法识别专栏操作");
        };
        SeriesReferences.requireCommand(text,call.evidence(),verb);
        Set<String> allowed=switch(op) {
            case "create_series" -> Set.of("name","articles");
            case "rename_series" -> Set.of("name");
            case "delete_series" -> Set.of();
            case "move_series_article" -> Set.of("article","position");
            default -> Set.of("articles");
        };
        if (!allowed.containsAll(fields.keySet())) throw SiteException.invalid("本次专栏操作包含不支持的字段");

        if ("create_series".equals(op)) {
            var created=series.create(owner,refs.suppliedName(fields.get("name")));
            var d=series.detail(owner,created.id());
            if (!fields.containsKey("articles")) {
                refs.requireComplete(List.of());
                return result(d,"已新建"+label(d)+"。");
            }
            SeriesReferences.requireCommand(text,call.evidence(),ADD);
            return membership(owner,refs,d,fields.get("articles"),false,true);
        }

        boolean remove="remove_series_articles".equals(op);
        Detail d=remove && call.target().isBlank()?null:refs.resolve(call.target(),true);
        return switch (op) {
            case "rename_series" -> {
                var saved=series.rename(owner,d.id(),version(d),refs.suppliedName(fields.get("name")));
                yield result(saved,"已将"+label(d)+"改名为「"+safe(saved.name())+"」。");
            }
            case "delete_series" -> new Reply("要删除"+label(d)+"吗？其中 "+d.articles().size()+
                    " 篇文章会全部保留并解除归属，发布状态和可见性不变。请单独回复「确认删除」或「取消」。 "+link(d.id()),
                    State.empty().withSeries(new SeriesRef(d.id(),d.version(),true)));
            case "move_series_article", "reorder_series" -> {
                List<Long> order;
                if ("move_series_article".equals(op)) {
                    order=new ArrayList<>(d.articles().stream().map(ArticleSeries.Entry::id).toList());
                    long id=refs.member(d,SeriesReferences.token(fields.get("article")));
                    int from=order.indexOf(id);
                    int to=refs.destination(fields.get("position"),from,order.size());
                    if (to<0 || to>=order.size()) throw SiteException.invalid("目标位置超出当前专栏范围");
                    order.remove(from);
                    order.add(to,id);
                } else {
                    var tokens=refs.tokens(fields.get("articles"));
                    int offset=0;
                    for (String token:tokens) {
                        int at=text.indexOf(token,offset);
                        if (at<0) throw SiteException.invalid("请按目标顺序列出每篇文章的 #编号");
                        offset=at+token.length();
                    }
                    order=tokens.stream().map(token -> refs.member(d,token)).toList();
                }
                yield catalogue(series.reorder(owner,d.id(),version(d),order),"已保存顺序。");
            }
            default -> membership(owner,refs,d,fields.get("articles"),remove,false);
        };
    }

    private Reply membership(long owner,SeriesReferences refs,Detail target,Object raw,boolean remove,boolean created) {
        var tokens=refs.tokens(raw);
        refs.requireComplete(tokens);
        var selection=tokens.stream().map(refs::article).toList();
        if (selection.stream().map(ManagedArticle::id).distinct().count()!=selection.size())
            throw SiteException.invalid("请不要重复指定同一篇文章");
        if (target==null) {
            var origin=selection.get(0).content().seriesId();
            if (origin==null) throw SiteException.invalid("这篇文章没有加入专栏");
            target=series.detail(owner,origin);
            refs.checkVersion(target);
        }
        Long next=remove?null:target.id();
        for (var a:selection) {
            a.requireEditable(false);
            a.requireUnscheduled();
            if (remove && !Objects.equals(a.content().seriesId(),target.id()))
                throw SiteException.invalid("有文章不在指定专栏内，请核对归属");
            if ("PAGE".equals(a.content().articleType())) throw SiteException.invalid("独立页面不能加入专栏");
        }
        var last=selection.get(0);
        for (var a:selection) {
            if (!Objects.equals(next,a.content().seriesId()))
                last=articles.save(owner,a.id(),a.version(),a.content().withSeries(next),false);
        }
        var saved=series.detail(owner,target.id());
        String titles=selection.stream().map(a -> "#"+a.id()+"《"+safe(a.content().title())+"》").collect(Collectors.joining("、"));
        var reply=result(saved,(created?"已新建"+label(saved)+"。":"")+titles+(remove?"已移出":"已加入")+label(saved)+"，文章内容和发布状态不变。");
        if (selection.size()!=1) return reply;
        return new Reply(reply.text(),new State("",last.id(),last.version(),List.of(),List.of(),List.of()).withSeries(ref(saved)));
    }

    private Reply catalogue(Detail d,String prefix) {
        return catalogue(d,prefix,d.articles().size());
    }

    private Reply catalogue(Detail d,String prefix,int limit) {
        StringBuilder text=new StringBuilder(prefix).append(label(d)).append("共 ").append(d.articles().size()).append(" 篇文章。");
        int index=0;
        if (d.articles().size()>limit) text.append("以下列出前 ").append(limit).append(" 篇。");
        for (var a:d.articles().subList(0,Math.min(limit,d.articles().size()))) {
            String state=a.deletedAt()!=null?"回收站":a.scheduledAt()!=null?"已定时":"DRAFT".equals(a.status())?"草稿":
                    "OFFLINE".equals(a.status())?"已下线":"PUBLIC".equals(a.visibility())?"公开":"私密";
            text.append("\n\n").append(++index).append(". #").append(a.id()).append(" 《").append(safe(a.title()))
                    .append("》 · ").append(state).append(" [查看原稿](/admin/articles/").append(a.id()).append(")");
        }
        return result(d,text+"\n\n");
    }

    /** 写稿工具不能自行指定专栏。只采纳识别授权时从站主原话取得的专栏，和写稿同事务。 */
    Long destination(Work work, Intent intent, String request, State previous) {
        String name=intent.seriesTarget();
        if (name.isBlank() && !intent.createSeries()) return null;
        if (!Set.of(Action.DRAFT,Action.PUBLISH_NEW,Action.PUBLISH_EXISTING,Action.EDIT).contains(intent.action())
                || !SeriesIntent.relevant(request,previous) || name.isBlank())
            throw SiteException.invalid("请明确要加入的专栏");
        var refs=new SeriesReferences(work.owner(),request,previous,series,articles);
        if (intent.createSeries()) {
            SeriesReferences.requireCommand(request,intent.evidence(),"(?:“|「|《)?(?:"+CREATE+").{0,16}(?:专栏|系列)");
            return series.create(work.owner(),refs.suppliedName(name)).id();
        }
        if (!refs.requestsAssignment())
            throw SiteException.invalid("请明确是否要将稿件放入指定专栏");
        return refs.resolve(name,true).id();
    }

    SeriesRef refreshed(long owner,long id) { return ref(series.detail(owner,id)); }
}
