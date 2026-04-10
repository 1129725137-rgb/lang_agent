package com.alang.langagent.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * Agent 会话上下文持久化实体（Redis）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentContextRedisEntity {

    private String id;

    private String threadId;

    private String userMessage;

    private String assistantReply;

    private String model;

    private LocalDateTime createdAt;

    private Map<String, Object> ext;
}
