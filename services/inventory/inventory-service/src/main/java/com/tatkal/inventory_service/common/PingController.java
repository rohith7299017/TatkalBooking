package com.tatkal.inventory_service.common;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// TEMPORARY (M1 only): delete once real /internal endpoints exist.
@RestController
public class PingController {
    @GetMapping("/internal/ping")
    public Map<String, String> ping() { return Map.of("status", "ok"); }
}