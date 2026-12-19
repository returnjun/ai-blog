package daoha.top.infrastructure.adapter.port;

import com.fasterxml.jackson.databind.ObjectMapper;
import daoha.top.domain.studioai.StudioAiModel;
import daoha.top.domain.studioai.StudioWebSearch;
import daoha.top.types.exception.SiteException;
import java.io.ByteArrayInputStream;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;

/** Fixed public search endpoints. Never follow links returned by the index or send gateway credentials. */
@Component
public class StudioWebSearchClient implements StudioWebSearch {
    private final ObjectMapper json;
    private final HttpClient client;
    public StudioWebSearchClient(ObjectMapper json,@Value("${personal-site.ai.search-proxy:}") String proxy) {
        this.json=json;
        var builder=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER);
        if (!proxy.isBlank()) {
            URI uri=URI.create(proxy);
            if (!"http".equals(uri.getScheme()) || uri.getHost()==null || uri.getPort()<1)
                throw new IllegalArgumentException("请填写有效的 HTTP 搜索代理");
            builder.proxy(ProxySelector.of(new InetSocketAddress(uri.getHost(),uri.getPort())));
        }
        client=builder.build();
    }

    @Override public List<Hit> search(String keyword,boolean pictures) {
        if (keyword==null || keyword.isBlank() || keyword.length()>100 || keyword.chars().anyMatch(Character::isISOControl))
            throw SiteException.invalid("请输入不超过 100 个字符的搜索词");
        String query=URLEncoder.encode(keyword.strip(),StandardCharsets.UTF_8);
        try {
            if (pictures) return wiki(query,true);
            try {
                var items=web(query);
                if (!items.isEmpty()) return items;
            } catch (InterruptedException e) { throw e; }
            catch (Exception failed) { /* Use the fixed encyclopedia index if RSS is unavailable. */ }
            return wiki(query,false);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new StudioAiModel.Unavailable("联网查询已中断");
        } catch (Exception e) {
            throw new StudioAiModel.Unavailable("暂时无法访问搜索来源，请稍后重试或检查搜索代理");
        }
    }

    private byte[] fetch(String url) throws Exception {
        var request=HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(9))
                .header("User-Agent","KasukabePost/1.0 (local writing desk; contact via GitHub returnjun)").GET().build();
        var response=client.send(request,info -> new StudioAiModelClient.BoundedBody());
        if (response.statusCode()!=200) throw new java.io.IOException("Search unavailable");
        return response.body();
    }

    private List<Hit> web(String query) throws Exception {
        byte[] data=fetch("https://www.bing.com/search?format=rss&q="+query);
        var factory=DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        var items=factory.newDocumentBuilder().parse(new ByteArrayInputStream(data)).getElementsByTagName("item");
        List<Hit> hits=new ArrayList<>();
        for (int i=0;i<items.getLength() && hits.size()<6;i++) {
            Element item=(Element)items.item(i);
            String url=value(item,"link");
            if (!url.matches("https?://[^\\s]+")) continue;
            hits.add(new Hit(value(item,"title"),url,clean(value(item,"description"))));
        }
        return hits;
    }
    private String value(Element item,String name) {
        var n=item.getElementsByTagName(name).item(0);
        return n==null?"":n.getTextContent().strip();
    }
    private String clean(String s) {
        String plain=s.replaceAll("<[^>]{1,300}>"," ").strip();
        return plain.substring(0,Math.min(plain.length(),350));
    }

    private List<Hit> wiki(String query,boolean pictures) throws Exception {
        String root=pictures?"https://commons.wikimedia.org":"https://zh.wikipedia.org";
        String options=pictures?"&gsrnamespace=6&prop=info&inprop=url":"&gsrnamespace=0&prop=info%7Cextracts&inprop=url&exintro=1&explaintext=1&exchars=300&exlimit=6";
        var response=json.readTree(fetch(root+"/w/api.php?action=query&format=json&formatversion=2&generator=search&gsrlimit=6&gsrsearch="+query+options));
        if (response.has("error")) throw new java.io.IOException("Search unavailable");
        List<Hit> hits=new ArrayList<>();
        for (var page:response.path("query").path("pages")) {
            var url=page.path("fullurl").asText("");
            if (url.startsWith(root+"/")) hits.add(new Hit(page.path("title").asText(),url,
                    pictures?"Wikimedia Commons · 查看原图、作者及使用许可":clean(page.path("extract").asText())));
        }
        return hits;
    }
}
