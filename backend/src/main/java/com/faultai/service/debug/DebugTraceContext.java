package com.faultai.service.debug;

/** Thread-local bridge so diagnostics do not alter business-service interfaces. */
public final class DebugTraceContext {
    private static final ThreadLocal<DebugTrace> CURRENT = new ThreadLocal<>();
    private static final ThreadLocal<RecognitionTimingCollector> TIMING = new ThreadLocal<>();
    private DebugTraceContext() {}
    public static void set(DebugTrace trace) { CURRENT.set(trace); }
    public static DebugTrace current() { return CURRENT.get(); }
    public static void setTiming(RecognitionTimingCollector timing) { TIMING.set(timing); }
    public static RecognitionTimingCollector timing() { return TIMING.get(); }
    public static void clear() { CURRENT.remove(); TIMING.remove(); }
}
