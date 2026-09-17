package com.faultai.service.ai;

public class AiNotConfiguredException extends RuntimeException {
    public AiNotConfiguredException() {
        super("AI 服务未配置，请检查后端环境变量。");
    }
}
