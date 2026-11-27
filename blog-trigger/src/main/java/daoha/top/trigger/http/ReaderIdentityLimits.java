package daoha.top.trigger.http;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import daoha.top.domain.identity.service.ReaderAccessException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** 单体应用使用有界短期计数，分别限制每个来源和每个邮箱的注册、登录与找回操作。 */
@Component
public class ReaderIdentityLimits {
    private final ObjectProvider<HttpServletRequest> requests;
    // 计数变化不会刷新缓存写入时间，窗口从首次尝试起固定为十分钟。
    private final LoadingCache<String, AtomicInteger> attempts = CacheBuilder.newBuilder().maximumSize(20_000)
            .expireAfterWrite(10, TimeUnit.MINUTES).build(CacheLoader.from(key -> new AtomicInteger()));

    public ReaderIdentityLimits(ObjectProvider<HttpServletRequest> requests) { this.requests = requests; }

    public void check(String action, String email, int perEmail, int perAddress) {
        // 先按来源限流，避免单一来源轮换邮箱消耗全部缓存。未信任代理时使用真实连接地址。
        count(action + ":source:" + requests.getObject().getRemoteAddr(), perAddress);
        String key = email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
        if (key.length() <= 254) count(action + ":email:" + key, perEmail);
    }

    private void count(String key, int maximum) {
        AtomicInteger window = attempts.getUnchecked(key);
        if (window.updateAndGet(count -> Math.min(count + 1, maximum + 1)) > maximum) {
            throw new ReaderAccessException(ReaderAccessException.Reason.TOO_MANY, "尝试过于频繁，请稍后再试");
        }
    }
}
