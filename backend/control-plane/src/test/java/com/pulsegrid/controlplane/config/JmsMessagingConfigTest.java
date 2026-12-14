package com.pulsegrid.controlplane.config;

import jakarta.jms.ConnectionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.jms.connection.CachingConnectionFactory;
import org.springframework.jms.listener.DefaultMessageListenerContainer;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class JmsMessagingConfigTest {

    private final JmsMessagingConfig config = new JmsMessagingConfig();

    @Test
    void solaceFactoryUsesGuaranteedTransportForTransactedConsumers() {
        var factory = config.solaceConnectionFactory("tcp://localhost:55555", "pulsegrid", "user", "password");

        assertThat(factory.getDirectTransport()).isFalse();
    }

    @Test
    void publisherTemplateReusesACachedConnection() {
        ConnectionFactory nativeConnectionFactory = mock(ConnectionFactory.class);
        CachingConnectionFactory cached = config.jmsPublisherConnectionFactory(nativeConnectionFactory);

        assertThat(cached.getTargetConnectionFactory()).isSameAs(nativeConnectionFactory);
        assertThat(config.topicJmsTemplate(cached).getConnectionFactory()).isSameAs(cached);
    }

    @Test
    void listenerFactoryHasSafeErrorHandler() {
        var factory = config.jmsListenerContainerFactory(mock(ConnectionFactory.class));

        assertThat(ReflectionTestUtils.getField(factory, "errorHandler"))
                .isInstanceOf(com.pulsegrid.common.messaging.SafeJmsListenerErrorHandler.class);
        assertThat(ReflectionTestUtils.getField(factory, "sessionTransacted")).isEqualTo(true);
        assertThat(ReflectionTestUtils.getField(factory, "cacheLevel"))
                .isEqualTo(DefaultMessageListenerContainer.CACHE_CONSUMER);
    }
}
