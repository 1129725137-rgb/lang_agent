package com.alang.langagent.service;

import cn.hutool.json.JSONUtil;
import com.alang.langagent.model.AgentContextRedisEntity;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * Agent 上下文持久化服务（当前先以 Redis List 方式保存会话轨迹）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AgentContextPersistenceService {

    private static final Duration DEFAULT_TTL = Duration.ofDays(7);

    private final StringRedisTemplate stringRedisTemplate;

    public void save(AgentContextRedisEntity entity) {
        if (entity == null || !hasText(entity.getThreadId())) {
            return;
        }
        String key = "langagent:ctx:" + entity.getThreadId();
        String payload = JSONUtil.toJsonStr(entity);
        stringRedisTemplate.opsForList().rightPush(key, payload);
        stringRedisTemplate.expire(key, DEFAULT_TTL);

        // TODO(生产化):
        // 1) 替换为 spring-ai-alibaba 的 RedisSaver，实现 Agent checkpoint 级别持久化
        // 2) 引入用户维度分片键：tenantId:userId:threadId
        // 3) 接入加密/脱敏策略，保护 PII 与业务敏感字段
        // 4) 增加审计流水与冷热分层（Redis + OLAP/对象存储）
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
