package com.faultai.service.ai;

import java.util.Properties;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** Loads the independent Word/table and vision prompts once when the application starts. */
@Component
public class PromptProvider {
    private static final String TABLE_RESOURCE = "prompts/fault-table-prompt.yml";
    private static final String MINIMAL_TABLE_RESOURCE = "prompts/fault-table-minimal-prompt.yml";
    private static final String VISION_RESOURCE = "prompts/fault-vision-prompt.yml";
    private final PromptDefinition tablePrompt;
    private final PromptDefinition minimalTablePrompt;
    private final PromptDefinition visionPrompt;

    public PromptProvider() {
        this(new ClassPathResource(TABLE_RESOURCE), new ClassPathResource(VISION_RESOURCE));
    }

    PromptProvider(Resource tableResource, Resource visionResource) {
        this(tableResource, new ClassPathResource(MINIMAL_TABLE_RESOURCE), visionResource);
    }

    PromptProvider(Resource tableResource, Resource minimalTableResource, Resource visionResource) {
        tablePrompt = load(tableResource, "{{documentJson}}");
        minimalTablePrompt = load(minimalTableResource, "{{documentJson}}");
        visionPrompt = load(visionResource, "{{fileName}}");
    }

    public PromptDefinition tablePrompt() {
        return tablePrompt;
    }

    public PromptDefinition minimalTablePrompt() { return minimalTablePrompt; }

    public PromptDefinition visionPrompt() {
        return visionPrompt;
    }

    private PromptDefinition load(Resource resource, String requiredPlaceholder) {
        String resourcePath = resource.getDescription();
        try {
            if (!resource.exists()) throw new PromptConfigurationException("缺少 Prompt 配置文件：classpath:" + resourcePath);
            YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
            yaml.setResources(resource);
            Properties properties = yaml.getObject();
            if (properties == null) throw new PromptConfigurationException("无法加载 Prompt 配置文件：classpath:" + resourcePath);
            PromptDefinition definition = new PromptDefinition(properties.getProperty("version"), properties.getProperty("system"), properties.getProperty("userTemplate"));
            validate(resourcePath, definition, requiredPlaceholder);
            return definition;
        } catch (PromptConfigurationException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new PromptConfigurationException("无法加载 Prompt 配置文件：classpath:" + resourcePath, exception);
        }
    }

    private void validate(String resourcePath, PromptDefinition definition, String requiredPlaceholder) {
        if (!StringUtils.hasText(definition.version()) || !StringUtils.hasText(definition.system()) || !StringUtils.hasText(definition.userTemplate())) {
            throw new PromptConfigurationException("Prompt 配置 version、system、userTemplate 均不能为空：classpath:" + resourcePath);
        }
        if (!definition.userTemplate().contains(requiredPlaceholder)) {
            throw new PromptConfigurationException("Prompt 配置 userTemplate 缺少占位符 " + requiredPlaceholder + "：classpath:" + resourcePath);
        }
    }
}
