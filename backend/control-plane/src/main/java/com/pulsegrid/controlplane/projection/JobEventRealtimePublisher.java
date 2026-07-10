package com.pulsegrid.controlplane.projection;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.pulsegrid.controlplane.realtime.RealtimeWebSocketHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@Component
public class JobEventRealtimePublisher {
    private static final Logger log = LoggerFactory.getLogger(JobEventRealtimePublisher.class);
    private static final int BATCH_LIMIT = 100;

    private final JobEventProjectionRepository repository;
    private final UiProjectionService projectionService;
    private final RealtimeWebSocketHandler webSocketHandler;
    private final ObjectMapper objectMapper;
    private final AtomicBoolean initialized = new AtomicBoolean(false);
    private final AtomicReference<JobEventCursor> cursor = new AtomicReference<>();

    public JobEventRealtimePublisher(
            JobEventProjectionRepository repository,
            UiProjectionService projectionService,
            RealtimeWebSocketHandler webSocketHandler,
            ObjectMapper objectMapper
    ) {
        this.repository = repository;
        this.projectionService = projectionService;
        this.webSocketHandler = webSocketHandler;
        this.objectMapper = objectMapper;
    }

    @Scheduled(fixedDelayString = "${pulsegrid.realtime.poll-interval-ms:1000}")
    public void publishNewEvents() {
        if (!initialized.get() && initialized.compareAndSet(false, true)) {
            Optional<JobEventCursor> latest = repository.latestCursor();
            latest.ifPresent(cursor::set);
            return;
        }

        List<JobEventProjectionRow> rows = repository.findAfter(cursor.get(), BATCH_LIMIT);
        for (JobEventProjectionRow row : rows) {
            if (!broadcast(row)) {
                return;
            }
            cursor.set(row.cursor());
        }
    }

    private boolean broadcast(JobEventProjectionRow row) {
        try {
            webSocketHandler.broadcast(objectMapper.writeValueAsString(projectionService.toUiEvent(row)));
            return true;
        } catch (JsonProcessingException ex) {
            log.warn("Failed to serialize UI realtime event {}.", row.eventId(), ex);
            return false;
        } catch (RuntimeException ex) {
            log.warn("Failed to broadcast UI realtime event {}.", row.eventId(), ex);
            return false;
        }
    }
}
