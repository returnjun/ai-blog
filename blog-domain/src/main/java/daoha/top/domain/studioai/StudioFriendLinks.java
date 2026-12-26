package daoha.top.domain.studioai;

import daoha.top.domain.friendlink.model.entity.FriendLink;
import daoha.top.domain.friendlink.service.FriendLinkService;
import daoha.top.domain.studioai.StudioAgent.FriendIntent;
import daoha.top.domain.studioai.StudioAgent.FriendRef;
import daoha.top.domain.studioai.StudioAgent.State;
import daoha.top.domain.studioai.StudioAiStore.Work;
import daoha.top.types.exception.SiteException;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 友链工具只读站主本人发来的文本。编号、归属、版本和实际结果均由服务端核对。 */
@Service
public class StudioFriendLinks {
    private static final Set<String> FIELDS=Set.of("name","url","description","sortOrder","visible");
    private static final Pattern LAST=Pattern.compile("刚才|刚刚|上一条|这条|那条|这个|那个|它");
    private static final Pattern DELETE=Pattern.compile("删除|删掉|移除|去掉|删了|\\bdelete\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DO_NOT_SHOW=Pattern.compile("(?:不要|不|别)(?:在首页)?(?:显示|展示|公开|可见|发布)");
    private static final Pattern SHOW=Pattern.compile("显示|展示|公开|可见|发布|上架|上线|恢复|取消隐藏|放回首页");
    private final FriendLinkService links;
    private final StudioAiConversationService conversations;
    private final TransactionTemplate tx;

    public StudioFriendLinks(FriendLinkService links, StudioAiConversationService conversations, TransactionTemplate tx) {
        this.links=links;
        this.conversations=conversations;
        this.tx=tx;
    }

    public void run(Work work, FriendIntent call, State previous) {
        try {
            tx.executeWithoutResult(status -> {
                Reply reply=apply(work.owner(),work.text(),call,previous);
                // 与实际写入共用事务。失效、重复或已撤销的任务不能留下友链改动。
                conversations.finish(work,reply.message(),null,State.forFriend(reply.friend()));
            });
        } catch (SiteException error) {
            conversations.finish(work,error.getMessage()+"。本次没有修改友链。",null,State.empty());
        }
    }

    private record Reply(String message, FriendRef friend) {}

    private Reply apply(long owner,String text,FriendIntent call,State previous) {
        if (!FriendIntent.relevant(text,previous)) throw SiteException.invalid("请说明要管理的友链");
        if ("list_friend_links".equals(call.operation())) {
            var all=links.ownedList(owner);
            if (all.isEmpty()) return new Reply("还没有友链。告诉我网站名称和完整网址，就可以添加。",null);
            String list=all.stream().limit(30).map(link -> "- "+label(link)+" · "+status(link)+" · "+safe(link.url()))
                    .collect(Collectors.joining("\n"));
            return new Reply("共 "+all.size()+" 条友链"+(all.size()>30?"，以下是前 30 条":"")+"。"
                    +"[友链管理](/admin/friend-links)\n\n"+list,all.size()==1?ref(all.get(0)):null);
        }
        if (call.evidence().isBlank() || !text.contains(call.evidence()))
            throw SiteException.invalid("请明确说明想对哪条友链做什么");
        var fields=call.fields();
        if (!FIELDS.containsAll(fields.keySet())) throw SiteException.invalid("友链参数无效");
        boolean adding="add_friend_link".equals(call.operation());
        String source=FriendIntent.mentionsLinks(previous.pending()) ? previous.pending()+"\n"+text : text;
        if (adding && !FriendIntent.mentionsLinks(source))
            throw SiteException.invalid("请明确说明要添加友链");
        var old=adding?null:resolve(owner,call.target(),text,previous.friend());
        if ("delete_friend_link".equals(call.operation())) {
            if (!fields.isEmpty() || !DELETE.matcher(text).find() ||
                    text.matches("(?is).*(?:不|别|禁止|取消|能否|是否|如何|怎么|[?？]).*"))
                throw SiteException.invalid("请明确指定要删除的友链名称或编号");
            links.remove(owner,old.id(),old.version());
            return new Reply("已删除友链 "+label(old)+"。",null);
        }
        if ((!adding && !"update_friend_link".equals(call.operation())) || fields.isEmpty())
            throw SiteException.invalid("请说明要修改的友链内容");
        String name=string(fields,"name",adding?"":old.name());
        String url=string(fields,"url",adding?"":old.url());
        if (fields.containsKey("name") && !source.contains(name))
            throw SiteException.invalid("请提供友链的网站名称");
        if (fields.containsKey("url") && !providedUrl(source,url))
            throw SiteException.invalid("请提供友链的完整网址");
        Object order=fields.getOrDefault("sortOrder",adding?0:old.sortOrder());
        Object show=fields.getOrDefault("visible",adding || old.visible());
        if (!(order instanceof Integer sort) || !(show instanceof Boolean visible))
            throw SiteException.invalid("请提供有效的友链排序和显示状态");
        if (visible && !adding && !old.visible() && !SHOW.matcher(text).find())
            throw SiteException.invalid("这条友链已隐藏，请明确是否要在首页显示");
        if (visible && (DO_NOT_SHOW.matcher(text).find() || adding && text.contains("隐藏") && !text.contains("取消隐藏")))
            throw SiteException.invalid("请确认友链应隐藏还是显示");
        var edit=new FriendLink.Edit(name,url,string(fields,"description",adding?"":old.description()),sort,visible,
                adding?null:old.version());
        FriendLink saved=adding ? links.create(owner,edit) : links.replace(owner,old.id(),edit);
        return new Reply((adding?"已添加友链 ":"已更新友链 ")+label(saved)+"，"+status(saved)+"。"
                +"[友链管理](/admin/friend-links)",ref(saved));
    }

    private FriendLink resolve(long owner,String target,String text,FriendRef previous) {
        boolean last="LAST".equals(target) && previous!=null && LAST.matcher(text).find();
        if (target.isBlank() || !last && !text.contains(target))
            throw SiteException.invalid("请在消息中写明友链的完整站名、原网址或 #编号");
        String key=last?"#"+previous.id():target;
        boolean byId=key.matches("#[1-9]\\d*");
        if (!last && byId && !Pattern.compile(Pattern.quote(key)+"(?!\\d)").matcher(text).find())
            throw SiteException.invalid("请核对友链编号");
        boolean byUrl=key.matches("(?i)https?://.*");
        if (byUrl && !providedUrl(text,key)) throw SiteException.invalid("请核对原网址");
        String address=byUrl?FriendLink.Edit.address(key):"";
        var matches=links.ownedList(owner).stream().filter(link -> byId ? key.equals("#"+link.id())
                : byUrl ? address.equals(link.url()) : key.equalsIgnoreCase(link.name())).toList();
        if (matches.isEmpty()) throw SiteException.invalid("没找到对应的友链，请核对原站名或 #编号");
        if (matches.size()>1) throw SiteException.invalid("有多条同名友链，请用 #编号 指定其中一条");
        var link=matches.get(0);
        if (previous!=null && previous.id()==link.id() && previous.version()!=link.version())
            throw SiteException.conflict("这条友链已变动，请先查看最新列表");
        return link;
    }

    private static String string(Map<String,Object> fields,String key,String fallback) {
        if (fields.getOrDefault(key,fallback) instanceof String text) return text.strip();
        throw SiteException.invalid("请提供有效的友链文本");
    }
    private static boolean providedUrl(String source,String url) {
        return Pattern.compile("(?<![\\w/=?&])"+Pattern.quote(url)+"(?=$|[\\s，。；、！）」】》”\"'<>])")
                .matcher(source).find();
    }
    private static FriendRef ref(FriendLink link) { return new FriendRef(link.id(),link.version()); }
    private static String label(FriendLink link) { return "#"+link.id()+"「"+safe(link.name())+"」"; }
    private static String status(FriendLink link) { return (link.visible()?"首页展示":"已隐藏")+"，排序 "+link.sortOrder(); }
    private static String safe(String value) { return value.replaceAll("[\\r\\n\\[\\]<>]"," "); }
}
