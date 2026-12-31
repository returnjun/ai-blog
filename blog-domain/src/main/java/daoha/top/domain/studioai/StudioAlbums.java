package daoha.top.domain.studioai;

import daoha.top.domain.media.model.entity.PhotoAlbum;
import daoha.top.domain.media.model.entity.PhotoAlbum.*;
import daoha.top.domain.media.service.PhotoAlbumService;
import daoha.top.domain.studioai.StudioAgent.*;
import daoha.top.domain.studioai.StudioAiStore.Work;
import daoha.top.types.exception.SiteException;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 会话只管理相册和成员关系。照片的独立可见性、存储和删除权限始终由媒体库管理。 */
@Service
public class StudioAlbums {
    private static final String INDEX="[相册管理](/admin/albums)";
    private final PhotoAlbumService albums;
    private final StudioAiConversationService conversations;
    private final TransactionTemplate tx;

    public StudioAlbums(PhotoAlbumService albums,StudioAiConversationService conversations,TransactionTemplate tx) {
        this.albums=albums;
        this.conversations=conversations;
        this.tx=tx;
    }

    private record Reply(String text,AlbumRef ref) {}
    private static String safe(String text) { return text.replaceAll("[\\r\\n\\[\\]<>]"," "); }
    private static String label(Header h) { return "相册 #"+h.id()+"「"+safe(h.title())+"」"; }
    private static String link(Header h) { return "[查看相册](/admin/albums?id="+h.id()+")"; }
    private static String summary(Header h) {
        return label(h)+" · "+("PUBLIC".equals(h.visibility())?"公开":"私密")+" · "+h.photoCount()+" 张 "+link(h);
    }
    private static AlbumRef ref(Header h) { return new AlbumRef(h.id(),h.version(),false,null); }

    /** 只有紧邻提示的纯文本回复能确认。确认时重读版本和成员，不重新让模型推断操作。 */
    public boolean confirm(Work work,State previous) {
        var pending=previous.album();
        if (pending==null || !pending.deletePending() && pending.publication()==null) return false;
        String answer=work.text().strip();
        if (answer.matches("(?:取消|取消删除|取消公开|不删了?|不公开了?|算了|不要确认(?:公开|删除))[。！!]?")) {
            conversations.finish(work,"已取消，相册和照片都没有改变。",null,State.forAlbum(pending.current()));
            return true;
        }
        if (!answer.matches("确认(?:删除|公开)[。！!]?")) return false;
        complete(work,()->{
            if (pending.deletePending()!=answer.startsWith("确认删除") || !work.images().isEmpty() || !work.files().isEmpty()
                    || !conversations.followsPrompt(work,state -> pending.equals(state.album())))
                throw SiteException.invalid("确认与上一条相册请求不匹配，请重新说明要求");
            PhotoAlbum current=pending.id()==0?null:albums.owned(work.owner(),pending.id());
            if (current!=null && current.header().version()!=pending.version())
                throw SiteException.conflict("相册已变化，请先核对最新内容");
            if (pending.deletePending()) {
                albums.remove(work.owner(),pending.id(),pending.version());
                return new Reply("已删除"+label(current.header())+"，媒体库原图全部保留。"+INDEX,null);
            }
            var publish=pending.publication();
            return save(work.owner(),current,publish.title(),publish.description(),"PUBLIC",publish.additions(),true);
        });
        return true;
    }

    public void run(Work work,AlbumIntent call,State previous) {
        complete(work,()->process(work,call,previous));
    }
    private void complete(Work work,Supplier<Reply> operation) {
        try {
            tx.executeWithoutResult(status -> {
                var reply=operation.get();
                // 成功写入和任务租约提交必须原子完成。
                conversations.finish(work,reply.text(),null,State.forAlbum(reply.ref()));
            });
        } catch (SiteException error) {
            conversations.finish(work,error.getMessage()+"。本次没有修改相册或照片。",null,State.empty());
        }
    }

    private Reply process(Work work,AlbumIntent call,State previous) {
        long owner=work.owner();
        String op=call.operation();
        if (!AlbumIntent.relevant(work.text(),previous)) throw SiteException.invalid("请说明要管理的相册");
        if ("list_albums".equals(op)) {
            var all=albums.ownedList(owner);
            String list=all.stream().map(h -> "- "+summary(h)).collect(Collectors.joining("\n"));
            return new Reply("共 "+all.size()+" 个相册。"+INDEX+"\n\n"+list,all.size()==1?ref(all.get(0)):null);
        }
        var refs=new AlbumReferences(work,previous);
        if ("read_album".equals(op)) return catalogue(refs.resolve(albums,call.target(),false),"");
        refs.authorize(call);
        var fields=call.fields();
        if ("create_album".equals(op)) {
            if (!AlbumIntent.mentions(work.text())) throw SiteException.invalid("请明确说明要新建相册");
            var additions=fields.containsKey("photos")?refs.photos(fields.get("photos"),List.of(),true,false):List.<Long>of();
            if (additions.isEmpty() && refs.requestsPhotos(work.images()))
                throw SiteException.invalid("请说明新相册要加入的照片 #编号 或本轮附图");
            return save(owner,null,refs.supplied(fields,"title",""),refs.supplied(fields,"description",""),
                    refs.visibility(fields,"PRIVATE"),additions,false);
        }
        var current=refs.resolve(albums,call.target(),true);
        var h=current.header();
        return switch(op) {
            case "delete_album" -> {
                if (refs.requestsPhotos(work.images())) throw SiteException.invalid("请区分删除相册和移出照片");
                yield new Reply("要删除"+label(h)+"吗？其中 "+h.photoCount()+" 张照片的原图将保留在媒体库。"
                        +"请单独回复「确认删除」或「取消」。"+link(h),new AlbumRef(h.id(),h.version(),true,null));
            }
            case "update_album" -> {
                if (fields.isEmpty()) throw SiteException.invalid("请说明要修改的相册属性");
                if (refs.requestsPhotos(work.images()) || refs.mentions("照片|图片|配图|图注|封面"))
                    throw SiteException.invalid("请单独指定照片操作，相册属性未改动");
                String title=refs.supplied(fields,"title",h.title());
                String description=refs.supplied(fields,"description",h.description());
                if (!title.equals(h.title()) && !refs.mentions("名|标题|改叫|改成|改为|rename|title") ||
                        !description.equals(h.description()) && !refs.mentions("简介|描述|介绍|说明|description"))
                    throw SiteException.invalid("请明确要修改的相册名称或简介");
                yield save(owner,current,title,description,refs.visibility(fields,h.visibility()),List.of(),false);
            }
            case "add_album_photos" -> save(owner,current,h.title(),h.description(),h.visibility(),
                    refs.photos(fields.get("photos"),current.photos(),true,false),false);
            default -> editPhotos(owner,refs,current,call);
        };
    }

    /** 新建、变更可见性及新增成员共用同一项公开授权规则。已有公开相册只需确认新增部分。 */
    private Reply save(long owner,PhotoAlbum current,String title,String description,String visibility,
                       List<Long> additions,boolean confirmed) {
        Header h=current==null?null:current.header();
        var photos=new ArrayList<Photo>();
        if (current!=null) photos.addAll(current.photos());
        for (long id:additions) photos.add(new Photo(id,""));
        boolean opening="PUBLIC".equals(visibility) && (h==null || !"PUBLIC".equals(h.visibility()));
        List<Long> publishIds=opening?photos.stream().map(Photo::mediaId).toList():
                "PUBLIC".equals(visibility)?additions:List.of();
        var edit=new Edit(title,description,visibility,h==null?null:h.coverMediaId(),photos,
                h==null?0L:h.version(),publishIds);
        if (!confirmed && (opening || !publishIds.isEmpty())) {
            var publication=new AlbumPublication(edit.title(),edit.description(),additions);
            var ref=new AlbumRef(h==null?0:h.id(),edit.version(),false,publication);
            String ids=publishIds.stream().map(id -> "#"+id).collect(Collectors.joining("、"));
            String target=h==null?"新建公开相册「"+safe(title)+"」":label(h)+(opening?" 将设为公开":" 已公开");
            if (h!=null && !title.equals(h.title())) target+="，改名为「"+safe(title)+"」";
            return new Reply(target+"。访客将可查看相册简介和本次新增公开的 "+publishIds.size()+" 张照片"
                    +(ids.isEmpty()?"":"（"+ids+"）")+"。媒体库原图权限不变。请单独回复「确认公开」或「取消」。",ref);
        }
        var saved=h==null?albums.create(owner,edit):albums.replace(owner,h.id(),edit);
        return catalogue(saved,h==null?"已新建":"已更新");
    }

    private Reply editPhotos(long owner,AlbumReferences refs,PhotoAlbum current,AlbumIntent call) {
        Header h=current.header();
        var photos=new ArrayList<>(current.photos());
        Long cover=h.coverMediaId();
        var fields=call.fields();
        String op=call.operation();
        boolean multiple="reorder_album_photos".equals(op) || "remove_album_photos".equals(op);
        Object raw=multiple?fields.get("photos"):Collections.singletonList(fields.get("photo"));
        var ids=refs.photos(raw,photos,false,"move_album_photo".equals(op));
        var members=photos.stream().collect(Collectors.toMap(Photo::mediaId,p -> p));
        if (!members.keySet().containsAll(ids)) throw SiteException.invalid("有照片不属于该相册，请核对照片编号");
        var first=members.get(ids.get(0));
        switch(op) {
            case "remove_album_photos" -> {
                photos.removeIf(p -> ids.contains(p.mediaId()));
                if (ids.contains(cover)) cover=null;
            }
            case "reorder_album_photos" -> {
                if (ids.size()!=photos.size()) throw SiteException.invalid("请按顺序列出相册全部照片，或指定单张移动");
                photos.clear();
                ids.forEach(id -> photos.add(members.get(id)));
            }
            case "move_album_photo" -> {
                int to=refs.destination(fields.get("position"),photos.indexOf(first),photos.size());
                if (to<0 || to>=photos.size()) throw SiteException.invalid("目标位置超出相册范围");
                photos.remove(first);
                photos.add(to,first);
            }
            case "set_album_cover" -> cover=first.mediaId();
            case "set_photo_caption" -> {
                if (!fields.containsKey("caption")) throw SiteException.invalid("请给出照片说明");
                photos.set(photos.indexOf(first),new Photo(first.mediaId(),refs.supplied(fields,"caption",first.caption())));
            }
            default -> throw SiteException.invalid("无法识别照片操作");
        }
        var edit=new Edit(h.title(),h.description(),h.visibility(),cover,photos,h.version(),List.of());
        var saved=albums.replace(owner,h.id(),edit);
        return catalogue(saved,"remove_album_photos".equals(op)?"已移出选中照片，媒体库原图保留。":"已更新");
    }

    private Reply catalogue(PhotoAlbum album,String prefix) {
        Header h=album.header();
        var text=new StringBuilder(prefix).append(summary(h));
        if (!h.description().isBlank()) text.append("\n\n").append(safe(h.description()));
        int i=0;
        for (var photo:album.photos()) {
            text.append("\n\n").append(++i).append(". #").append(photo.mediaId());
            if (Objects.equals(h.coverMediaId(),photo.mediaId())) text.append(" · 封面");
            if (!photo.caption().isBlank()) text.append(" · ").append(safe(photo.caption()));
        }
        return new Reply(text.toString(),ref(h));
    }
}
