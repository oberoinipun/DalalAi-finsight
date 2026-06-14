package com.finsight.progress;

/**
 * A real-time progress signal emitted by the pipeline and streamed to the dashboard via SSE.
 *
 * @param type    one of: stage | company | alert | done | error
 * @param stage   which agent/stage produced it (e.g. "Data Collector")
 * @param symbol  the company involved, or null
 * @param message human-readable line for the live feed
 * @param percent overall progress 0-100, or -1 if not applicable
 * @param ts      epoch millis
 */
public record PipelineProgressEvent(
        String type,
        String stage,
        String symbol,
        String message,
        int percent,
        long ts
) {}
