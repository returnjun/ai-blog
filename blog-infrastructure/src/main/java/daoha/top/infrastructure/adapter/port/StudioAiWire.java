package daoha.top.infrastructure.adapter.port;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import daoha.top.domain.studioai.StudioAiModel.Unavailable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.UUID;

import static daoha.top.infrastructure.adapter.port.StudioAiModelClient.invalidReply;
import static daoha.top.infrastructure.adapter.port.StudioAiModelClient.object;

/** 写作助手内部统一使用 Chat Completions 消息。仅在请求边界转换各协议的图片和工具调用。 */
final class StudioAiWire {
    private StudioAiWire() {}

    static Object payload(String protocol, String model, List<Object> messages,
                          List<Map<String,Object>> tools, Object choice) {
        var body = new LinkedHashMap<String,Object>();
        body.put("model", model);
        body.put("stream", false);
        switch (protocol) {
            case "OPENAI" -> {
                body.put("messages", messages);
                if (!tools.isEmpty()) {
                    body.put("tools", tools);
                    body.put("tool_choice", choice);
                }
            }
            case "ANTHROPIC" -> {
                body.put("max_tokens", 8192);
                var system = new StringJoiner("\n\n");
                body.put("messages", anthropicMessages(messages, system));
                if (system.length() > 0) body.put("system", system.toString());
                if (!tools.isEmpty()) {
                    body.put("tools", tools.stream().map(StudioAiWire::function).map(fn -> Map.of(
                            "name", fn.get("name"), "description", fn.get("description"),
                            "input_schema", fn.get("parameters"))).toList());
                    body.put("tool_choice", choice instanceof Map<?,?> named
                            ? Map.of("type", "tool", "name", function(named).get("name"))
                            : Map.of("type", "required".equals(choice) ? "any" : choice));
                }
            }
            case "OLLAMA" -> {
                body.put("messages", ollamaMessages(messages));
                // 原生 /api/chat 没有 tool_choice，只向模型提供本轮允许的工具。
                if (choice instanceof Map<?,?> named) {
                    Object name = function(named).get("name");
                    tools = tools.stream().filter(t -> name.equals(function(t).get("name"))).toList();
                }
                if (!tools.isEmpty() && !"none".equals(choice)) body.put("tools", tools);
            }
            default -> throw new Unavailable("不支持当前模型协议");
        }
        return body;
    }

    private static Map<?,?> function(Map<?,?> item) {
        if (item.get("function") instanceof Map<?,?> fn) return fn;
        throw invalidReply();
    }

    private record Image(String mime, String data) {
        static Image from(Map<?,?> part) {
            if (!(part.get("image_url") instanceof Map<?,?> image)
                    || !(image.get("url") instanceof String url) || !url.startsWith("data:image/"))
                throw invalidReply();
            int separator = url.indexOf(";base64,");
            if (separator < 0) throw invalidReply();
            return new Image(url.substring(5, separator), url.substring(separator + 8));
        }
    }

    private static List<Object> anthropicMessages(List<Object> messages, StringJoiner system) {
        var result = new ArrayList<>();
        List<Object> results = null;
        for (Object item : messages) {
            var msg = (Map<?,?>) item;
            Object role = msg.get("role"), content = msg.get("content");
            if ("system".equals(role)) {
                system.add((String) content);
                continue;
            }
            // 同一轮并行调用的结果必须一起放在紧随 assistant 的 user 消息中。
            if ("tool".equals(role)) {
                if (results == null) {
                    results = new ArrayList<>();
                    result.add(Map.of("role", "user", "content", results));
                }
                results.add(Map.of("type", "tool_result", "tool_use_id", msg.get("tool_call_id"), "content", content));
                continue;
            }
            results = null;
            var blocks = new ArrayList<>();
            if (content instanceof String text && !text.isBlank()) blocks.add(Map.of("type", "text", "text", text));
            if (content instanceof List<?> parts) {
                for (Object raw : parts) {
                    var part = (Map<?,?>) raw;
                    if ("text".equals(part.get("type"))) {
                        if (!((String) part.get("text")).isBlank()) blocks.add(part);
                    } else {
                        var image = Image.from(part);
                        blocks.add(Map.of("type", "image", "source", Map.of(
                                "type", "base64", "media_type", image.mime(), "data", image.data())));
                    }
                }
            }
            if (msg.get("tool_calls") instanceof List<?> calls) {
                for (Object raw : calls) {
                    var call = (Map<?,?>) raw;
                    var fn = function(call);
                    blocks.add(Map.of("type", "tool_use", "id", call.get("id"), "name", fn.get("name"),
                            "input", object((String) fn.get("arguments"))));
                }
            }
            result.add(Map.of("role", role, "content", blocks));
        }
        return result;
    }

    private static List<Object> ollamaMessages(List<Object> messages) {
        var result = new ArrayList<>();
        var names = new HashMap<Object,Object>();
        for (Object item : messages) {
            var msg = (Map<?,?>) item;
            var out = new LinkedHashMap<String,Object>();
            out.put("role", msg.get("role"));
            out.put("content", msg.get("content") instanceof String text ? text : "");
            if (msg.get("reasoning_content") instanceof String reasoning) out.put("thinking", reasoning);
            if (msg.get("content") instanceof List<?> parts) {
                var images = new ArrayList<String>();
                var text = new StringJoiner("\n");
                for (Object raw : parts) {
                    var part = (Map<?,?>) raw;
                    if ("text".equals(part.get("type"))) text.add((String) part.get("text"));
                    else images.add(Image.from(part).data());
                }
                out.put("content", text.toString());
                if (!images.isEmpty()) out.put("images", images);
            }
            if (msg.get("tool_calls") instanceof List<?> calls) {
                var nativeCalls = new ArrayList<>();
                for (Object raw : calls) {
                    var call = (Map<?,?>) raw;
                    var fn = function(call);
                    names.put(call.get("id"), fn.get("name"));
                    nativeCalls.add(Map.of("id", call.get("id"), "function", Map.of(
                            "index", nativeCalls.size(), "name", fn.get("name"),
                            "arguments", object((String) fn.get("arguments")))));
                }
                out.put("tool_calls", nativeCalls);
            }
            if ("tool".equals(msg.get("role"))) {
                Object id = msg.get("tool_call_id");
                if (!names.containsKey(id)) throw invalidReply();
                out.put("tool_name", names.remove(id));
                out.put("tool_call_id", id);
            }
            result.add(out);
        }
        return result;
    }

    static JSONObject message(String protocol, JSONObject response) {
        try {
            if (response.get("error") != null) throw invalidReply();
            return switch (protocol) {
                case "OPENAI" -> {
                    var first = response.getJSONArray("choices").getJSONObject(0);
                    String reason = first.getString("finish_reason");
                    if ("length".equals(reason)) throw tooLong();
                    if (!"stop".equals(reason) && !"tool_calls".equals(reason)) throw invalidReply();
                    var msg = first.getJSONObject("message");
                    if (msg == null) throw invalidReply();
                    yield msg;
                }
                case "ANTHROPIC" -> anthropicReply(response);
                case "OLLAMA" -> ollamaReply(response);
                default -> throw new Unavailable("不支持当前模型协议");
            };
        } catch (Unavailable expected) {
            throw expected;
        } catch (RuntimeException malformed) {
            throw invalidReply();
        }
    }

    private static JSONObject anthropicReply(JSONObject response) {
        String reason = response.getString("stop_reason");
        if ("max_tokens".equals(reason) || "model_context_window_exceeded".equals(reason)) throw tooLong();
        boolean usingTools = "tool_use".equals(reason);
        if (!usingTools && !"end_turn".equals(reason) && !"stop_sequence".equals(reason)) throw invalidReply();
        var text = new StringJoiner("\n");
        var calls = new ArrayList<>();
        for (Object raw : response.getJSONArray("content")) {
            var block = (Map<?,?>) raw;
            if ("text".equals(block.get("type"))) text.add((String) block.get("text"));
            if ("tool_use".equals(block.get("type")))
                calls.add(toolCall(block.get("id"), block.get("name"), block.get("input")));
        }
        if (usingTools != !calls.isEmpty()) throw invalidReply();
        return assistant(text.toString(), calls);
    }

    private static JSONObject ollamaReply(JSONObject response) {
        if (!Boolean.TRUE.equals(response.get("done"))) throw invalidReply();
        String reason = response.getString("done_reason");
        if ("length".equals(reason)) throw tooLong();
        if (reason != null && !"stop".equals(reason) && !"tool_calls".equals(reason)) throw invalidReply();
        var msg = response.getJSONObject("message");
        var calls = new ArrayList<>();
        if (msg.get("tool_calls") != null) {
            for (Object raw : msg.getJSONArray("tool_calls")) {
                var call = (Map<?,?>) raw;
                var fn = function(call);
                Object id = call.get("id");
                // 有些版本只有从零开始的 index，跨轮会重复。生成的 id 随上下文和结果一并回传。
                if (id == null || "".equals(id)) id = "call_" + UUID.randomUUID();
                calls.add(toolCall(id, fn.get("name"), fn.get("arguments")));
            }
        }
        var reply = assistant((String) msg.get("content"), calls);
        if (msg.get("thinking") instanceof String reasoning) reply.put("reasoning_content", reasoning);
        return reply;
    }

    private static Object toolCall(Object id, Object name, Object arguments) {
        if (!(id instanceof String key) || key.isBlank() || !(name instanceof String fn) || fn.isBlank()
                || !(arguments instanceof Map<?,?>)) throw invalidReply();
        return Map.of("id", id, "type", "function", "function", Map.of(
                "name", name, "arguments", JSON.toJSONString(arguments)));
    }

    private static JSONObject assistant(String text, List<Object> calls) {
        if (calls.isEmpty() && (text == null || text.isBlank())) throw invalidReply();
        var result = new JSONObject();
        result.put("role", "assistant");
        result.put("content", text == null ? "" : text);
        if (!calls.isEmpty()) result.put("tool_calls", calls);
        return result;
    }

    private static Unavailable tooLong() {
        return new Unavailable("模型回复达到长度上限，请缩短输入或稿件要求后再发");
    }
}
