package daoha.top.test.http;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 独立前端负责页面路由，后端对旧页面和静态资源返回 404。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BackendRoutesHttpIT {
    @LocalServerPort
    private int port;

    @Test
    void oldPagesAndAssetsAreUnavailableOnBackendPort() throws Exception {
        var client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
        for (String path : List.of("/", "/index.html", "/admin", "/admin/", "/articles/reading-note",
                "/projects", "/tools", "/about", "/site.css", "/admin/admin.js", "/vendor/markdown-it/markdown-it.mjs")) {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build();
            var response = client.send(request, HttpResponse.BodyHandlers.discarding());
            assertEquals(404, response.statusCode(), path);
        }
    }
}
