package com.hxku_terminal.analyzer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
class MarketEventHandling {
    private static final Logger log = LoggerFactory.getLogger(MarketEventHandling.class);

    @Bean
    DefaultErrorHandler marketEventErrorHandler() {
        var handler = new DefaultErrorHandler((record, error) ->
            log.error("Analyzer skipped invalid event at {} partition {} offset {}",
                record.topic(), record.partition(), record.offset(), error),
            new FixedBackOff(2000, FixedBackOff.UNLIMITED_ATTEMPTS));
        handler.addNotRetryableExceptions(MarketEventListener.InvalidMarketEvent.class);
        return handler;
    }
}
