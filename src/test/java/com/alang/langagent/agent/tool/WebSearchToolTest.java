package com.alang.langagent.agent.tool;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class WebSearchToolTest {

    @Autowired
    private WebSearchTool webSearchTool;

    @Test
    void webSearch() {
        String result = webSearchTool.webSearch("穷爸爸富爸爸这本书的核心理念是什么？");
        System.out.println(result);
    }
}