package com.faultai;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import com.faultai.config.AiProperties;
import com.faultai.config.AiTraceProperties;

@SpringBootApplication
@EnableConfigurationProperties({AiProperties.class, AiTraceProperties.class})
public class FaultAiApplication {
    public static void main(String[] args) {
        SpringApplication.run(FaultAiApplication.class, args);
    }
}
