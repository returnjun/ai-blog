package daoha.top.domain.studioai;

import daoha.top.types.exception.SiteException;
import java.net.URI;
import java.util.Locale;

/** The secret stays inside the application. Only a redacted view may cross the HTTP boundary. */
public record StudioGateway(String endpoint, String protocol, String apiKey, String defaultModel,
                            boolean followLast, long version) {
    @Override public String toString() {
        return "StudioGateway[protocol=" + protocol + ", version=" + version + "]";
    }

    public static String endpointFor(String address, String protocol) {
        String suffix = switch (protocol == null ? "" : protocol) {
            case "OPENAI" -> "/chat/completions";
            case "ANTHROPIC" -> "/messages";
            case "OLLAMA" -> "/chat";
            default -> throw SiteException.invalid("请选择支持的模型协议");
        };
        if (address == null || address.isBlank() || address.length() > 2048) throw invalidAddress();
        URI uri;
        try {
            uri = URI.create(address.strip());
        } catch (IllegalArgumentException ex) {
            throw invalidAddress();
        }
        if (uri.getHost() == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || uri.getPort() == 0 || uri.getPort() > 65535 || uri.getRawAuthority().endsWith(":")
                || uri.getRawAuthority().contains("%") || uri.getRawPath().contains("%")
                || uri.getPath().contains("//") || uri.getPath().matches("(?s).*/\\.{1,2}(?:/.*)?"))
            throw invalidAddress();
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if (host.startsWith("169.254.") || host.equals("0.0.0.0") || host.equals("[::]") ||
                host.matches("\\[fe[89ab].*") || host.startsWith("[::ffff:") || host.equals("metadata.google.internal"))
            throw invalidAddress();
        boolean local = host.equals("localhost") || host.equals("[::1]") || host.equals("[0:0:0:0:0:0:0:1]")
                || host.matches("(?:127|10|192\\.168|172\\.(?:1[6-9]|2[0-9]|3[01]))\\.[0-9.]+");
        if (!"https".equalsIgnoreCase(uri.getScheme()) && !(local && "http".equalsIgnoreCase(uri.getScheme())))
            throw SiteException.invalid("请使用 HTTPS，本机和私网 IP 可使用 HTTP");
        String path = uri.getPath().replaceFirst("/$", "");
        String base = "OLLAMA".equals(protocol) ? "/api" : "/v1";
        if (!path.endsWith(suffix)) {
            if (path.endsWith("/chat/completions") || path.endsWith("/messages") || path.endsWith("/api/chat"))
                throw SiteException.invalid("请求地址与所选协议不匹配");
            if (path.isEmpty()) path = base;
            path += suffix;
        }
        String full = uri.getScheme().toLowerCase(Locale.ROOT) + "://" + uri.getRawAuthority().toLowerCase(Locale.ROOT) + path;
        if (full.length() > 2048) throw invalidAddress();
        return full;
    }

    private static SiteException invalidAddress() {
        return SiteException.invalid("请填写有效的模型接口地址，不含账号、密码、查询参数或锚点");
    }
}
