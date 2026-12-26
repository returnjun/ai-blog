package daoha.top.domain.studioai;

import daoha.top.types.exception.SiteException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Service;

@Service
public class StudioGatewayService {
    public record Change(String endpoint, String protocol, String apiKey, boolean clearApiKey, String defaultModel,
                         Boolean followLast, Long version) {
        @Override public String toString() { return "StudioGatewayChange[redacted]"; }
    }
    public record Probe(String model, long latencyMs) {}
    private final StudioGatewayStore store;
    private final StudioGatewayPort port;

    public StudioGatewayService(StudioGatewayStore store, StudioGatewayPort port) {
        this.store = store;
        this.port = port;
    }

    public StudioGateway current(long owner) { return store.find(owner).orElseGet(port::initial); }
    void assertCurrent(long owner, long version) { store.assertCurrent(owner, version); }
    StudioAiModel connect(StudioGateway gateway) { return port.connect(gateway); }
    StudioAgent agent(StudioGateway gateway) { return port.agent(gateway); }

    public List<String> models(long owner, Change input) {
        return connect(next(candidate(owner, input, false))).catalog().models();
    }

    public Probe test(long owner, Change input) {
        var gateway = next(candidate(owner, input, true));
        long start = System.nanoTime();
        port.probe(gateway);
        return new Probe(gateway.defaultModel(), TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
    }

    public StudioGateway save(long owner, Change input) {
        var value = candidate(owner, input, true);
        store.save(owner, value);
        return next(value);
    }

    private static StudioGateway next(StudioGateway value) {
        return new StudioGateway(value.endpoint(), value.protocol(), value.apiKey(), value.defaultModel(),
                value.followLast(), value.version() + 1);
    }

    private StudioGateway candidate(long owner, Change input, boolean requireModel) {
        var active = current(owner);
        if (input.version() == null || active.version() != input.version())
            throw SiteException.conflict("模型连接设置已更新，请刷新后重试");
        String address = StudioGateway.endpointFor(input.endpoint(), input.protocol());
        String key = input.apiKey() == null ? "" : input.apiKey().strip();
        if (key.length() > 4096 || key.chars().anyMatch(c -> c < 33 || c > 126))
            throw SiteException.invalid("API Key 格式不正确，请检查空格或换行");
        if (input.clearApiKey() && !key.isEmpty()) throw SiteException.invalid("请取消无密钥选项或清空 API Key");
        if (!input.clearApiKey() && key.isEmpty()) {
            if (!address.equals(active.endpoint()) || !input.protocol().equals(active.protocol()))
                throw SiteException.invalid("更换地址或协议后，请重新输入 API Key 或明确选择无密钥");
            if (active.version() == 0 && active.apiKey().isEmpty())
                throw SiteException.invalid("请填写 API Key 或明确选择无密钥");
            key = active.apiKey();
        }
        String model = input.defaultModel() == null ? "" : input.defaultModel().strip();
        if (requireModel && !StudioAiModel.validId(model)) throw SiteException.invalid("请填写有效的默认模型");
        if (!key.isEmpty() && (model.equals(key) || key.length() >= 8 && (model.contains(key) || address.contains(key))))
            throw SiteException.invalid("请勿在地址或模型名称中填写密钥");
        return new StudioGateway(address, input.protocol(), key, model,
                input.followLast() == null ? active.followLast() : input.followLast(), active.version());
    }
}
