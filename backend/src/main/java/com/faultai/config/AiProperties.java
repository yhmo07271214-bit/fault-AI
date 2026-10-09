package com.faultai.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "ai")
public class AiProperties {
    public enum SemanticMode { LEGACY, MINIMAL }

    /** Word semantic output contract; legacy remains the default. */
    private SemanticMode semanticMode = SemanticMode.LEGACY;
    /** Used by Word/table semantic recognition. */
    private ModelProfile text = new ModelProfile();
    /** Used by native image semantic recognition. */
    private ModelProfile vision = new ModelProfile();

    public ModelProfile getText() { return text; }
    public void setText(ModelProfile text) { this.text = text; }
    public SemanticMode getSemanticMode() { return semanticMode; }
    public void setSemanticMode(SemanticMode semanticMode) { this.semanticMode = semanticMode; }
    public ModelProfile getVision() { return vision; }
    public void setVision(ModelProfile vision) { this.vision = vision; }

    /** One complete, independently routable model/provider configuration. */
    public static class ModelProfile {
        private String baseUrl = "https://api.openai.com/v1";
        private String apiKey = "";
        private String model = "gpt-5-mini";
        private Duration timeout = Duration.ofSeconds(90);
        private String inputMode = "structured";
        private String reasoningEffort = "low";
        private Double temperature;
        /** Set false when the configured provider/model is known not to accept image content. */
        private boolean imageInputSupported = true;

        public String getBaseUrl() { return baseUrl; }
        public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
        public String getApiKey() { return apiKey; }
        public void setApiKey(String apiKey) { this.apiKey = apiKey; }
        public String getModel() { return model; }
        public void setModel(String model) { this.model = model; }
        public Duration getTimeout() { return timeout; }
        public void setTimeout(Duration timeout) { this.timeout = timeout; }
        public String getInputMode() { return inputMode; }
        public void setInputMode(String inputMode) { this.inputMode = inputMode; }
        public String getReasoningEffort() { return reasoningEffort; }
        public void setReasoningEffort(String reasoningEffort) { this.reasoningEffort = reasoningEffort; }
        public Double getTemperature() { return temperature; }
        public void setTemperature(Double temperature) { this.temperature = temperature; }
        public boolean isImageInputSupported() { return imageInputSupported; }
        public void setImageInputSupported(boolean imageInputSupported) { this.imageInputSupported = imageInputSupported; }
    }
}
