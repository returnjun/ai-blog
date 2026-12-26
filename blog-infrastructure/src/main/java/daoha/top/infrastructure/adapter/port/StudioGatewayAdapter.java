package daoha.top.infrastructure.adapter.port;

import daoha.top.domain.studioai.*;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public final class StudioGatewayAdapter implements StudioGatewayPort {
    private final StudioGateway initial;

    public StudioGatewayAdapter(
            @Value("${personal-site.ai.endpoint:http://127.0.0.1:8899/v1/chat/completions}") String endpoint,
            @Value("${personal-site.ai.model:gpt-4o}") String model,
            @Value("${personal-site.ai.api-key:${PERSONAL_SITE_AI_API_KEY:}}") String apiKey) {
        initial = new StudioGateway(StudioGateway.endpointFor(endpoint, "OPENAI"), "OPENAI",
                apiKey.strip(), model, true, 0);
    }

    @Override public StudioGateway initial() { return initial; }
    @Override public StudioAiModel connect(StudioGateway gateway) { return new StudioAiModelClient(gateway); }
    @Override public StudioAgent agent(StudioGateway gateway) { return new StudioAgentClient(new StudioAiModelClient(gateway)); }

    @Override public void probe(StudioGateway gateway) {
        var message = new StudioAiModelClient(gateway).completion(gateway.defaultModel(),
                List.of(Map.of("role", "user", "content", "Reply only with OK.")), List.of(), "none",
                System.nanoTime() + Duration.ofSeconds(30).toNanos());
        if (!(message.get("content") instanceof String text) || text.isBlank())
            throw new StudioAiModel.Unavailable("已连接，但模型没有返回文本回复");
    }
}
