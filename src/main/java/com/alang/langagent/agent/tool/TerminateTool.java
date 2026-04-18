package com.alang.langagent.agent.tool;

import org.springframework.ai.tool.annotation.Tool;

/**
 * 终止工具（作用是让自定义ReActAgent能够合理地中断）
 */
public class TerminateTool {

    @Tool(description = """
            当满足以下条件时，调用此工具终止交互：
            1. 用户需求已全部完成
            2. 无法继续推进当前任务
            当你完成所有任务后，请调用此工具结束工作。
            """)
    public String doTerminate() {
        return "任务结束";
    }
}
