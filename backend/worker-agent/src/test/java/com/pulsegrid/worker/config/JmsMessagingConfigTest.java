package com.pulsegrid.worker.config;

import jakarta.jms.ConnectionFactory;
import jakarta.jms.DeliveryMode;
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
    void heartbeatTemplateIsNonPersistentAndShortLived() {
        ConnectionFactory nativeConnectionFactory = mock(ConnectionFactory.class);
        CachingConnectionFactory cached = config.jmsPublisherConnectionFactory(nativeConnectionFactory);

        var template = config.heartbeatJmsTemplate(cached, 10_000L);

        assertThat(template.isPubSubDomain()).isTrue();
        assertThat(template.isExplicitQosEnabled()).isTrue();
        assertThat(template.getDeliveryMode()).isEqualTo(DeliveryMode.NON_PERSISTENT);
        assertThat(template.getTimeToLive()).isEqualTo(10_000L);
    }

    @Test
    void listenerFactoryUsesATransactionManagerAndSafeErrorHandler() {
        ConnectionFactory nativeConnectionFactory = mock(ConnectionFactory.class);
        CachingConnectionFactory cached = config.jmsPublisherConnectionFactory(nativeConnectionFactory);
        var transactionManager = config.jmsTransactionManager(cached);
        var factory = config.jmsListenerContainerFactory(cached, transactionManager);

        assertThat(ReflectionTestUtils.getField(factory, "errorHandler"))
                .isInstanceOf(com.pulsegrid.common.messaging.SafeJmsListenerErrorHandler.class);
        assertThat(ReflectionTestUtils.getField(factory, "transactionManager")).isSameAs(transactionManager);
        assertThat(transactionManager.getConnectionFactory()).isSameAs(cached);
        assertThat(ReflectionTestUtils.getField(factory, "connectionFactory")).isSameAs(cached);
        assertThat(ReflectionTestUtils.getField(factory, "cacheLevel"))
                .isEqualTo(DefaultMessageListenerContainer.CACHE_CONSUMER);
    }
}
