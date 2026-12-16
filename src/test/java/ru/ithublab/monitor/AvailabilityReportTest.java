package ru.ithublab.monitor;

import static org.assertj.core.api.Assertions.assertThat;
import static ru.ithublab.monitor.MonitorStore.Reason.*;
import static ru.ithublab.monitor.MonitorStore.Status.*;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

class AvailabilityReportTest {
    private static final Instant START = Instant.parse("2026-01-01T00:00:00Z");
    private static final Duration MAX_AGE = Duration.ofSeconds(60);

    @Test
    void clipsTheFirstAndLastIntervalsAndGroupsConsecutiveFailures() {
        var report = report(120, sample(-10, UP, OK), sample(20, DOWN, TIMEOUT),
                sample(40, DOWN, HTTP_ERROR), sample(65, UP, OK));
        assertThat(report.upSeconds()).isEqualTo(75);
        assertThat(report.downSeconds()).isEqualTo(45);
        assertThat(report.availabilityPercent()).isEqualTo(62.5);
        assertThat(report.coveragePercent()).isEqualTo(100);
        assertThat(report.outages()).containsExactly(new AvailabilityReport.Outage(
                START.plusSeconds(20), START.plusSeconds(65), 45, List.of(TIMEOUT, HTTP_ERROR)));
    }

    @Test
    void marksGapsWithoutSamplesAsUnknownAndSplitsOutages() {
        var report = report(200, sample(10, DOWN, TIMEOUT), sample(85, DOWN, TIMEOUT));
        assertThat(report.availabilityPercent()).isZero();
        assertThat(report.unknownSeconds()).isEqualTo(80);
        assertThat(report.coveragePercent()).isEqualTo(60);
        assertThat(report.outages()).hasSize(2);
    }

    @Test
    void leavesAvailabilityUndefinedWithoutRecentObservations() {
        var report = report(30, sample(-70, UP, OK));
        assertThat(report.availabilityPercent()).isNull();
        assertThat(report.coveragePercent()).isZero();
        assertThat(report.unknownSeconds()).isEqualTo(30);
        assertThat(report.outages()).isEmpty();
    }

    private AvailabilityReport.Report report(int duration, MonitorStore.Sample... samples) {
        return AvailabilityReport.calculate(1, START, START.plusSeconds(duration), MAX_AGE, List.of(samples));
    }

    private MonitorStore.Sample sample(int second, MonitorStore.Status status, MonitorStore.Reason reason) {
        return new MonitorStore.Sample(START.plusSeconds(second), status, reason);
    }
}
