package com.faultai.service.ai;

/** One immutable, externally configured prompt and its simple user-message template. */
public record PromptDefinition(String version, String system, String userTemplate) {
    public String renderUserPrompt(String placeholder, String value) {
        if (value == null) throw new PromptConfigurationException("Prompt 占位符值不能为空：" + placeholder);
        if (!userTemplate.contains(placeholder)) {
            throw new PromptConfigurationException("Prompt userTemplate 缺少占位符：" + placeholder);
        }
        return userTemplate.replace(placeholder, value);
    }
}
