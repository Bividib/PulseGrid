package com.pulsegrid.controlplane.config;

import jakarta.jms.ConnectionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.jms.connection.CachingConnectionFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class JmsMessagingConfigTest {

    private final JmsMessagingConfig config = new JmsMessagingConfig();

    @Test
    void publisherTemplateReusesACachedConnection() {
        ConnectionFactory nativeConnectionFactory = mock(ConnectionFactory.class);
        CachingConnectionFactory cached = config.jmsPublisherConnectionFactory(nativeConnectionFactory);

        assertThat(cached.getTargetConnectionFactory()).isSameAs(nativeConnectionFactory);
        assertThat(config.topicJmsTemplate(cached).getConnectionFactory()).isSameAs(cached);
    }
}
