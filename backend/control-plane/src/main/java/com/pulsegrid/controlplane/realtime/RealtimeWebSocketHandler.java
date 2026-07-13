package com.pulsegrid.controlplane.realtime;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import com.pulsegrid.controlplane.auth.PulseGridPrincipal;
import org.springframework.security.core.Authentication;
import com.pulsegrid.controlplane.observability.PulseGridTransitionMetrics;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RealtimeWebSocketHandler extends TextWebSocketHandler {
    private final ConcurrentHashMap<UUID, Set<WebSocketSession>> sessionsByUser = new ConcurrentHashMap<>();
    private final PulseGridTransitionMetrics metrics;

    public RealtimeWebSocketHandler(PulseGridTransitionMetrics metrics) {
        this.metrics = metrics;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        UUID userId = userId(session);
        if (userId == null) {
            session.close(org.springframework.web.socket.CloseStatus.POLICY_VIOLATION);
            return;
        }
        boolean added = sessionsByUser.computeIfAbsent(userId, ignored -> ConcurrentHashMap.newKeySet())
                .add(new ConcurrentWebSocketSessionDecorator(session, 5_000, 64 * 1024));
        if (added) {
            metrics.realtimeSessionOpened();
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, org.springframework.web.socket.CloseStatus status) {
        removeSession(session.getId());
    }

    public void sendToUser(UUID userId, String payload) {
        Set<WebSocketSession> sessions = sessionsByUser.get(userId);
        if (sessions == null) return;
        for (WebSocketSession session : Set.copyOf(sessions)) {
            if (!session.isOpen()) {
                removeSession(session.getId());
            } else {
                send(session, payload);
            }
        }
        if (sessions.isEmpty()) sessionsByUser.remove(userId, sessions);
    }

    private void send(WebSocketSession session, String payload) {
        try {
            session.sendMessage(new TextMessage(payload));
        } catch (Exception ignored) {
            metrics.realtimeDeliveryFailed();
            removeSession(session.getId());
        }
    }

    private void removeSession(String sessionId) {
        int removed = 0;
        for (Set<WebSocketSession> sessions : sessionsByUser.values()) {
            int before = sessions.size();
            sessions.removeIf(candidate -> candidate.getId().equals(sessionId));
            removed += before - sessions.size();
        }
        sessionsByUser.entrySet().removeIf(entry -> entry.getValue().isEmpty());
        for (int index = 0; index < removed; index++) {
            metrics.realtimeSessionClosed();
        }
    }

    private UUID userId(WebSocketSession session) {
        if (session.getPrincipal() instanceof Authentication authentication
                && authentication.getPrincipal() instanceof PulseGridPrincipal principal) return principal.userId();
        return null;
    }
}
