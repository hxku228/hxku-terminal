package com.hxku_terminal.marketdata;

import javax.sql.DataSource;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

@Configuration
@Profile("demo")
public class DemoDataConfiguration {
    @Bean
    ApplicationRunner demoData(DataSource dataSource) {
        return args -> new ResourceDatabasePopulator(new ClassPathResource("demo-data.sql")).execute(dataSource);
    }
}
