package com.finsight.progress;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * Thin helper the pipeline uses to broadcast progress. Decouples agents from the SSE
 * transport — they just call {@code progress.stage(...)} / {@code progress.company(...)}.
 */
@Component
public class ProgressPublisher {

    private final ApplicationEventPublisher publisher;

    public ProgressPublisher(ApplicationEventPublisher publisher) {
        this.publisher = publisher;
    }

    private void emit(String type, String stage, String symbol, String message, int percent) {
        publisher.publishEvent(new PipelineProgressEvent(
                type, stage, symbol, message, percent, System.currentTimeMillis()));
    }

    public void stage(String stage, String message, int percent) {
        emit("stage", stage, null, message, percent);
    }

    public void company(String stage, String symbol, String message) {
        emit("company", stage, symbol, message, -1);
    }

    public void alert(String symbol, String message) {
        emit("alert", "Alert Agent", symbol, message, -1);
    }

    public void done(String message) {
        emit("done", "Done", null, message, 100);
    }

    public void error(String message) {
        emit("error", "Failed", null, message, -1);
    }
}
