package daoha.top.domain.studioai;

import com.alibaba.fastjson.JSON;
import daoha.top.domain.content.model.entity.ArticleSeries;
import daoha.top.domain.content.service.ArticleSeriesService;
import daoha.top.types.exception.SiteException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;

/** 按写作台的顺序分页，只将当前页目录交给模型。查看目录不算读过正文。 */
@Service
public class StudioAiSeriesReader {
    static final int PAGE_SIZE = 12;
    private final ArticleSeriesService series;

    public StudioAiSeriesReader(ArticleSeriesService series) {
        this.series = series;
    }

    public String list(long owner, String query, int page) {
        if (query == null || query.length() > 200) throw SiteException.invalid("请检查专栏检索词");
        String keyword = query.strip().toLowerCase(Locale.ROOT);
        var matches = series.owned(owner).stream()
                .filter(item -> item.name().toLowerCase(Locale.ROOT).contains(keyword)).toList();
        return JSON.toJSONString(page(matches, page, (item, position) ->
                Map.of("seriesId", item.id(), "name", item.name())));
    }

    public String read(long owner, long seriesId, int page) {
        var detail = series.detail(owner, seriesId);
        var result = page(detail.articles(), page, StudioAiSeriesReader::entry);
        result.put("seriesId", detail.id());
        result.put("name", detail.name());
        result.put("version", detail.version());
        return JSON.toJSONString(result);
    }

    private static Map<String, Object> entry(ArticleSeries.Entry article, int position) {
        boolean inTrash = article.deletedAt() != null;
        var item = new LinkedHashMap<String, Object>();
        item.put("position", position);
        item.put("articleId", article.id());
        item.put("title", article.title());
        item.put("articleType", article.articleType());
        item.put("status", article.status());
        item.put("visibility", article.visibility());
        item.put("inTrash", inTrash);
        if (article.scheduledAt() != null) item.put("scheduledAt", article.scheduledAt().toString());
        item.put("publiclyListed", !inTrash && "PUBLISHED".equals(article.status())
                && "PUBLIC".equals(article.visibility()) && !"PAGE".equals(article.articleType()));
        return item;
    }

    private static <T> Map<String, Object> page(List<T> all, int page,
                                               BiFunction<T, Integer, Map<String, Object>> project) {
        if (page < 1) throw SiteException.invalid("页码从 1 开始");
        long offset = (page - 1L) * PAGE_SIZE;
        int end = (int) Math.min(offset + PAGE_SIZE, all.size());
        var items = new ArrayList<Map<String, Object>>();
        for (int i = (int) Math.min(offset, end); i < end; i++) items.add(project.apply(all.get(i), i + 1));
        var result = new LinkedHashMap<String, Object>();
        result.put("page", page);
        result.put("total", all.size());
        result.put("items", items);
        result.put("hasMore", end < all.size());
        if (end < all.size()) result.put("nextPage", page + 1);
        return result;
    }
}
