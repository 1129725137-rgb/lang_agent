package com.alang.langagent.agent.hook;

import com.alibaba.cloud.ai.graph.RunnableConfig;
import com.alibaba.cloud.ai.graph.agent.hook.HookPosition;
import com.alibaba.cloud.ai.graph.agent.hook.HookPositions;
import com.alibaba.cloud.ai.graph.agent.hook.messages.AgentCommand;
import com.alibaba.cloud.ai.graph.agent.hook.messages.MessagesModelHook;
import com.alibaba.cloud.ai.graph.agent.hook.messages.UpdatePolicy;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * L1 上下文修剪：限制进入模型的消息条数，避免长会话撑爆上下文。
 */
@Component
@HookPositions({HookPosition.BEFORE_MODEL})
public class MessageTrimmingHook extends MessagesModelHook {

    private static final int MAX_MESSAGES = 20;

    @Override
    public String getName() {
        return "message_trimming";
    }

    @Override
    public AgentCommand beforeModel(List<Message> previousMessages, RunnableConfig config) {
        if (previousMessages == null) {
            return new AgentCommand(Collections.emptyList());
        }
        if (previousMessages.size() <= MAX_MESSAGES) {
            return new AgentCommand(previousMessages);
        }
        List<Message> trimmed = new ArrayList<>();
        if (!previousMessages.isEmpty() && previousMessages.getFirst() instanceof SystemMessage) {
            trimmed.add(previousMessages.getFirst());
        }
        int start = Math.max(trimmed.size(), previousMessages.size() - MAX_MESSAGES);
        trimmed.addAll(previousMessages.subList(start, previousMessages.size()));
        return new AgentCommand(trimmed, UpdatePolicy.REPLACE);
    }
}
