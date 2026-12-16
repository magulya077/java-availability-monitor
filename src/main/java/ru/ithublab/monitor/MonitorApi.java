package ru.ithublab.monitor;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(path = "/api/services", produces = MediaType.APPLICATION_JSON_VALUE)
class MonitorApi {
    record ServiceRequest(@NotBlank @Size(max = 120) String name,
                          @NotBlank @Size(max = 1000) String healthUrl) {}

    private final MonitorStore store;
    private final HealthProbe probe;
    private final MonitorApplication.Settings settings;
    private final Clock clock;

    MonitorApi(MonitorStore store, HealthProbe probe, MonitorApplication.Settings settings, Clock clock) {
        this.store = store;
        this.probe = probe;
        this.settings = settings;
        this.clock = clock;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<MonitorStore.Service> addService(@Valid @RequestBody ServiceRequest request) {
        String healthUrl;
        try {
            healthUrl = probe.requireAllowed(request.healthUrl());
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage());
        }

        try {
            var service = store.add(request.name().trim(), healthUrl);
            return ResponseEntity.created(URI.create("/api/services/" + service.id())).body(service);
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The service name or URL already exists");
        }
    }

    @GetMapping
    List<MonitorStore.Service> listServices() {
        return store.services();
    }

    @GetMapping("/{id}")
    MonitorStore.Service service(@PathVariable long id) {
        return store.service(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Service not found"));
    }

    @GetMapping("/{id}/availability")
    AvailabilityReport.Report availability(@PathVariable long id,
                                           @RequestParam Instant from, @RequestParam Instant to) {
        if (!from.isBefore(to) || to.isAfter(clock.instant()) || Duration.between(from, to).compareTo(Duration.ofDays(31)) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use a past interval up to 31 days");
        }
        if (!store.exists(id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Service not found");

        return AvailabilityReport.calculate(id, from, to, settings.maxSampleAge(), store.samples(id, from, to));
    }
}
