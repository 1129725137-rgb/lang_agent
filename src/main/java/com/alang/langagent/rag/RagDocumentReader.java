package com.alang.langagent.rag;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.model.transformer.KeywordMetadataEnricher;
import org.springframework.ai.reader.markdown.MarkdownDocumentReader;
import org.springframework.ai.reader.markdown.config.MarkdownDocumentReaderConfig;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * RAG 文档读取与内存向量库占位：从文本类资源加载为 Spring AI {@link Document}，
 * 并与 DashScope {@link EmbeddingModel}（由 spring-ai-alibaba-starter-dashscope 提供）及
 * Spring AI 内存 {@link SimpleVectorStore} 对接，供后续切片与入库扩展。
 * <p>
 * 说明：Spring AI Alibaba 在向量侧复用 Spring AI 的 {@link VectorStore} 抽象；
 * 内存实现使用 {@link SimpleVectorStore}（官方文档与教程中的标准做法）。文档读取本身
 * 使用 Spring AI 核心 {@link Document} 与 Spring {@link Resource} 字节流解析；若需 PDF/Office
 * 等格式，可后续增加 {@code spring-ai-pdf-document-reader} 等模块并在本类中扩展分支。
 */
@Getter
@Slf4j
@Component
public class RagDocumentReader {

    private final EmbeddingModel embeddingModel;

    /**
     * ChatModel 用于关键字提取（@Lazy 避免 ToolCallbackResolver 循环依赖）。
     */
    private final ChatModel chatModel;

    /**
     * 进程内内存向量存储（非持久化；生产可换 Redis/Milvus 等实现同一 {@link VectorStore} 接口）。
     */
    private final SimpleVectorStore vectorStore;

    public RagDocumentReader(EmbeddingModel embeddingModel, @Lazy ChatModel chatModel) {
        this.embeddingModel = embeddingModel;
        this.chatModel = chatModel;
        this.vectorStore = SimpleVectorStore.builder(embeddingModel).build();
    }

    /**
     * 将 UTF-8 文本资源读入为 {@link Document} 列表（每条资源一个 Document，元数据带 source）。
     */
    public List<Document> readTextResources(Resource... resources) throws IOException {
        List<Document> out = new ArrayList<>();
        for (Resource resource : resources) {
            if (resource == null || !resource.exists()) {
                continue;
            }
            String text = StreamUtils.copyToString(resource.getInputStream(), StandardCharsets.UTF_8);
            Map<String, Object> meta = new HashMap<>();
            meta.put("source", resource.getDescription());
            try {
                meta.put("filename", resource.getFilename());
            } catch (Exception ignored) {
                // 部分 Resource 无文件名
            }
            out.add(new Document(resource.getDescription(), text, meta));
        }
        return out;
    }

    /**
     * 使用 Spring AI 官方 MarkdownDocumentReader 读取 Markdown 资源。
     * <p>
     * 读取策略对齐 ETL Pipeline 文档示例：
     * - 水平线可拆分为多个 Document
     * - 代码块/引用块可独立成 Document（便于后续检索时做差异化处理）
     * - 自动补充 source/filename 元数据
     */
    public List<Document> loadMarkdown(Resource resource) {
        return loadMarkdownResources(resource);
    }

    /**
     * 使用 Spring AI 官方 MarkdownDocumentReader 专业读取 Markdown 资源，
     * 并统一转换为 {@link Document} 列表（支持批量资源输入）。
     */
    public List<Document> loadMarkdownResources(Resource... resources) {
        if (resources == null || resources.length == 0) {
            return List.of();
        }

        List<Document> documents = new ArrayList<>();
        for (Resource resource : resources) {
            if (resource == null || !resource.exists()) {
                log.warn("Markdown 资源不存在或为空，跳过读取: {}", resource);
                continue;
            }

            String filename = Objects.toString(resource.getFilename(), resource.getDescription());
            MarkdownDocumentReaderConfig config = MarkdownDocumentReaderConfig.builder()
                    .withHorizontalRuleCreateDocument(true)
                    .withIncludeCodeBlock(false)
                    .withIncludeBlockquote(false)
                    .withAdditionalMetadata("filename", filename)
                    .withAdditionalMetadata("source", resource.getDescription())
                    .build();

            MarkdownDocumentReader reader = new MarkdownDocumentReader(resource, config);
            documents.addAll(reader.read());
        }
        return documents;
    }

    /**
     * 固定长度切片（按字符数），支持 overlap（重叠窗口）。
     */
    public List<Document> splitDocumentsFixedLength(List<Document> documents, int chunkSize, int overlap) {
        if (documents == null || documents.isEmpty() || chunkSize <= 0 || overlap < 0 || overlap >= chunkSize) {
            return List.of();
        }
        List<Document> chunks = new ArrayList<>();
        int step = chunkSize - overlap;
        for (Document doc : documents) {
            if (doc == null || doc.getText() == null || doc.getText().isBlank()) {
                continue;
            }
            String text = doc.getText();
            int from = 0;
            int chunkIndex = 0;
            while (from < text.length()) {
                int to = Math.min(from + chunkSize, text.length());
                String piece = text.substring(from, to);
                Map<String, Object> meta = new HashMap<>();
                if (doc.getMetadata() != null) {
                    meta.putAll(doc.getMetadata());
                }
                meta.put("chunkIndex", chunkIndex);
                meta.put("chunkStart", from);
                meta.put("chunkEnd", to);
                meta.put("chunkSize", chunkSize);
                meta.put("chunkOverlap", overlap);
                chunks.add(new Document(doc.getId() + "#chunk-" + chunkIndex, piece, meta));
                if (to >= text.length()) {
                    break;
                }
                from = from + step;
                chunkIndex++;
            }
        }
        return chunks;
    }

    /**
     * 使用 {@link KeywordMetadataEnricher} 对文档切片提取关键字并写入元数据。
     * <p>
     * 关键字会被写入每个 Document 的 metadata，key 为 {@code excerpt_keywords}，
     * 值为逗号分隔的关键字字符串。后续向量检索时可通过关键字元数据提升召回精度。
     *
     * @param documents    待提取关键字的文档列表
     * @param keywordCount 每个文档提取的关键字数量
     * @return 添加了关键字元数据的文档列表
     */
    public List<Document> enrichWithKeywords(List<Document> documents, int keywordCount) {
        if (documents == null || documents.isEmpty() || keywordCount <= 0) {
            return documents;
        }
        log.info("开始提取文档关键字，文档数量: {}，每篇提取关键字数: {}", documents.size(), keywordCount);
        KeywordMetadataEnricher enricher = new KeywordMetadataEnricher(chatModel, keywordCount);
        List<Document> enriched = enricher.apply(documents);
        log.info("关键字提取完成，已为 {} 个文档添加 excerpt_keywords 元数据", enriched.size());
        return enriched;
    }

    /**
     * 兼容旧签名：默认无 overlap。
     */
    public List<Document> splitDocumentsFixedLength(List<Document> documents, int chunkSize) {
        return splitDocumentsFixedLength(documents, chunkSize, 0);
    }

    /**
     * 将已构造的文档写入内存向量库（内部会调用 EmbeddingModel 做向量化）。
     */
    public void addToVectorStore(List<Document> documents) {
        if (documents == null || documents.isEmpty()) {
            return;
        }
        vectorStore.add(documents);
        log.debug("已向 SimpleVectorStore 写入 {} 条文档", documents.size());
    }

    /**
     * 从资源读取并直接入库（一步完成，便于联调）。
     */
    public void ingestTextResources(Resource... resources) throws IOException {
        addToVectorStore(readTextResources(resources));
    }

    /**
     * 从资源读取，按固定长度切片后入库。
     */
    public void ingestTextResourcesWithFixedChunk(Resource[] resources, int chunkSize, int overlap) throws IOException {
        List<Document> docs = readTextResources(resources);
        List<Document> chunks = splitDocumentsFixedLength(docs, chunkSize, overlap);
        addToVectorStore(chunks);
    }

    /**
     * 兼容旧签名：默认无 overlap。
     */
    public void ingestTextResourcesWithFixedChunk(Resource[] resources, int chunkSize) throws IOException {
        ingestTextResourcesWithFixedChunk(resources, chunkSize, 0);
    }
}
