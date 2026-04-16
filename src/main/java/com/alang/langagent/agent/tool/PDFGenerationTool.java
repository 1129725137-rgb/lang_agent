package com.alang.langagent.agent.tool;

import cn.hutool.core.io.FileUtil;
import com.alang.langagent.constant.FileConstant;
import com.itextpdf.io.exceptions.IOException;
import com.itextpdf.kernel.font.PdfFont;
import com.itextpdf.kernel.font.PdfFontFactory;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfWriter;
import com.itextpdf.layout.Document;
import com.itextpdf.layout.element.Paragraph;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * PDF 生成工具 —— 将文本内容导出为 PDF 文件。
 * <p>
 * Agent 在 ReAct 推理循环中，当用户明确要求生成 PDF 文档、导出报告、保存文件时，
 * 调用本工具将内容写入 PDF 文件并返回保存路径。
 */
@Slf4j
@Component
public class PDFGenerationTool {

    /** 中文字体候选列表（按优先级排序，逐个尝试加载） */
    private static final String[] CHINESE_FONT_CANDIDATES = {
            "C:/Windows/Fonts/simhei.ttf",       // Windows 黑体
            "C:/Windows/Fonts/simsun.ttc,0",     // Windows 宋体
            "C:/Windows/Fonts/msyh.ttc,0",       // Windows 微软雅黑
            "C:/Windows/Fonts/simkai.ttf",        // Windows 楷体
            "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc,0", // Linux WQY
            "/System/Library/Fonts/PingFang.ttc,0"             // macOS
    };

    @Tool(description = "PDF 生成工具：将文本内容导出为 PDF 文件。"
            + "当用户明确要求生成 PDF 文档、导出报告、保存文件为 PDF 格式时，调用此工具。"
            + "生成成功后返回文件的完整保存路径，用户可通过该路径下载或查看。")
    public String generatePDF(
            @ToolParam(description = "PDF 文件名，需以 .pdf 结尾。若不包含 .pdf 后缀，工具会自动添加。建议使用业务含义明确的名称，如：销售报告_2024Q1.pdf") String fileName,
            @ToolParam(description = "要写入 PDF 的文本内容。支持中文、英文、数字等，内容将使用内置中文字体渲染") String content) {

        // 参数校验
        if (fileName == null || fileName.isBlank()) {
            return "文件名不能为空。请提供一个有意义的文件名，如：销售报告_2024Q1.pdf";
        }
        if (content == null || content.isBlank()) {
            return "PDF 内容不能为空。请提供要写入的文本内容。";
        }

        // 确保文件名以 .pdf 结尾
        if (!fileName.toLowerCase().endsWith(".pdf")) {
            fileName = fileName + ".pdf";
        }

        String fileDir = FileConstant.FILE_SAVE_DIR + "/pdf";
        String filePath = fileDir + "/" + fileName;

        try {
            // 加载中文字体
            PdfFont font = loadChineseFont();
            if (font == null) {
                return "PDF 生成失败：未能找到可用的中文字体，" +
                        "请确保系统安装了以下字体之一：simhei.ttf(黑体)、simsun.ttc(宋体)、msyh.ttc(雅黑)";
            }

            // 创建目录
            FileUtil.mkdir(fileDir);

            // 写入 PDF
            try (PdfWriter writer = new PdfWriter(filePath);
                 PdfDocument pdf = new PdfDocument(writer);
                 Document document = new Document(pdf)) {

                document.setFont(font);
                document.setFontSize(12);
                document.setMargins(50, 50, 50, 50);

                // 按换行符分段写入，保留段落结构
                String[] lines = content.split("\n");
                StringBuilder paragraphBuffer = new StringBuilder();

                for (String line : lines) {
                    if (line.isBlank()) {
                        // 空行代表段落分隔，刚洗当前缓冲
                        if (!paragraphBuffer.isEmpty()) {
                            document.add(new Paragraph(paragraphBuffer.toString().strip()));
                            paragraphBuffer.setLength(0);
                        }
                    } else {
                        if (!paragraphBuffer.isEmpty()) {
                            paragraphBuffer.append("\n");
                        }
                        paragraphBuffer.append(line);
                    }
                }
                // 写入最后一个段落
                if (!paragraphBuffer.isEmpty()) {
                    document.add(new Paragraph(paragraphBuffer.toString().strip()));
                }
            }

            log.info("PDF 生成成功: {}", filePath);
            return "PDF 文件生成成功！\n" +
                    "文件名: " + fileName + "\n" +
                    "保存路径: " + filePath;

        } catch (IOException | java.io.IOException e) {
            log.error("PDF 生成失败: {}", e.getMessage(), e);
            return "PDF 生成失败: " + e.getMessage();
        }
    }

    /**
     * 多策略加载中文字体，按候选列表逐个尝试
     *
     * @return 成功加载的 PdfFont，全部失败则返回 null
     */
    private PdfFont loadChineseFont() {
        for (String candidate : CHINESE_FONT_CANDIDATES) {
            try {
                // TTC 格式用逗号分隔路径和索引，校验文件是否存在
                String fontPath = candidate.contains(",") ? candidate.split(",")[0] : candidate;
                if (!new java.io.File(fontPath).exists()) {
                    continue;
                }
                PdfFont font = PdfFontFactory.createFont(
                        candidate,
                        "Identity-H",
                        PdfFontFactory.EmbeddingStrategy.PREFER_EMBEDDED
                );
                log.info("字体加载成功: {}", candidate);
                return font;
            } catch (Exception e) {
                log.warn("字体 {} 加载失败，尝试下一个: {}", candidate, e.getMessage());
            }
        }
        return null;
    }
}
