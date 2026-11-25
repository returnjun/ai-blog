package daoha.top.trigger.http;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** 页面深链接复用公开阅读页，API 仍由各业务 Controller 处理。 */
@Configuration
public class SitePageRoutes implements WebMvcConfigurer {
    @Override
    public void addViewControllers(ViewControllerRegistry routes) {
        for (String path : new String[]{"/articles", "/articles/{slug}", "/projects", "/projects/{slug}",
                "/tools", "/catalog/tools/{slug}", "/about"}) {
            routes.addViewController(path).setViewName("forward:/index.html");
        }
        routes.addRedirectViewController("/admin", "/admin/index.html");
        routes.addRedirectViewController("/admin/", "/admin/index.html");
    }
}
