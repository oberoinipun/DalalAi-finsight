package com.finsight.realtime;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/** Exposes the live-price WebSocket at {@code /ws/prices}. */
@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final LivePriceHandler livePriceHandler;

    public WebSocketConfig(LivePriceHandler livePriceHandler) {
        this.livePriceHandler = livePriceHandler;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(livePriceHandler, "/ws/prices").setAllowedOrigins("*");
    }
}
