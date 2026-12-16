package ru.ithublab.monitor;

import java.time.Clock;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class PollScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(PollScheduler.class);
    private final MonitorStore store;
    private final HealthProbe probe;
    private final Clock clock;

    PollScheduler(MonitorStore store, HealthProbe probe, Clock clock) {
        this.store = store;
        this.probe = probe;
        this.clock = clock;
    }

    @Scheduled(cron = "${monitor.cron}", zone = "UTC")
    void poll() {
        try (var workers = Executors.newFixedThreadPool(8)) {
            for (var service : store.services()) {
                workers.execute(() -> {
                    try {
                        var result = probe.check(service.healthUrl());
                        store.save(service.id(), clock.instant(), result);
                    } catch (RuntimeException ex) {
                        LOG.error("Could not save an observation for service {}", service.id(), ex);
                    }
                });
            }
        }
    }
}
