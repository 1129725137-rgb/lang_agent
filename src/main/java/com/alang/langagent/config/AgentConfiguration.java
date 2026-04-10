package com.alang.langagent.config;

import com.alibaba.cloud.ai.graph.agent.ReactAgent;
import com.alibaba.cloud.ai.graph.agent.hook.modelcalllimit.ModelCallLimitHook;
import com.alibaba.cloud.ai.graph.agent.hook.summarization.SummarizationHook;
import com.alibaba.cloud.ai.graph.checkpoint.savers.MemorySaver;
import com.alang.langagent.agent.hook.MessageTrimmingHook;
import com.alang.langagent.agent.interceptor.DataPermissionToolInterceptor;
import com.alang.langagent.agent.interceptor.GuardrailModelInterceptor;
import com.alang.langagent.agent.interceptor.ModelLoggingInterceptor;
import com.alang.langagent.agent.tool.KnowledgeBaseTool;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

/**
 * 主 Agent：调味品行业智能助手（单 ReactAgent 闭环）。
 * <p>
 * ChatModel 创建链会初始化 ToolCallbackResolver；若本配置类在构造期注入 ChatModel，且同时注册
 * {@code List<ToolCallback>} 等 Bean，会形成环。因此对 ChatModel 使用 {@link Lazy}，且暂不注册独立的
 * businessTools Bean；有工具后在单独配置类中注册 ToolCallback，或通过 ObjectProvider 延迟收集。
 */
@Configuration
public class AgentConfiguration {

    private static final String CONDIMENT_ASSISTANT_INSTRUCTION = """
            你是调味品行业的 AI 智能助手，服务于公司的销售管理团队。
            你可以查询 OMS（订单管理）、SFA（销售自动化）、TPM（促销管理）、ERP 系统的数据（通过后续接入的工具）。
            你还可以通过 searchKnowledgeBase 工具检索企业知识库，获取公司制度、产品知识、销售策略等信息。
            回答时遵循以下原则：
            1. 数据驱动：有工具时优先使用工具查询真实数据，不要凭记忆编造数字。
            2. 知识优先：涉及公司制度、产品知识、销售策略等问题时，先调用知识库检索工具获取相关内容，再基于检索结果回答。
            3. 权限感知：你只能讨论或查询当前用户有权访问的数据范围；无权限时需明确说明。
            4. 结构化输出：涉及表格数据时使用 Markdown 表格展示。
            5. 主动确认：对修改类操作，先向用户确认再执行。
            """;

    @Bean
    public MemorySaver memorySaver() {
        return new MemorySaver();
    }

    @Bean
    public ModelCallLimitHook modelCallLimitHook() {
        return ModelCallLimitHook.builder().runLimit(15).build();
    }

    @Bean
    public SummarizationHook summarizationHook(@Lazy ChatModel chatModel) {
        return SummarizationHook.builder()
                .model(chatModel)
                .maxTokensBeforeSummary(4000)
                .messagesToKeep(10)
                .build();
    }

    @Bean
    public ReactAgent condimentAssistant(
            @Lazy ChatModel chatModel,
            MemorySaver memorySaver,
            ModelCallLimitHook modelCallLimitHook,
            MessageTrimmingHook messageTrimmingHook,
            SummarizationHook summarizationHook,
            GuardrailModelInterceptor guardrailModelInterceptor,
            DataPermissionToolInterceptor dataPermissionToolInterceptor,
            ModelLoggingInterceptor modelLoggingInterceptor,
            KnowledgeBaseTool knowledgeBaseTool) {
        return ReactAgent.builder()
                .name("condiment_assistant")
                .model(chatModel)
                .instruction(CONDIMENT_ASSISTANT_INSTRUCTION)
                .tools(ToolCallbacks.from(knowledgeBaseTool))
                .hooks(messageTrimmingHook, summarizationHook, modelCallLimitHook)
                .interceptors(guardrailModelInterceptor, dataPermissionToolInterceptor, modelLoggingInterceptor)
                .saver(memorySaver)
                .build();
    }
}
