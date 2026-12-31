package daoha.top.domain.studioai;

import daoha.top.domain.media.model.entity.PhotoAlbum;
import daoha.top.domain.media.model.entity.PhotoAlbum.Photo;
import daoha.top.domain.media.service.PhotoAlbumService;
import daoha.top.domain.studioai.StudioAgent.*;
import daoha.top.domain.studioai.StudioAiStore.Work;
import daoha.top.types.exception.SiteException;
import java.util.*;
import java.util.regex.Pattern;

/** 模型只提出候选值。实际相册、照片和目标位置须与站主的本轮原话及有版本的相册快照一致。 */
final class AlbumReferences {
    private static final String ALBUM="(?:相册|相簿|相冊|影集|album)";
    private static final String DIGITS="[零一二三四五六七八九十两0-9]+";
    private static final Pattern QUOTED=Pattern.compile("《[^》]*》|“[^”]*”|「[^」]*」|『[^』]*』|\"[^\"]*\"");
    private static final Pattern ALBUM_ID=Pattern.compile("(?i)"+ALBUM+"\\s*(?:编号|ID)?\\s*#\\s*([1-9]\\d*)");
    private static final Pattern ALBUM_TITLE=Pattern.compile("(?i)"+ALBUM+"\\s*("+QUOTED+")|("+QUOTED+")\\s*"+ALBUM);
    private static final Pattern NEGATED=Pattern.compile(
            "不要|不想|不用|不能|不可|不准|先不|不(?:改|删|移|加|建|操作)|别(?:再|帮我|给我)?(?:创|新|建|改|删|移|调|排|加|放|转|动|把|将|公开|设|换)|禁止|取消|能否|是否|如果|假如|假设|如何|怎么|举例|示例|只[是要]?(?:看|想问|建议)|吗[。！!\\s]*$|[?？]");
    private static final Pattern PHOTO=Pattern.compile("#\\s*[1-9]\\d*|第\\s*"+DIGITS+"\\s*张|最后一张");
    private static final Pattern POSITION=Pattern.compile("第\\s*("+DIGITS+")\\s*(?:张|位|个|名)?");
    private static final Pattern DESTINATION=Pattern.compile("(?:到|至|为|在|排|放)\\s*(?:第\\s*("+DIGITS+")|最后一?)\\s*(?:张|位|个|名)?");
    private final Work work;
    private final String plain;
    private final String photoText;
    private final AlbumRef prior;

    AlbumReferences(Work work,State previous) {
        this.work=work;
        this.prior=previous.album()==null?null:previous.album().current();
        plain=QUOTED.matcher(work.text()).replaceAll(" ");
        photoText=ALBUM_ID.matcher(plain).replaceAll(" ");
    }

    boolean mentions(String pattern) {
        return Pattern.compile(pattern,Pattern.CASE_INSENSITIVE).matcher(plain).find();
    }

    boolean requestsPhotos(List<Long> images) {
        return PHOTO.matcher(photoText).find() || !images.isEmpty() && mentions("附图|上传|附上|照片|图片");
    }

    void authorize(AlbumIntent call) {
        String verb=switch(call.operation()) {
            case "create_album" -> "新建|创建|建(?:一个|一套|一本|个|相册)|新增|开设|开个|create";
            case "update_album" -> "改|重命名|更名|更新|设|换|调整|清空|加上|填写|补充|公开|私密|隐藏|edit|update|rename";
            case "delete_album" -> "删|解散|delete";
            case "add_album_photos" -> "加|收录|放[到进在入]|传[到入]|插入|add";
            case "remove_album_photos" -> "移出|移除|去掉|删|拿出|remove";
            case "reorder_album_photos" -> "重排|排序|顺序|按|排列|次序|调整|order";
            case "move_album_photo" -> "移|调|挪|放|排|提前|往|置顶|置底|move";
            case "set_album_cover" -> "封面|cover";
            case "set_photo_caption" -> "说明|描述|图注|配文|文字|备注|注释|caption";
            default -> throw SiteException.invalid("无法识别相册操作");
        };
        if (call.evidence().isBlank() || !work.text().contains(call.evidence()) ||
                !AlbumIntent.mentions(plain) && (prior==null || mentions("文章|专栏|友链|作品|博客|草稿|页面")) ||
                NEGATED.matcher(plain).find() || !mentions(verb))
            throw SiteException.invalid("请明确说明本次要执行的相册操作");
        if ("set_album_cover".equals(call.operation()) && !mentions("把|将|改|设|换|用|作为|选|当|做|set") ||
                "set_photo_caption".equals(call.operation()) && !mentions("把|将|改|设|换|加|写|清空|清除|删|去掉|填|set"))
            throw SiteException.invalid("请说明要设置的封面或照片说明");
        if (("remove_album_photos".equals(call.operation()) || "delete_album".equals(call.operation())) &&
                mentions("说明|简介|描述|图注|配文|备注|注释|封面|caption|cover"))
            throw SiteException.invalid("请分别说明要清除的文字或要移除的照片");
        Set<String> allowed=switch(call.operation()) {
            case "create_album" -> Set.of("title","description","visibility","photos");
            case "update_album" -> Set.of("title","description","visibility");
            case "delete_album" -> Set.of();
            case "set_album_cover" -> Set.of("photo");
            case "move_album_photo" -> Set.of("photo","position");
            case "set_photo_caption" -> Set.of("photo","caption");
            default -> Set.of("photos");
        };
        if (!allowed.containsAll(call.fields().keySet())) throw SiteException.invalid("本次相册操作包含不支持的字段");
    }

    private boolean literal(String value) {
        return !value.isBlank() && (plain.contains(value) || QUOTED.matcher(work.text()).results()
                .anyMatch(m -> unquote(m.group()).equals(value)));
    }
    private static String unquote(String s) { return s.substring(1,s.length()-1); }
    private static String token(Object value) {
        if (value instanceof String text) return text.strip();
        throw SiteException.invalid("请提供完整的相册或照片信息");
    }

    String supplied(Map<String,Object> fields,String field,String fallback) {
        if (!fields.containsKey(field)) return fallback;
        String value=token(fields.get(field));
        if (field.equals("title") && !value.equals(fallback)) {
            var expected=Pattern.compile("(?:改名|更名|换名|重命名|名称|标题|取名|名字|改叫|叫做|叫|命名)\\s*(?:改|设|换)?[成为叫作]?\\s*("+QUOTED+")")
                    .matcher(work.text());
            if (expected.find() && !unquote(expected.group(1)).equals(value))
                throw SiteException.invalid("请核对相册新名称");
        }
        if (literal(value) || value.isEmpty() && !"title".equals(field) && mentions("清空|清除|删掉|删除|去掉"))
            return value;
        if (value.equals(fallback)) return fallback;
        throw SiteException.invalid("请给出要设置的完整名称、简介或照片说明");
    }

    String visibility(Map<String,Object> fields,String fallback) {
        String visibility=token(fields.getOrDefault("visibility",fallback));
        if (visibility.equals(fallback)) {
            if ("PRIVATE".equals(fallback) && mentions("(?<!不)公开|public") && !mentions("私密|隐藏") ||
                    "PUBLIC".equals(fallback) && mentions("私密|不公开|私有|隐藏|private"))
                throw SiteException.invalid("请核对要设置的相册可见性");
            return fallback;
        }
        if ("PUBLIC".equals(visibility) && mentions("公开|发布|public") && !mentions("不公开|私密|隐藏")) return visibility;
        if ("PRIVATE".equals(visibility) && mentions("私密|不公开|自己可见|隐藏|私有|private")) return visibility;
        throw SiteException.invalid("请说明相册应设为公开还是私密");
    }

    PhotoAlbum resolve(PhotoAlbumService albums,String target,boolean writing) {
        var ids=ALBUM_ID.matcher(plain).results().map(m -> m.group(1)).toList();
        var names=ALBUM_TITLE.matcher(work.text()).results().map(m -> unquote(m.group(1)==null?m.group(2):m.group(1))).toList();
        if (ids.stream().distinct().count()>1 || names.stream().distinct().count()>1)
            throw SiteException.invalid("请一次指定一个相册");
        boolean last=prior!=null && mentions("刚才|刚刚|这个|那个|当前|上个|该相|这本|那本|它");
        var all=albums.ownedList(work.owner());
        var possible=all.stream().filter(a -> {
            if (!ids.isEmpty()) return ids.contains(Long.toString(a.id())) && (names.isEmpty() || names.contains(a.title()));
            if (!names.isEmpty()) return names.contains(a.title());
            if (last) return a.id()==prior.id();
            return literal(a.title());
        }).toList();
        if (possible.isEmpty() && prior!=null && ids.isEmpty() && names.isEmpty() &&
                !AlbumIntent.mentions(plain) && "LAST".equals(target))
            possible=all.stream().filter(a -> a.id()==prior.id()).toList();
        if (possible.size()!=1) throw SiteException.invalid("请用相册 #编号 或完整名称指定一个相册，同名时请用编号");
        var h=possible.get(0);
        if (!target.equals(h.title()) && !target.equals("#"+h.id()) &&
                !(prior!=null && prior.id()==h.id() && ("LAST".equals(target) || last && plain.contains(target))))
            throw SiteException.invalid("请核对相册的完整名称或相册 #编号");
        var album=albums.owned(work.owner(),h.id());
        if (h.version()!=album.header().version() || writing && prior!=null && prior.id()==h.id() && h.version()!=prior.version())
            throw SiteException.conflict("相册已变化，请先查看最新相册");
        return album;
    }

    private static int number(String raw) {
        String s=raw.replace('两','二'), numerals="零一二三四五六七八九";
        if (s.matches("[1-9][0-9]{0,2}")) return Integer.parseInt(s);
        if (s.length()==1 && numerals.contains(s)) return numerals.indexOf(s);
        if (s.matches("[一二三四五六七八九]?十[一二三四五六七八九]?"))
            return 10*(s.startsWith("十")?1:numerals.indexOf(s.charAt(0)))+(s.endsWith("十")?0:numerals.indexOf(s.charAt(s.length()-1)));
        throw SiteException.invalid("请使用数字指定照片位置");
    }

    private static long id(String value,List<Photo> photos) {
        if (value.matches("#\\s*[1-9]\\d*")) {
            try { return Long.parseLong(value.substring(1).strip()); }
            catch (NumberFormatException e) { throw SiteException.invalid("照片编号过长"); }
        }
        var index=POSITION.matcher(value);
        int pos=index.matches()?number(index.group(1)):"最后一张".equals(value)?photos.size():0;
        if (pos<1 || pos>photos.size()) throw SiteException.invalid("请提供照片 #编号 或相册内的有效位置");
        return photos.get(pos-1).mediaId();
    }

    /** 去掉相册编号、引用内容以及移动目标位置，再逐项核对照片，禁止漏选、增选或替换。 */
    List<Long> photos(Object raw,List<Photo> members,boolean adding,boolean moving) {
        if (!(raw instanceof List<?> tokens) || tokens.isEmpty()) throw SiteException.invalid("请给出照片 #编号 或附上图片");
        String text=moving?DESTINATION.matcher(photoText).replaceAll(" "):photoText;
        List<Photo> available=adding?List.of():members;
        var requested=PHOTO.matcher(text).results().map(m -> id(m.group(),available)).toList();
        var selected=new ArrayList<Long>();
        var supplied=new ArrayList<Long>();
        boolean attached=false;
        for (Object item:tokens) {
            String ref=token(item);
            if ("ATTACHED".equals(ref)) {
                if (!adding || attached || work.images().isEmpty() || !mentions("附图|附件|上传|这些|这几|这张|图片|照片|配图|附上") ||
                        work.images().size()>1 && mentions("这张|其中一|一张|某张|只要|只加"))
                    throw SiteException.invalid("请明确是否加入本轮所附的全部图片");
                attached=true;
                selected.addAll(work.images());
            } else {
                long id=id(ref,available);
                selected.add(id);
                supplied.add(id);
            }
        }
        if (!requested.equals(supplied) || selected.size()!=new HashSet<>(selected).size() ||
                adding && !attached && !work.images().isEmpty() && mentions("附图|本轮图片|本轮照片|上传的"))
            throw SiteException.invalid("照片列表不完整或重复，请按目标顺序列出照片 #编号");
        return selected;
    }

    int destination(Object raw,int from,int size) {
        String value=raw instanceof Integer?raw.toString():token(raw);
        if ("UP".equals(value) && mentions("上移|往上|向上|前移|提前一")) return from-1;
        if ("DOWN".equals(value) && mentions("下移|往下|向下|后移|往后一")) return from+1;
        if (("END".equals(value) || Integer.toString(size).equals(value)) && (mentions("到末尾|置底|尾部|最底|最末") ||
                DESTINATION.matcher(plain).results().anyMatch(m -> m.group(1)==null))) return size-1;
        int to=number(value);
        if (to==1 && mentions("置顶|开头|最前|首位|排首")) return 0;
        if (DESTINATION.matcher(plain).results().anyMatch(m -> m.group(1)!=null && number(m.group(1))==to)) return to-1;
        throw SiteException.invalid("请明确移动方向或目标位置，例如移到第 2 位");
    }
}
