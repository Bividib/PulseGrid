package com.pulsegrid.controlplane.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.jms.annotation.EnableJms;

@Configuration
@EnableJms
@ConditionalOnProperty(name = "pulsegrid.messaging.jms-enabled", havingValue = "true")
public class JmsMessagingConfig {
}

