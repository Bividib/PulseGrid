package com.pulsegrid.controlplane.config;

import com.solacesystems.jms.SolConnectionFactory;
import com.solacesystems.jms.SolConnectionFactoryImpl;
import jakarta.jms.ConnectionFactory;
import jakarta.jms.DeliveryMode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jms.annotation.EnableJms;
import org.springframework.jms.config.DefaultJmsListenerContainerFactory;
import org.springframework.jms.listener.DefaultMessageListenerContainer;
import org.springframework.jms.connection.CachingConnectionFactory;
import org.springframework.jms.core.JmsTemplate;
import com.pulsegrid.common.messaging.SafeJmsListenerErrorHandler;

@Configuration
@EnableJms
@ConditionalOnProperty(name = "pulsegrid.messaging.jms-enabled", havingValue = "true")
public class JmsMessagingConfig {

    @Bean
    public SolConnectionFactory solaceConnectionFactory(
            @Value("${pulsegrid.messaging.solace.host}") String host,
            @Value("${pulsegrid.messaging.solace.vpn}") String vpn,
            @Value("${pulsegrid.messaging.solace.username}") String username,
            @Value("${pulsegrid.messaging.solace.password}") String password
    ) {
        SolConnectionFactory connectionFactory = new SolConnectionFactoryImpl();
        connectionFactory.setHost(host);
        connectionFactory.setVPN(vpn);
        connectionFactory.setUsername(username);
        connectionFactory.setPassword(password);
        connectionFactory.setConnectRetries(10);
        connectionFactory.setConnectRetriesPerHost(10);
        connectionFactory.setReconnectRetries(-1);
        connectionFactory.setReconnectRetryWaitInMillis(3000);
        connectionFactory.setRespectTTL(true);
        // Queue browsing completes asynchronously in the Solace provider. A bounded
        // timeout lets the management API receive the full browse snapshot instead
        // of observing an empty enumeration immediately after the flow starts.
        connectionFactory.setBrowserTimeoutInMS(3000);
        connectionFactory.setDirectTransport(false);
        return connectionFactory;
    }

    @Bean(destroyMethod = "destroy")
    @Primary
    public CachingConnectionFactory jmsPublisherConnectionFactory(
            @Qualifier("solaceConnectionFactory") ConnectionFactory connectionFactory
    ) {
        CachingConnectionFactory cachingConnectionFactory = new CachingConnectionFactory(connectionFactory);
        cachingConnectionFactory.setReconnectOnException(true);
        cachingConnectionFactory.setSessionCacheSize(8);
        return cachingConnectionFactory;
    }

    @Bean
    public DefaultJmsListenerContainerFactory jmsListenerContainerFactory(
            @Qualifier("solaceConnectionFactory") ConnectionFactory connectionFactory
    ) {
        DefaultJmsListenerContainerFactory factory = new DefaultJmsListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setPubSubDomain(false);
        factory.setSessionTransacted(true);
        factory.setConcurrency("1-3");
        // Keep the transacted Solace consumers alive between receive cycles. Without an
        // explicit cache level Spring repeatedly disconnects otherwise-idle consumers.
        factory.setCacheLevel(DefaultMessageListenerContainer.CACHE_CONSUMER);
        factory.setRecoveryInterval(5000L);
        factory.setErrorHandler(new SafeJmsListenerErrorHandler());
        return factory;
    }

    @Bean("topicJmsTemplate")
    public JmsTemplate topicJmsTemplate(
            @Qualifier("jmsPublisherConnectionFactory") ConnectionFactory connectionFactory
    ) {
        JmsTemplate template = new JmsTemplate(connectionFactory);
        template.setPubSubDomain(true);
        template.setExplicitQosEnabled(true);
        template.setDeliveryMode(DeliveryMode.PERSISTENT);
        return template;
    }
}
