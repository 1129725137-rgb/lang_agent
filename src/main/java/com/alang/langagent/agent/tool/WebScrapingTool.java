package com.alang.langagent.agent.tool;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 网页抓取工具
 */
@Component
public class WebScrapingTool {

    @Tool(description = "网页抓取工具：获取指定URL网页的HTML内容。"
            + "当用户需要读取某个网页的具体内容、分析网页结构、或获取网页中的详细信息时，调用此工具。"
            + "注意：此工具返回的是网页的原始HTML源码，不是搜索摘要，而是页面的完整内容。"
            + "使用场景示例：1）读取某篇新闻文章的完整正文；2）获取产品详情页的具体参数；3）分析某个网站的内容结构。"
            + "与webSearch工具的区别：webSearch返回的是搜索结果的摘要列表，而本工具返回指定URL的完整HTML内容。")
    public String scrapeWebPage(@ToolParam(description = "要抓取的网页完整URL地址，必须以http://或https://开头，例如：https://example.com/article/123") String url) {
        try {
            Document doc = Jsoup.connect(url).get();
            return doc.html();
        } catch (IOException e) {
            return "Error scraping web page: " + e.getMessage();
        }
    }
}
