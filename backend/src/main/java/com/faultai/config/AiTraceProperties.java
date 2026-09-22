package com.faultai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Local diagnostic switches. They do not alter the AI request or recognition behavior. */
@ConfigurationProperties(prefix = "ai.trace")
public class AiTraceProperties {
    private boolean enabled = true;
    private boolean rawEnabled = true;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public boolean isRawEnabled() { return rawEnabled; }
    public void setRawEnabled(boolean rawEnabled) { this.rawEnabled = rawEnabled; }
}
