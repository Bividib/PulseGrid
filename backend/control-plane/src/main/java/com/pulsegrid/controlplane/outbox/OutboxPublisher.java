package com.pulsegrid.controlplane.outbox;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@ConditionalOnProperty(name = "pulsegrid.outbox.enabled", havingValue = "true")
public class OutboxPublisher {
    private final JdbcTemplate jdbcTemplate;
    private final ObjectProvider<JmsTemplate> jmsTemplateProvider;

    public OutboxPublisher(
            JdbcTemplate jdbcTemplate,
            @Qualifier("topicJmsTemplate") ObjectProvider<JmsTemplate> jmsTemplateProvider
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.jmsTemplateProvider = jmsTemplateProvider;
    }

    @Scheduled(fixedDelayString = "${pulsegrid.outbox.poll-interval-ms:1000}")
    @Transactional
    public void publishPendingBatch() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT id, topic, payload
                FROM outbox_events
                WHERE status = 'PENDING'
                  AND available_at <= now()
                ORDER BY created_at
                LIMIT 500
                FOR UPDATE SKIP LOCKED
                """);

        JmsTemplate jmsTemplate = jmsTemplateProvider.getIfAvailable();
        if (jmsTemplate == null || rows.isEmpty()) {
            return;
        }

        for (Map<String, Object> row : rows) {
            UUID id = (UUID) row.get("id");
            String topic = (String) row.get("topic");
            String payload = String.valueOf(row.get("payload"));

            jmsTemplate.convertAndSend(topic, payload);
            jdbcTemplate.update("""
                    UPDATE outbox_events
                    SET status = 'PUBLISHED', published_at = now(), publish_attempts = publish_attempts + 1
                    WHERE id = ?
                    """, id);
        }
    }
}

