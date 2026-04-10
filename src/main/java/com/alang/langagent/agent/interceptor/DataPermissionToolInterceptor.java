package com.alang.langagent.agent.interceptor;

import com.alibaba.cloud.ai.graph.agent.interceptor.ToolCallHandler;
import com.alibaba.cloud.ai.graph.agent.interceptor.ToolCallRequest;
import com.alibaba.cloud.ai.graph.agent.interceptor.ToolCallResponse;
import com.alibaba.cloud.ai.graph.agent.interceptor.ToolInterceptor;
import org.springframework.stereotype.Component;

/**
 * 工具层数据权限占位实现：后续在此注入区域/角色过滤、审计日志等。
 */
@Component
public class DataPermissionToolInterceptor extends ToolInterceptor {

    @Override
    public String getName() {
        return "data_permission_tool";
    }

    @Override
    public ToolCallResponse interceptToolCall(ToolCallRequest request, ToolCallHandler handler) {
        return handler.call(request);
    }
}
