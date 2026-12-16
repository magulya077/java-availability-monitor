package ru.ithublab.monitor;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

class AvailabilityReport {
    record Outage(Instant from, Instant to, double durationSeconds, List<MonitorStore.Reason> reasons) {}
    record Report(long serviceId, Instant from, Instant to, Double availabilityPercent,
                  double coveragePercent, double upSeconds, double downSeconds,
                  double unknownSeconds, List<Outage> outages) {}

    static Report calculate(long id, Instant from, Instant to, Duration maxAge, List<MonitorStore.Sample> samples) {
        var outages = new ArrayList<Outage>();
        var reasons = new LinkedHashSet<MonitorStore.Reason>();
        Instant outageStart = null;
        Instant outageEnd = null;
        long up = 0;
        long down = 0;
        for (int i = 0; i < samples.size(); i++) {
            var sample = samples.get(i);
            Instant start = sample.checkedAt().isAfter(from) ? sample.checkedAt() : from;
            Instant next = i + 1 < samples.size() ? samples.get(i + 1).checkedAt() : to;
            Instant expiry = sample.checkedAt().plus(maxAge);
            Instant end = next.isBefore(expiry) ? next : expiry;
            if (end.isAfter(to)) end = to;
            if (!start.isBefore(end)) continue;

            long elapsed = Duration.between(start, end).toNanos();
            boolean unavailable = sample.status() == MonitorStore.Status.DOWN;
            if (outageEnd != null && (!unavailable || !outageEnd.equals(start))) {
                outages.add(outage(outageStart, outageEnd, reasons));
                outageStart = null;
                outageEnd = null;
                reasons.clear();
            }
            if (unavailable) {
                down += elapsed;
                if (outageStart == null) outageStart = start;
                outageEnd = end;
                reasons.add(sample.reason());
            } else {
                up += elapsed;
            }
        }
        if (outageEnd != null) outages.add(outage(outageStart, outageEnd, reasons));

        long total = Duration.between(from, to).toNanos();
        long known = up + down;
        return new Report(id, from, to, known == 0 ? null : percent(up, known),
                percent(known, total), seconds(up), seconds(down), seconds(total - known), List.copyOf(outages));
    }

    private static Outage outage(Instant from, Instant to, LinkedHashSet<MonitorStore.Reason> reasons) {
        return new Outage(from, to, seconds(Duration.between(from, to).toNanos()), List.copyOf(reasons));
    }

    private static double seconds(long nanos) {
        return nanos / 1_000_000_000.0;
    }

    private static double percent(long part, long total) {
        return Math.round(10000.0 * part / total) / 100.0;
    }
}
