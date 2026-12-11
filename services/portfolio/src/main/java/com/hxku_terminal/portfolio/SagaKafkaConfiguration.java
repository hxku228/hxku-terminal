package com.hxku_terminal.portfolio;

import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
@Profile("demo")
class SagaKafkaConfiguration {
    @Bean
    DefaultErrorHandler sagaErrorHandler() {
        var log = LoggerFactory.getLogger(SagaKafkaConfiguration.class);
        var handler = new DefaultErrorHandler((record, error) -> log.error(
            "Skipping malformed event at {} partition {} offset {}", record.topic(), record.partition(), record.offset(), error),
            new FixedBackOff(2000, FixedBackOff.UNLIMITED_ATTEMPTS));
        handler.addNotRetryableExceptions(IllegalArgumentException.class, SagaEvents.InvalidEvent.class);
        return handler;
    }
}
