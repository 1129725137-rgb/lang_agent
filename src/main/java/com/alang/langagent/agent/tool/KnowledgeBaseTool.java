package com.alang.langagent.agent.tool;

import com.alang.langagent.rag.RagDocumentReader;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.document.Document;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 知识库检索工具 —— 以 {@code @Tool} 形式注册到 {@code ReactAgent}。
 * <p>
 * Agent 在 ReAct 推理循环中自主判断是否需要查阅企业知识库，
 * 调用本工具后将检索到的文档片段作为 Observation 返回，
 * Agent 再结合上下文给出最终回答。
 */
@Component
@RequiredArgsConstructor
public class KnowledgeBaseTool {

    private final RagDocumentReader ragDocumentReader;

    @Tool(description = "从企业知识库中检索与用户问题相关的文档片段。"
            + "当用户提出关于公司制度、产品知识、销售策略、领导关心的问题等知识性问题时，优先调用此工具获取真实知识，再基于检索结果回答。"
            + "返回最相关的文档片段文本。")
    public String searchKnowledgeBase(
            @ToolParam(description = "基于用户原始问题提炼出的检索关键词或语句") String query) {

        List<Document> hits = ragDocumentReader.getVectorStore()
                .similaritySearch(SearchRequest.builder()
                        .query(query)
                        .topK(2)
                        .similarityThreshold(0.45)
                        .build());

        if (hits == null || hits.isEmpty()) {
            return "未在知识库中找到相关内容。";
        }

        return hits.stream()
                .map(doc -> {
                    String source = doc.getMetadata().getOrDefault("filename", "未知来源").toString();
                    return "【来源: %s】\n%s".formatted(source, doc.getText());
                })
                .collect(Collectors.joining("\n---\n"));
    }
}
