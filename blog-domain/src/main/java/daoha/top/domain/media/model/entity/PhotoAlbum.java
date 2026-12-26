package daoha.top.domain.media.model.entity;

import daoha.top.types.exception.SiteException;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** 相册成员、顺序、封面和公开授权在同一个版本内维护。 */
public record PhotoAlbum(Header header, List<Photo> photos) {
    public record Header(long id, String title, String description, String visibility, Long coverMediaId,
                         int photoCount, Instant updatedAt, long version) {}
    public record Photo(long mediaId, String caption) {}

    public record Edit(String title, String description, String visibility, Long coverMediaId, List<Photo> photos,
                       Long version, List<Long> publishPhotoIds) {
        public Edit {
            title = clean(title, 80, "相册名称");
            if (title.isEmpty()) throw SiteException.invalid("请填写相册名称");
            description = clean(description, 500, "相册简介");
            if (!"PUBLIC".equals(visibility) && !"PRIVATE".equals(visibility))
                throw SiteException.invalid("请选择相册可见性");
            if (photos == null || photos.size() > 300) throw SiteException.invalid("请提供照片列表，每个相册最多 300 张");
            var ids = new HashSet<Long>();
            photos = photos.stream().map(photo -> {
                if (photo == null || photo.mediaId <= 0 || !ids.add(photo.mediaId))
                    throw SiteException.invalid("照片编号无效或重复");
                return new Photo(photo.mediaId, clean(photo.caption, 200, "照片说明"));
            }).toList();
            if (coverMediaId == null && !photos.isEmpty()) coverMediaId = photos.get(0).mediaId;
            if (coverMediaId != null && !ids.contains(coverMediaId))
                throw SiteException.invalid("请从当前相册中选择封面");
            if (publishPhotoIds == null) publishPhotoIds = List.of();
            if (!ids.containsAll(publishPhotoIds) || new HashSet<>(publishPhotoIds).size() != publishPhotoIds.size())
                throw SiteException.invalid("公开确认清单有误，请重新核对照片");
            publishPhotoIds = List.copyOf(publishPhotoIds);
        }

        private static String clean(String value, int max, String field) {
            String text = value == null ? "" : value.strip();
            if (text.codePointCount(0, text.length()) > max || text.indexOf(0) >= 0)
                throw SiteException.invalid(field + "无效，最多 " + max + " 字");
            return text;
        }

        /** 仅新增公开的成员需要逐张授权。旧的授权不得用于不同相册或重新发布。 */
        public Set<Long> validate(PhotoAlbum previous) {
            var ids = new TreeSet<Long>();
            for (var photo : photos) ids.add(photo.mediaId);
            var pending = new HashSet<Long>();
            if ("PUBLIC".equals(visibility)) {
                pending.addAll(ids);
                if (previous != null && "PUBLIC".equals(previous.header.visibility))
                    for (var photo : previous.photos) pending.remove(photo.mediaId);
            }
            if (!pending.equals(new HashSet<>(publishPhotoIds)))
                throw SiteException.invalid("请核对并确认本次通过相册向访客公开的照片");
            return ids;
        }
    }
}
