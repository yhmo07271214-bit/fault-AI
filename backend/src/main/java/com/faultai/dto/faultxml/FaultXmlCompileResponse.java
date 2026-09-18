package com.faultai.dto.faultxml;

import java.util.List;

public record FaultXmlCompileResponse(String status, String xmlScope, String xml, List<String> issues) {
    public static final String SCOPE = "ISOLATION_MAIN_PROCEDURE";
}
