package ru.ithublab.monitor;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(MonitorApplication.Settings.class)
public class MonitorApplication {
    public static void main(String[] args) {
        SpringApplication.run(MonitorApplication.class, args);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @ConfigurationProperties("monitor")
    record Settings(Duration maxSampleAge, List<String> allowedUrls,
                    String adminUser, String adminPassword, String readerUser, String readerPassword) {
        Settings {
            if (maxSampleAge == null || maxSampleAge.isZero() || maxSampleAge.isNegative()) {
                throw new IllegalArgumentException("MONITOR_MAX_SAMPLE_AGE must be positive");
            }
        }
    }
}
