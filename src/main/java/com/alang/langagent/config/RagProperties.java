package com.alang.langagent.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * RAG 向量化配置属性。
 * <p>
 * 绑定 {@code application.yml} 中 {@code langagent.rag.*} 配置项，
 * 用于控制文档切片大小、重叠窗口等向量化参数。
 */
@Data
@Component
@ConfigurationProperties(prefix = "langagent.rag")
public class RagProperties {

    /**
     * 文档切片大小（字符数），默认 300。
     */
    private int chunkSize = 300;

    /**
     * 文档切片重叠窗口（字符数），默认 50。
     */
    private int chunkOverlap = 50;
}
