package com.pulsegrid.worker.config;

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
import org.springframework.jms.connection.JmsTransactionManager;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.transaction.PlatformTransactionManager;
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
        cachingConnectionFactory.setSessionCacheSize(4);
        return cachingConnectionFactory;
    }

    @Bean
    public JmsTransactionManager jmsTransactionManager(
            @Qualifier("jmsPublisherConnectionFactory") ConnectionFactory connectionFactory
    ) {
        return new JmsTransactionManager(connectionFactory);
    }

    @Bean
    public DefaultJmsListenerContainerFactory jmsListenerContainerFactory(
            @Qualifier("jmsPublisherConnectionFactory") ConnectionFactory connectionFactory,
            @Qualifier("jmsTransactionManager") PlatformTransactionManager transactionManager
    ) {
        DefaultJmsListenerContainerFactory factory = new DefaultJmsListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setPubSubDomain(false);
        factory.setTransactionManager(transactionManager);
        factory.setConcurrency("1");
        // A transaction manager makes Spring default to CACHE_NONE. That is appropriate for
        // externally managed XA transactions, but not for this local JMS transaction manager:
        // it would open and close a Solace consumer on every one-second receive cycle.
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

    @Bean("heartbeatJmsTemplate")
    public JmsTemplate heartbeatJmsTemplate(
            @Qualifier("jmsPublisherConnectionFactory") ConnectionFactory connectionFactory,
            @Value("${pulsegrid.worker.heartbeat-time-to-live-ms:10000}") long timeToLiveMs
    ) {
        JmsTemplate template = new JmsTemplate(connectionFactory);
        template.setPubSubDomain(true);
        template.setExplicitQosEnabled(true);
        template.setDeliveryMode(DeliveryMode.NON_PERSISTENT);
        template.setTimeToLive(timeToLiveMs);
        return template;
    }

}
