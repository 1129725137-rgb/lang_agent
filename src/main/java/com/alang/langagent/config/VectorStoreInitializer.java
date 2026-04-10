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
        List<Document> markdownDocuments = ragDocumentReader.loadMarkdownResources(resources);
        List<Document> chunks = ragDocumentReader.splitDocumentsFixedLength(markdownDocuments, chunkSize, chunkOverlap);
        ragDocumentReader.addToVectorStore(chunks);

        log.info("向量库初始化完成，文档切片大小: {}, 重叠窗口: {}", chunkSize, chunkOverlap);
        log.info("========== 向量库初始化完成 ==========");
    }
}
