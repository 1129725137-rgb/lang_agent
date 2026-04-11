package com.alang.langagent.config;

import com.alang.langagent.rag.RagDocumentReader;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 向量库初始化器：应用启动时自动加载知识库文档并入库。
 * <p>
 * 实现 {@link ApplicationRunner} 接口，在 Spring Boot 启动完成后执行文档读取、切片、向量化、入库流程，
 * 确保 ReactAgent 在接收用户请求时向量库已有数据可用。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VectorStoreInitializer implements ApplicationRunner {

    private final RagDocumentReader ragDocumentReader;
    private final RagProperties ragProperties;

    /**
     * 知识库文档匹配路径（classpath:document 目录下的所有 Markdown 文件）。
     */
    private static final String DOCUMENT_PATTERN = "classpath:document/*.md";

    @Override
    public void run(ApplicationArguments args) throws Exception {
        log.info("========== 开始初始化向量库 ==========");

        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        Resource[] resources = resolver.getResources(DOCUMENT_PATTERN);

        if (resources == null || resources.length == 0) {
            log.warn("未找到知识库文档，跳过向量库初始化。匹配模式: {}", DOCUMENT_PATTERN);
            return;
        }

        log.info("找到 {} 个知识库文档", resources.length);
        for (Resource resource : resources) {
            log.info("  - {}", resource.getFilename());
        }

        // 专业读取 Markdown 为 Document 列表后，再切片并入库
        int chunkSize = ragProperties.getChunkSize();
        int chunkOverlap = ragProperties.getChunkOverlap();
        // TODO Spring AI Alibaba框架提供多种分割以适合 AI 模型的上下文窗口，
        //  包括：文本切割（默认、以及按token、按块）、提取关键字为元数据、将文档总结为元数据（还能将上下文相结合，理解文档之间的顺序关系）
        //  实际开发中根据不同需求选择合适的分割方式
        List<Document> markdownDocuments = ragDocumentReader.loadMarkdownResources(resources);
        List<Document> chunks = ragDocumentReader.splitDocumentsFixedLength(markdownDocuments, chunkSize, chunkOverlap);

        // 使用 KeywordMetadataEnricher 为每个文档切片提取2个关键字，写入 excerpt_keywords 元数据
        chunks = ragDocumentReader.enrichWithKeywords(chunks, 2);

        ragDocumentReader.addToVectorStore(chunks);

        log.info("向量库初始化完成，文档切片大小: {}, 重叠窗口: {}", chunkSize, chunkOverlap);
        log.info("========== 向量库初始化完成 ==========");
    }
}
