package com.alang.langagent.agent.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 联网搜索工具 —— 基于阿里云百炼（DashScope）的内置联网搜索能力。
 * <p>
 * 通过 DashScope Chat Completions API 的 enable_search 参数启用模型内置的联网搜索功能，
 * 模型会基于实时检索数据回复用户问题，并返回带引用来源的搜索结果。
 * <p>
 * API 文档：https://help.aliyun.com/zh/model-studio/web-search
 */
@Component
public class WebSearchTool {

    private static final String DASHSCOPE_API_URL = "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions";
    private static final String SEARCH_MODEL = "qwen-plus";
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Value("${spring.ai.dashscope.api-key:}")
    private String apiKey;

    /**
     * 联网搜索：通过阿里云百炼的内置联网搜索能力检索实时信息。
     * 当用户的问题涉及最新资讯、实时数据、互联网公开信息等知识库之外的内容时，调用此工具获取搜索结果。
     */
    @Tool(description = "联网搜索工具：通过阿里云百炼检索互联网上的实时信息。"
            + "当用户提出的问题涉及最新新闻、实时数据、互联网公开信息、知识库未覆盖的通用知识时，调用此工具获取搜索结果。"
            + "返回模型基于实时搜索生成的回答，包含引用来源。")
    public String webSearch(
            @ToolParam(description = "搜索关键词，基于用户问题提炼出的搜索词") String query) {

        if (apiKey == null || apiKey.isBlank()) {
            return "搜索服务未配置 API Key，无法执行联网搜索。";
        }

        if (query == null || query.isBlank()) {
            return "搜索关键词不能为空。";
        }

        try {
            // 构建请求体 JSON
            ObjectNode requestBody = OBJECT_MAPPER.createObjectNode();
            requestBody.put("model", SEARCH_MODEL);

            // 构建 messages
            ArrayNode messages = OBJECT_MAPPER.createArrayNode();
            ObjectNode userMessage = OBJECT_MAPPER.createObjectNode();
            userMessage.put("role", "user");
            userMessage.put("content", "请帮我搜索以下问题，并给出详细的搜索结果，注明信息来源：\n" + query);
            messages.add(userMessage);
            requestBody.set("messages", messages);

            // 开启联网搜索
            requestBody.put("enable_search", true);

            // 发送 HTTP POST 请求
            HttpClient httpClient = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(10))
                    .build();

            String jsonBody = OBJECT_MAPPER.writeValueAsString(requestBody);
            HttpRequest httpRequest = HttpRequest.newBuilder()
                    .uri(URI.create(DASHSCOPE_API_URL))
                    .timeout(Duration.ofSeconds(60))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer " + apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() != 200) {
                return "搜索请求失败，HTTP 状态码: " + response.statusCode() + ", 响应: " + response.body();
            }

            // 解析响应 JSON
            return parseSearchResponse(response.body());

        } catch (Exception e) {
            return "联网搜索出现异常: " + e.getMessage();
        }
    }

    /**
     * 解析 DashScope 联网搜索的响应
     */
    private String parseSearchResponse(String jsonBody) throws Exception {
        JsonNode root = OBJECT_MAPPER.readTree(jsonBody);

        // 检查错误
        if (root.has("error")) {
            JsonNode error = root.get("error");
            String message = error.has("message") ? error.get("message").asText() : "未知错误";
            return "搜索服务返回错误: " + message;
        }

        // 提取模型回答
        JsonNode choices = root.get("choices");
        if (choices == null || !choices.isArray() || choices.isEmpty()) {
            return "未获取到搜索结果。";
        }

        JsonNode firstChoice = choices.get(0);
        JsonNode message = firstChoice.get("message");
        if (message == null || !message.has("content")) {
            return "未获取到搜索回答内容。";
        }

        String content = message.get("content").asText();

        // 提取引用来源（如果有）
        StringBuilder result = new StringBuilder();
        result.append("【联网搜索结果】\n\n");
        result.append(content);

        // 提取引用信息
        if (firstChoice.has("references")) {
            JsonNode references = firstChoice.get("references");
            if (references != null && references.isArray() && !references.isEmpty()) {
                result.append("\n\n---\n\n【引用来源】\n");
                for (JsonNode ref : references) {
                    String title = ref.has("title") ? ref.get("title").asText() : "";
                    String url = ref.has("url") ? ref.get("url").asText() : "";
                    if (!title.isBlank()) {
                        result.append("- ").append(title);
                        if (!url.isBlank()) {
                            result.append(" (" ).append(url).append(")");
                        }
                        result.append("\n");
                    }
                }
            }
        }

        return result.toString();
    }
}
