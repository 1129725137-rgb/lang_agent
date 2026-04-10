package com.alang.langagent.rag;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class RagDocumentReaderTest {

    @Autowired
    RagDocumentReader ragDocumentReader;

    @Test
    void ingestTextResources() throws Exception {
        Resource[] resources = new PathMatchingResourcePatternResolver()
                .getResources("classpath:document/*.md");
        assertTrue(resources.length > 0, "document 目录下应至少存在一个知识文档");

        List<Document> documents = ragDocumentReader.readTextResources(resources);
        assertFalse(documents.isEmpty(), "读取后的文档列表不应为空");

        List<Document> chunks = ragDocumentReader.splitDocumentsFixedLength(documents, 200, 50);
        assertFalse(chunks.isEmpty(), "200/50 切片后不应为空");
        assertTrue(chunks.stream().allMatch(d -> d.getText() != null && d.getText().length() <= 200),
                "每个切片长度都应 <= 200");
        assertTrue(chunks.stream().allMatch(d -> Integer.valueOf(50).equals(d.getMetadata().get("chunkOverlap"))),
                "每个切片元数据都应标记 overlap=50");

        Document firstDocFirstChunk = chunks.stream()
                .filter(d -> d.getId() != null && d.getId().contains("#chunk-0"))
                .findFirst()
                .orElse(null);
        Document firstDocSecondChunk = chunks.stream()
                .filter(d -> d.getId() != null && d.getId().contains("#chunk-1"))
                .findFirst()
                .orElse(null);
        if (firstDocFirstChunk != null && firstDocSecondChunk != null) {
            int start0 = (int) firstDocFirstChunk.getMetadata().get("chunkStart");
            int start1 = (int) firstDocSecondChunk.getMetadata().get("chunkStart");
            assertEquals(150, start1 - start0, "200/50 切片步长应为 150");
        }

        ragDocumentReader.ingestTextResourcesWithFixedChunk(resources, 200, 50);

        List<Document> hits = ragDocumentReader.getVectorStore()
                .similaritySearch(SearchRequest.builder()
                        .query("数字化营销系统对销售业绩的帮助大吗？")
                        .topK(2)
                        .build());
        assertNotNull(hits, "向量检索结果不应为 null");
        assertFalse(hits.isEmpty(), "向量检索应返回至少一条命中文档");
        System.out.println(hits.toString());
    }


    /**
     * 测试完整的 Markdown 文档处理流程：读取 → 切片 → 入库 → 检索。
     * <p>
     * 参考 VectorStoreInitializer 的初始化逻辑，验证生产环境流程的正确性。
     */
    @Test
    void testMarkdownFullPipeline() throws Exception {
        System.out.println("\n========== 开始完整 Pipeline 测试 ==========");

        // 1. 加载 Markdown 文档资源
        Resource[] resources = new PathMatchingResourcePatternResolver()
                .getResources("classpath:document/*.md");
        
        assertTrue(resources.length > 0, "应找到 Markdown 文档");
        System.out.println("步骤 1: 找到 " + resources.length + " 个 Markdown 文件");
//        for (Resource resource : resources) {
//            System.out.println("  - " + resource.getFilename());
//        }

        // 2. 使用 MarkdownDocumentReader 专业读取
        List<Document> markdownDocuments = ragDocumentReader.loadMarkdownResources(resources);
        System.out.println("\n步骤 2: MarkdownDocumentReader 读取完成");
        System.out.println("  读取到 " + markdownDocuments.size() + " 个 Document（按水平线切割）");
        
        // 验证读取质量
        assertFalse(markdownDocuments.isEmpty(), "读取的文档列表不应为空");
        long validDocs = markdownDocuments.stream()
                .filter(d -> d.getText() != null && !d.getText().isBlank())
                .count();
        assertEquals(markdownDocuments.size(), validDocs, "所有 Document 都应包含有效内容");

        // 打印文档统计信息
        System.out.println("\n文档详细信息:");
        for (int i = 0; i < markdownDocuments.size(); i++) {
            Document doc = markdownDocuments.get(i);
            System.out.println("  Doc[" + i + "]: " + 
                    "filename=" + doc.getMetadata().get("filename") + 
                    ", 长度=" + doc.getText().length() + "字符");
        }

        // 3. 固定长度切片
        int chunkSize = 300;
        int chunkOverlap = 50;
        List<Document> chunks = ragDocumentReader.splitDocumentsFixedLength(markdownDocuments, chunkSize, chunkOverlap);
        
        System.out.println("\n步骤 3: 固定长度切片完成");
        System.out.println("  切片参数: chunkSize=" + chunkSize + ", overlap=" + chunkOverlap);
        System.out.println("  切片前: " + markdownDocuments.size() + " 个 Document");
        System.out.println("  切片后: " + chunks.size() + " 个 Chunk");
        
        assertFalse(chunks.isEmpty(), "切片结果不应为空");
        assertTrue(chunks.size() >= markdownDocuments.size(), 
                "切片数量应 >= 原文档数量");

        // 验证切片质量
        long validChunks = chunks.stream()
                .filter(d -> d.getText() != null && !d.getText().isBlank() && d.getText().length() <= chunkSize)
                .count();
        System.out.println("  有效切片: " + validChunks + "/" + chunks.size());
        assertEquals(chunks.size(), validChunks, "所有切片都应有效");

        // 4. 入库向量化
        ragDocumentReader.addToVectorStore(chunks);
        System.out.println("\n步骤 4: 向量化入库完成");
        System.out.println("  已写入 " + chunks.size() + " 个向量到 SimpleVectorStore");

        // 5. 验证语义检索
        String[] testQueries = {"销售策略", "客户管理", "领导关心"};
        
        System.out.println("\n步骤 5: 语义检索测试");
        for (String query : testQueries) {
            List<Document> hits = ragDocumentReader.getVectorStore()
                    .similaritySearch(SearchRequest.builder()
                            .query(query)
                            .topK(2)
                            .build());
            
            System.out.println("\n  查询: \"" + query + "\"");
            System.out.println("  返回: " + hits.size() + " 条结果");
            
            assertNotNull(hits, "检索结果不应为 null");
            
            if (!hits.isEmpty()) {
                for (int i = 0; i < hits.size(); i++) {
                    Document hit = hits.get(i);
                    String filename = (String) hit.getMetadata().get("filename");
                    String preview = hit.getText().substring(0, Math.min(80, hit.getText().length()));
                    System.out.println("    [" + (i + 1) + "] " + filename + ": " + preview + "...");
                }
            } else {
                System.out.println("    (无相关结果)");
            }
        }

        System.out.println("\n========== 完整 Pipeline 测试通过 ==========");
    }
}