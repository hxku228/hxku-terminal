package com.hxku_terminal.gateway;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("gateway.upstream")
record UpstreamServices(URI marketData, URI analyzer, URI tracking, URI trading, URI portfolio) {}
