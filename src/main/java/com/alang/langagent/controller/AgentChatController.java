package com.alang.langagent.controller;

import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.exception.GraphRunnerException;
import com.alang.langagent.service.AgentContextPersistenceService;
import com.alang.langagent.model.AgentContextRedisEntity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.UUID;

@Slf4j
@Tag(name = "Agent 对话")
@RestController
@RequestMapping("/agent")
@RequiredArgsConstructor
public class AgentChatController {

    private final ReactAgent condimentAssistant;

    @Autowired
    private AgentContextPersistenceService agentContextPersistenceService;

    @Operation(summary = "同步对话", description = "传入用户消息与可选 threadId，返回模型完整回复。threadId 相同则共享会话记忆（MemorySaver）；未传时使用 default。")
    @PostMapping("/chat")
    public ChatResponse chat(@RequestBody ChatRequest request) throws Exception {
        String finalThreadId = StringUtils.hasText(request.threadId()) ? request.threadId() : "default";
        RunnableConfig config = RunnableConfig.builder().threadId(finalThreadId).build();
        AssistantMessage reply = condimentAssistant.call(request.message(), config);
        String replyText = reply.getText() != null ? reply.getText() : "";
        String messageId = UUID.randomUUID().toString();

        saveContext(
                messageId,
                finalThreadId,
                request.message(),
                replyText,
                "qwen-plus",
                "chat-sync");

        return new ChatResponse(
                messageId,
                finalThreadId,
                replyText,
                LocalDateTime.now(),
                "chat-sync");
    }

    @Operation(summary = "流式对话", description = "SSE 流式响应，实时返回模型的回复内容。threadId 相同则共享会话记忆。")
    @GetMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> chatStream(
            @RequestParam String message,
            @RequestParam(required = false) String threadId) throws GraphRunnerException {
        String finalThreadId = StringUtils.hasText(threadId) ? threadId : "default";
        String messageId = UUID.randomUUID().toString();
        StringBuilder fullReply = new StringBuilder();
        RunnableConfig config = RunnableConfig.builder()
                .threadId(finalThreadId)
                .build();

        log.info("开始流式对话请求, message={}, threadId={}", message, finalThreadId);

        return condimentAssistant.streamMessages(message, config)
                .doOnNext(msg -> log.debug("收到消息: {}", msg.getClass().getSimpleName()))
                .filter(msg -> msg instanceof AssistantMessage)
                .cast(AssistantMessage.class)
                .doOnNext(msg -> log.debug("AssistantMessage: {}", msg.getText()))
                .map(msg -> msg.getText())
                .filter(text -> text != null && !text.isEmpty())
                .map(content -> ServerSentEvent.<String>builder()
                        .data(content)
                        .build())
//                .doOnNext(event -> {
//                    if (event.data() != null) {
//                        fullReply.append(event.data());
//                    }
//                })
//                .doOnComplete(() -> saveContext(
//                        messageId,
//                        finalThreadId,
//                        message,
//                        fullReply.toString(),
//                        "qwen-plus",
//                        "chat-stream"))
                .doOnError(e -> log.error("流式对话出错", e))
                .onErrorResume(e -> {
                    log.error("捕获到错误: {}", e.getMessage(), e);
                    return Flux.just(ServerSentEvent.<String>builder()
                            .event("error")
                            .data("Error: " + e.getMessage())
                            .build());
                });
    }

    private void saveContext(
            String id,
            String threadId,
            String userMessage,
            String assistantReply,
            String model,
            String scene) {
        HashMap<String, Object> ext = new HashMap<>();
        ext.put("scene", scene);
        ext.put("structured", true);
        ext.put("replyLength", assistantReply != null ? assistantReply.length() : 0);

        AgentContextRedisEntity entity = AgentContextRedisEntity.builder()
                .id(id)
                .threadId(threadId)
                .userMessage(userMessage)
                .assistantReply(assistantReply)
                .model(model)
                .createdAt(LocalDateTime.now())
                .ext(ext)
                .build();
        agentContextPersistenceService.save(entity);
    }

    public record ChatRequest(String message, String threadId) {
    }

    public record ChatResponse(
            String messageId,
            String threadId,
            String reply,
            LocalDateTime timestamp,
            String responseType) {
    }
}
