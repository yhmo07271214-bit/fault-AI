package com.faultai.service.debug;

/** Thread-local bridge so diagnostics do not alter business-service interfaces. */
public final class DebugTraceContext {
    private static final ThreadLocal<DebugTrace> CURRENT = new ThreadLocal<>();
    private DebugTraceContext() {}
    public static void set(DebugTrace trace) { CURRENT.set(trace); }
    public static DebugTrace current() { return CURRENT.get(); }
    public static void clear() { CURRENT.remove(); }
}
