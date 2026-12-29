package daoha.top.trigger.http;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import daoha.top.domain.identity.service.IdentityAccessException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** 有界短期计数。每种身份操作分别按请求来源和账号标识限流。 */
@Component
public class IdentityLimits {
    private final ObjectProvider<HttpServletRequest> requests;
    // 计数变化不会刷新缓存写入时间，窗口从首次尝试起固定为十分钟。
    private final LoadingCache<String, AtomicInteger> attempts = CacheBuilder.newBuilder().maximumSize(20_000)
            .expireAfterWrite(10, TimeUnit.MINUTES).build(CacheLoader.from(key -> new AtomicInteger()));

    public IdentityLimits(ObjectProvider<HttpServletRequest> requests) { this.requests = requests; }

    public void check(String action, String subject, int perSubject, int perAddress) {
        // 先按来源限流，避免单一来源轮换账号消耗全部缓存。
        count(action + ":source:" + requests.getObject().getRemoteAddr(), perAddress);
        String key = subject == null ? "" : subject.strip().toLowerCase(Locale.ROOT);
        if (key.length() <= 254) count(action + ":subject:" + key, perSubject);
    }

    private void count(String key, int maximum) {
        AtomicInteger window = attempts.getUnchecked(key);
        if (window.updateAndGet(count -> Math.min(count + 1, maximum + 1)) > maximum) {
            throw new IdentityAccessException(IdentityAccessException.Reason.TOO_MANY, "尝试过于频繁，请稍后再试");
        }
    }
}
