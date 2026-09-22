package com.faultai.service.debug;

/** Request-local observability state kept separate from recognition business data. */
public final class AiTraceContext {
    private static final ThreadLocal<AiTraceRecord> CURRENT = new ThreadLocal<>();
    private AiTraceContext() {}

    public static void set(AiTraceRecord trace) { CURRENT.set(trace); }
    public static AiTraceRecord current() { return CURRENT.get(); }
    public static void clear() { CURRENT.remove(); }
}
