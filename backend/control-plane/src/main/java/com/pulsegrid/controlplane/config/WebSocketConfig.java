package com.pulsegrid.controlplane.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.beans.factory.annotation.Value;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {
    private final org.springframework.web.socket.WebSocketHandler realtimeWebSocketHandler;
    private final String[] allowedOrigins;

    public WebSocketConfig(org.springframework.web.socket.WebSocketHandler realtimeWebSocketHandler,
                           @Value("${pulsegrid.security.allowed-origins:http://localhost:5173}") String allowedOrigins) {
        this.realtimeWebSocketHandler = realtimeWebSocketHandler;
        this.allowedOrigins = java.util.Arrays.stream(allowedOrigins.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toArray(String[]::new);
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(realtimeWebSocketHandler, "/ws").setAllowedOrigins(allowedOrigins);
    }
}
