package daoha.top.infrastructure.adapter.port;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson.serializer.SerializerFeature;
import daoha.top.domain.studioai.StudioAiModel;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class StudioAiWireTest {
    private static JSONObject encode(String protocol, List<Object> messages, List<Map<String,Object>> tools, Object choice) {
        Object body = StudioAiWire.payload(protocol, "qwen3", messages, tools, choice);
        return JSON.parseObject(JSON.toJSONString(body, SerializerFeature.DisableCircularReferenceDetect));
    }

    @Test void plainConnectionChecksSendNoToolsOrSiteContext() {
        for (String protocol : List.of("OPENAI", "ANTHROPIC", "OLLAMA")) {
            var body = encode(protocol, List.of(Map.of("role", "user", "content", "hello")), List.of(), "auto");
            assertEquals(Boolean.FALSE, body.get("stream"));
            assertFalse(body.containsKey("tools"));
            assertFalse(body.containsKey("tool_choice"));
            assertFalse(body.containsKey("system"));
            assertEquals(1, body.getJSONArray("messages").size());
        }
    }

    @Test void imageAndSystemMessagesKeepTheirContentAcrossProtocols() throws Exception {
        var bytes = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "png", bytes));
        String encoded = Base64.getEncoder().encodeToString(bytes.toByteArray());
        Object content = StudioAiModelClient.userContent("图片", List.of(new StudioAiModel.Image("image/png", bytes.toByteArray())));
        List<Object> messages = List.of(Map.of("role", "system", "content", "规则"),
                Map.of("role", "user", "content", content));

        var open = encode("OPENAI", messages, List.of(), "auto").getJSONArray("messages");
        assertEquals("data:image/png;base64," + encoded, open.getJSONObject(1).getJSONArray("content")
                .getJSONObject(1).getJSONObject("image_url").getString("url"));

        var claude = encode("ANTHROPIC", messages, List.of(), "auto");
        assertEquals("规则", claude.getString("system"));
        var blocks = claude.getJSONArray("messages").getJSONObject(0).getJSONArray("content");
        assertEquals("图片", blocks.getJSONObject(0).getString("text"));
        assertEquals(Map.of("type","base64","media_type","image/png","data",encoded),
                blocks.getJSONObject(1).getJSONObject("source"));

        var ollama = encode("OLLAMA", messages, List.of(), "auto").getJSONArray("messages").getJSONObject(1);
        assertEquals("图片", ollama.getString("content"));
        assertEquals(encoded, ollama.getJSONArray("images").getString(0));
    }

    // https://platform.claude.com/docs/en/api/messages/create
    @Test void anthropicToolUseRoundTripsAsUserToolResult() {
        var reply = StudioAiWire.message("ANTHROPIC", JSON.parseObject("""
                {"stop_reason":"tool_use","content":[{"type":"tool_use","id":"toolu_01D7FLrfh4GYq7yT1ULFeyMV",
                  "name":"get_stock_price","input":{"ticker":"^GSPC"}}]}
                """));
        var call = reply.getJSONArray("tool_calls").getJSONObject(0);
        assertEquals("^GSPC", JSON.parseObject(call.getJSONObject("function").getString("arguments")).getString("ticker"));
        var tool = StudioAiModelClient.function("get_stock_price", "股价",
                Map.of("ticker", Map.of("type", "string")), List.of("ticker"));
        var body = encode("ANTHROPIC", List.of(Map.of("role","user","content","S&P 500"), reply,
                        Map.of("role","tool","tool_call_id",call.get("id"),"content","259.75 USD")),
                List.of(tool), Map.of("type","function","function",Map.of("name","get_stock_price")));
        assertEquals("object", body.getJSONArray("tools").getJSONObject(0).getJSONObject("input_schema").getString("type"));
        assertEquals(Map.of("type","tool","name","get_stock_price"), body.getJSONObject("tool_choice"));
        var messages = body.getJSONArray("messages");
        assertEquals("^GSPC", messages.getJSONObject(1).getJSONArray("content").getJSONObject(0)
                .getJSONObject("input").getString("ticker"));
        var result = messages.getJSONObject(2);
        assertEquals("user", result.getString("role"));
        assertEquals(call.get("id"), result.getJSONArray("content").getJSONObject(0).get("tool_use_id"));
    }

    // https://docs.ollama.com/capabilities/tool-calling
    @Test void ollamaFunctionIndexIsNotAStableCallId() {
        var document = JSON.parseObject("""
                {"done":true,"done_reason":"stop","message":{"role":"assistant","tool_calls":[
                  {"type":"function","function":{"index":0,"name":"get_temperature","arguments":{"city":"New York"}}}]}}
                """);
        var reply = StudioAiWire.message("OLLAMA", document);
        var call = reply.getJSONArray("tool_calls").getJSONObject(0);
        assertNotNull(call.get("id"));
        assertNotEquals(call.get("id"), StudioAiWire.message("OLLAMA", document)
                .getJSONArray("tool_calls").getJSONObject(0).get("id"));
        var messages = encode("OLLAMA", List.of(reply, Map.of("role","tool",
                "tool_call_id",call.get("id"),"content","22°C")), List.of(), "none").getJSONArray("messages");
        assertEquals("New York", messages.getJSONObject(0).getJSONArray("tool_calls").getJSONObject(0)
                .getJSONObject("function").getJSONObject("arguments").getString("city"));
        assertEquals("get_temperature", messages.getJSONObject(1).getString("tool_name"));
        assertEquals(call.get("id"), messages.getJSONObject(1).get("tool_call_id"));
    }

    @Test void incompleteOutputIsNeverExecutedOrEchoed() {
        var cut = JSON.parseObject("""
                {"choices":[{"finish_reason":"length"}],"stop_reason":"max_tokens","done":true,"done_reason":"length"}
                """);
        for (String protocol : List.of("OPENAI", "ANTHROPIC", "OLLAMA")) {
            var error = assertThrows(StudioAiModel.Unavailable.class, () -> StudioAiWire.message(protocol, cut));
            assertTrue(error.getMessage().contains("长度上限"));
            var malformed = JSON.parseObject("{\"error\":\"private detail\"}");
            var failure = assertThrows(StudioAiModel.Unavailable.class, () -> StudioAiWire.message(protocol, malformed));
            assertFalse(failure.getMessage().contains("private detail"));
        }
    }
}
