package com.musecafe.common;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Objects;

/**
 * Immutable half-open period [start, end) used by reservations, events and shifts (UML D1, value object).
 */
public final class TimeRange {

    private final LocalDateTime start;
    private final LocalDateTime end;

    /** @throws ValidationException unless end is after start */
    public TimeRange(LocalDateTime start, LocalDateTime end) {
        this.start = Objects.requireNonNull(start, "start");
        this.end = Objects.requireNonNull(end, "end");
        if (!end.isAfter(start)) {
            throw new ValidationException("TimeRange end must be after start");
        }
    }

    /** Half-open overlap: this.start &lt; other.end AND other.start &lt; this.end. */
    public boolean overlaps(TimeRange other) {
        return start.isBefore(other.end) && other.start.isBefore(end);
    }

    public boolean contains(LocalDateTime moment) {
        return !moment.isBefore(start) && moment.isBefore(end);
    }

    public long getDurationMinutes() {
        return Duration.between(start, end).toMinutes();
    }

    public LocalDateTime getStart() {
        return start;
    }

    public LocalDateTime getEnd() {
        return end;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof TimeRange)) {
            return false;
        }
        TimeRange that = (TimeRange) other;
        return start.equals(that.start) && end.equals(that.end);
    }

    @Override
    public int hashCode() {
        return Objects.hash(start, end);
    }
}
