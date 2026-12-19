package daoha.top.domain.decision.model.valobj;

import daoha.top.types.exception.SiteException;
import java.util.List;

/** 一次发布的图片集合。顺序对应读者选图顺序，从 1 开始编号。 */
public record DecisionPhotos(List<byte[]> files) {
    public static final int MAX_COUNT = 4;
    public static final int MAX_BYTES = 8 * 1024 * 1024;
    public static final int MAX_TOTAL = 16 * 1024 * 1024;

    public DecisionPhotos {
        files = List.copyOf(files);
        checkSizes(files.stream().mapToLong(file -> file.length).toArray());
    }

    public static void checkSizes(long[] sizes) {
        if (sizes.length > MAX_COUNT) throw SiteException.invalid("每条决定最多添加 4 张图片");
        long total = 0;
        for (long size : sizes) {
            if (size <= 0 || size > MAX_BYTES) throw SiteException.invalid("图片不能为空，每张最多 8 MB");
            total += size;
        }
        if (total > MAX_TOTAL) throw SiteException.invalid("图片合计不能超过 16 MB");
    }
}
