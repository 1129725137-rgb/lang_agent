package com.alang.langagent.agent.interceptor;

import com.alibaba.cloud.ai.graph.agent.interceptor.ModelCallHandler;
import com.alibaba.cloud.ai.graph.agent.interceptor.ModelInterceptor;
import com.alibaba.cloud.ai.graph.agent.interceptor.ModelRequest;
import com.alibaba.cloud.ai.graph.agent.interceptor.ModelResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 模型调用日志拦截器 - 记录详细的模型交互信息。
 */
@Slf4j
@Component
public class ModelLoggingInterceptor extends ModelInterceptor {

    @Override
    public String getName() {
        return "model_logging";
    }

    @Override
    public ModelResponse interceptModel(ModelRequest request, ModelCallHandler handler) {
        // 记录请求信息
        logModelRequest(request);

        long startTime = System.currentTimeMillis();

        // 执行模型调用
        ModelResponse response = handler.call(request);

        long duration = System.currentTimeMillis() - startTime;

        // 记录响应信息
        logModelResponse(response, duration);

        return response;
    }

    /**
     * 记录模型请求详情。
     */
    private void logModelRequest(ModelRequest request) {
        List<Message> messages = request.getMessages();
        if (messages == null || messages.isEmpty()) {
            return;
        }

        log.info("=== 模型调用开始 ===");

        // 记录系统提示词
        Message systemMessage = messages.stream()
                .filter(msg -> msg instanceof SystemMessage)
                .findFirst()
                .orElse(null);

        if (systemMessage != null) {
            log.info("【系统提示词】\n{}", systemMessage.getText());
        }

        // 记录用户消息（最后一条）
        Message lastMessage = messages.get(messages.size() - 1);
        log.info("【用户消息】\n{}", lastMessage.getText());

        // 记录上下文消息数量
        log.info("【上下文消息数】{} 条", messages.size());
    }

    /**
     * 记录模型响应详情。
     */
    private void logModelResponse(ModelResponse response, long duration) {
        if (response == null || response.getMessage() == null) {
            log.warn("模型返回空响应");
            return;
        }

        String content = response.getMessage().toString();
        log.info("【模型回复】\n{}", content);
        log.info("【响应时间】{} ms", duration);

        // 记录 Token 使用情况
//        logTokenUsage(response);

        log.info("=== 模型调用结束 ===\n");
    }

    /**
     * 记录 Token 使用情况。
     */
    private void logTokenUsage(ModelResponse response) {
        try {
            Usage usage = response.getChatResponse().getMetadata().getUsage();
            if (usage != null) {
                Integer promptTokens = usage.getPromptTokens();
                Integer generationTokens = usage.getCompletionTokens();
                Integer totalTokens = usage.getTotalTokens();

                log.info("【Token 消耗】");
                log.info("  - 输入 Token (Prompt): {}", promptTokens != null ? promptTokens : "N/A");
                log.info("  - 输出 Token (Generation): {}", generationTokens != null ? generationTokens : "N/A");
                log.info("  - 总计 Token: {}", totalTokens != null ? totalTokens : "N/A");
            } else {
                log.info("【Token 消耗】无法获取 Usage 信息");
            }
        } catch (Exception e) {
            log.warn("获取 Token 信息失败: {}", e.getMessage());
        }
    }
}
