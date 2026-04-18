package com.alang.langagent.demo;


import com.alang.langagent.advisor.MyLoggerAdvisor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Component;

/**
 * ReAct实践
 */
@Component
public class LangReAct extends ToolCallAgent {

    public LangReAct(ToolCallback[] allTools, ChatModel dashscopeChatModel) {
        super(allTools);
        this.setName("LangReAct");
        String SYSTEM_PROMPT = """
                你是 LangReAct，一个全能的 AI 助手，致力于解决用户提出的任何任务。
                你可以调用各种工具来高效地完成复杂需求。
                """;
        this.setSystemPrompt(SYSTEM_PROMPT);
        String NEXT_STEP_PROMPT = """
                根据用户需求，主动选择最合适的工具或工具组合。
                对于复杂任务，可以拆解问题，逐步使用不同工具解决。
                每次使用工具后，清晰说明执行结果并建议下一步操作。
                如需终止交互，请调用 `terminate` 工具。
                """;
        this.setNextStepPrompt(NEXT_STEP_PROMPT);
        this.setMaxSteps(20);
        // 初始化 AI 对话客户端
        ChatClient chatClient = ChatClient.builder(dashscopeChatModel)
                .defaultAdvisors(new MyLoggerAdvisor())
                .build();
        this.setChatClient(chatClient);
    }

    public LangReAct(ToolCallback[] availableTools) {
        super(availableTools);
    }
}
