package com.alang.langagent.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/swagger")
public class SwaggerTestController {

    @GetMapping("/test")
    public Map<String, String> test() {
        return Map.of("msg", "ok");
    }
}
