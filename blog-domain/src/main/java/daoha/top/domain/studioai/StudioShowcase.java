package daoha.top.domain.studioai;

import daoha.top.domain.publication.model.valobj.PublicationAction;
import daoha.top.domain.showcase.model.entity.*;
import daoha.top.domain.showcase.service.*;
import daoha.top.domain.studioai.StudioAgent.*;
import daoha.top.domain.studioai.StudioAiStore.Work;
import daoha.top.types.exception.SiteException;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class StudioShowcase {
    private final ProjectService projects;
    private final ToolEntryService tools;
    private final StudioAiConversationService conversations;
    private final TransactionTemplate tx;

    public StudioShowcase(ProjectService projects,ToolEntryService tools,StudioAiConversationService conversations,TransactionTemplate tx) {
        this.projects=projects;
        this.tools=tools;
        this.conversations=conversations;
        this.tx=tx;
    }

    private record Reply(String text,ShowcaseRef ref) {}
    private static final Map<String,String> ACTIONS=Map.of("PUBLISH","发布","OFFLINE","下线","TRASH","移入回收站","RESTORE","恢复");
    private static final Map<String,String> KEYWORDS=Map.of("PUBLISH","发布(?!时间|日期)|上线|上架","OFFLINE","下线|下架|撤回|取消发布",
            "TRASH","删除|删掉|移入回收站|扔进回收站|放进回收站","RESTORE","恢复|还原");
    private ShowcaseEditor<?> service(boolean project) { return project?projects:tools; }
    private static String safe(Object text) {
        return Objects.toString(text,"").replaceAll("[\\r\\n]+"," ")
                .replaceAll("([\\\\\\[\\]<>*_`~&])","\\\\$1");
    }
    private static ShowcaseRef current(ShowcaseEntry<?> item) {
        return new ShowcaseRef(item.details() instanceof Project,item.id(),item.version(),"",Map.of());
    }
    private static String describe(ShowcaseEntry<?> item) {
        boolean project=item.details() instanceof Project;
        String name=project?((Project)item.details()).name():((ToolEntry)item.details()).name();
        String status=switch (item.status()) {case "PUBLISHED"->"已发布";case "OFFLINE"->"已下线";default->"草稿";};
        String time="DRAFT".equals(item.status())?"预设发布时间 "+ShowcaseTime.display(item.draftPublishedAt()):
                "发布时间 "+ShowcaseTime.display(item.publishedAt());
        String visibility=item.details() instanceof ToolEntry t?" · "+ShowcaseEdit.OPTIONS.get(t.visibility()):"";
        return (project?"作品":"工具")+" #"+item.id()+"「"+safe(name)+"」 · "+(item.deletedAt()==null?"":"回收站 · ")+status+visibility+
                " · "+time+" [写作台](/admin/"+(project?"projects":"tools")+"/"+item.id()+")";
    }
    private static String format(Map<String,Object> values,boolean preview) {
        var output=new StringBuilder();
        values.forEach((key,value)->{
            String text=value instanceof List<?> list?list.stream().map(Object::toString).collect(Collectors.joining("、")):
                    Objects.toString(value,"");
            String display=text.isBlank()?(preview?"清空":"未设置"):
                    switch (key) {
                        case "publicationTime" -> ShowcaseTime.display(Instant.parse(text));
                        case "visibility","developmentStage" -> ShowcaseEdit.OPTIONS.getOrDefault(text,text);
                        case "coverMediaId","iconMediaId" -> "媒体库 #"+text;
                        default -> text;
                    };
            if (!preview && display.length()>1500) display=display.substring(0,1500)+"…（可在写作台查看全文）";
            output.append("\n- ").append(ShowcaseEdit.LABELS.get(key)).append("　").append(safe(display));
        });
        return output.toString();
    }
    public void run(Work work,ShowcaseIntent intent,State previous) {
        complete(work,()->process(work,intent,previous));
    }
    private Reply process(Work work,ShowcaseIntent intent,State previous) {
        String op=intent.operation();
        boolean project=op.contains("project");
        String kind=project?"project":"catalog_tool";
        String label=project?"作品":"工具";
        if (!ShowcaseIntent.relevant(project,work.text(),previous))
            throw SiteException.invalid("请说明要管理的"+label);
        var service=service(project);
        long owner=work.owner();
        if (op.equals("list_"+kind+"s")) {
            boolean trash=work.text().contains("回收站");
            int page=intent.fields().get("page") instanceof Number n?n.intValue():1;
            var list=service.listOwned(owner,trash,page,20);
            String entries=list.items().stream().map(item->"- "+describe(item)).collect(Collectors.joining("\n"));
            return new Reply((trash?"回收站内":"")+"共有 "+list.total()+" 个"+label+"，第 "+page+" 页。\n\n"+entries,
                    list.total()==1 && list.items().size()==1?current(list.items().get(0)):null);
        }
        boolean create=op.equals("create_"+kind);
        boolean view=op.equals("view_"+kind);
        boolean transition=op.equals("change_"+kind+"_status");
        if (!(view || create || transition || op.equals("update_"+kind))) throw SiteException.invalid("无效的目录操作");
        String action=Objects.toString(intent.fields().get("action"),"");
        var refs=new ShowcaseReferences(work.text(),previous,project);
        var item=create?null:refs.resolve(service,owner,intent.target(),work.text().contains("回收站") || action.equals("RESTORE"),!view);
        if (view) return new Reply(describe(item)+"\n"+format(ShowcaseEdit.values(item),false),current(item));

        String prompt;
        Map<String,Object> changes;
        if (transition) {
            if (intent.fields().size()!=1 || !ACTIONS.containsKey(action)) throw SiteException.invalid("请单独说明要变更的状态");
            refs.authorize(KEYWORDS.get(action));
            if (!PublicationAction.valueOf(action).allows(item.status(),item.deletedAt()!=null))
                throw SiteException.invalid("当前状态不允许执行此操作");
            changes=Map.of("action",action);
            prompt="将对 "+describe(item)+" 执行 **"+ACTIONS.get(action)+"**。";
            if (action.equals("PUBLISH") || action.equals("RESTORE") && item.status().equals("PUBLISHED"))
                prompt+=item.details() instanceof ToolEntry tool && tool.visibility().equals("PRIVATE")?
                        "工具仍为私密，仅自己可见。":"操作后访客可以查看。";
        } else {
            refs.authorize(create?"创建|新建|新增|添加|加一个":"改|更名|更新|调整|编辑|换|设置|设为|清空|清除|取消|去掉|移除|重置|公开|私密|添加|替换|排序");
            if (!create && item.deletedAt()!=null) throw SiteException.invalid("请先恢复回收站中的记录");
            changes=ShowcaseEdit.checked(project,item,intent.fields(),work.text());
            prompt=(create?"将新建"+label+"草稿。":"将修改 "+describe(item)+"，其余字段保持原值。")+"\n"+format(changes,true);
            if (!create && item.status().equals("PUBLISHED") && "PUBLIC".equals(changes.get("visibility")))
                prompt+="\n\n保存后访客可以查看该工具。";
        }
        var pending=new ShowcaseRef(project,create?0:item.id(),create?0:item.version(),op,changes);
        return new Reply(prompt+"\n\n尚未保存。请核对后单独回复「确认修改」，或回复「取消」。",pending);
    }

    public boolean handleExplicit(Work work,State previous) {
        if (work.images().isEmpty() && work.files().isEmpty()) {
            var command=ShowcaseCommands.literal(work.text());
            if (command!=null) {
                run(work,command,previous);
                return true;
            }
        }
        var pending=previous.showcase();
        if (pending==null || pending.operation().isEmpty()) return false;
        String answer=work.text().strip();
        if (answer.matches("(?:取消|取消修改|算了|不改了)[。！!]?")) {
            conversations.finish(work,"已取消，没有修改作品或工具。",null,State.forShowcase(pending.current()));
            return true;
        }
        if (!answer.matches("确认修改[。！!]?")) return false;
        complete(work,()->{
            if (!work.files().isEmpty() || !work.images().isEmpty()
                    || !conversations.followsPrompt(work,state->pending.equals(state.showcase())))
                throw SiteException.invalid("请重新说明要修改的作品或工具");
            var item=save(work.owner(),pending);
            return new Reply("已保存。"+describe(item)+"\n"+format(ShowcaseEdit.values(item),false),current(item));
        });
        return true;
    }

    private ShowcaseEntry<?> save(long owner,ShowcaseRef pending) {
        var service=service(pending.project());
        boolean create=pending.id()==0;
        var item=create?null:service.owned(owner,pending.id());
        if (!create && item.version()!=pending.version()) throw SiteException.conflict("记录已变化，请先查看最新内容");
        if (pending.operation().startsWith("change_"))
            return service.change(owner,item.id(),item.version(),PublicationAction.valueOf((String)pending.fields().get("action")));
        var edit=ShowcaseEdit.merge(item,pending.fields());
        String time=(String)pending.fields().get("publicationTime");
        if (pending.project()) return create?projects.create(owner,edit.project(),time):
                projects.update(owner,item.id(),item.version(),edit.project(),time);
        return create?tools.create(owner,edit.tool(),time):tools.update(owner,item.id(),item.version(),edit.tool(),time);
    }

    private void complete(Work work,Supplier<Reply> operation) {
        try {
            tx.executeWithoutResult(status->{
                var reply=operation.get();
                conversations.finish(work,reply.text(),null,State.forShowcase(reply.ref()));
            });
        } catch (SiteException error) {
            conversations.finish(work,error.getMessage()+"。本次没有修改作品或工具。",null,State.empty());
        }
    }
}
