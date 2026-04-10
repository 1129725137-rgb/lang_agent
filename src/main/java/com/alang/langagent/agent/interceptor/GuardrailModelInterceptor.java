package com.alang.langagent.agent.interceptor;

import com.alibaba.cloud.ai.graph.agent.interceptor.ModelCallHandler;
import com.alibaba.cloud.ai.graph.agent.interceptor.ModelInterceptor;
import com.alibaba.cloud.ai.graph.agent.interceptor.ModelRequest;
import com.alibaba.cloud.ai.graph.agent.interceptor.ModelResponse;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 模型输入输出护栏占位实现：后续在此接入敏感词、PII、输出合规等逻辑。
 */
@Component
public class GuardrailModelInterceptor extends ModelInterceptor {

    // 匹配 URL 的正则表达式
    private static final Pattern URL_PATTERN = Pattern.compile(
            "https?://[^\\s<>\"{}|\\^`]+.*",
            Pattern.CASE_INSENSITIVE
    );

    @Override
    public String getName() {
        return "guardrail_model";
    }

    @Override
    public ModelResponse interceptModel(ModelRequest request, ModelCallHandler handler) {
        // 验证请求中的 URL
        validateUrlsInRequest(request);
        return handler.call(request);
    }

    /**
     * 验证请求中的 URL 是否有效。
     * 如果发现无效 URL，抛出明确的异常信息。
     */
    private void validateUrlsInRequest(ModelRequest request) {
        List<Message> messages = request.getMessages();
        if (messages == null || messages.isEmpty()) {
            return;
        }

        for (Message message : messages) {
            String text = message.getText();
            if (!StringUtils.hasText(text)) {
                continue;
            }

            var matcher = URL_PATTERN.matcher(text);
            while (matcher.find()) {
                String url = matcher.group();
                validateUrl(url);
            }
        }
    }

    /**
     * 验证单个 URL 的格式是否正确。
     */
    private void validateUrl(String url) {
        try {
            new URL(url);
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException(
                    "检测到无效的 URL 格式: " + url + "。请检查 URL 是否正确（需要以 http:// 或 https:// 开头）"
            );
        }
    }
}
