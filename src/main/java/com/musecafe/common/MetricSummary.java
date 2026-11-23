package com.musecafe.common;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Neutral, read-only reporting payload (UML D1, value object).
 * Metric keys are strings (limitation L7); key constants belong in each service interface.
 */
public final class MetricSummary {

    private final String source;
    private final LocalDate startDate;
    private final LocalDate endDate;
    private final Map<String, BigDecimal> metrics;

    public MetricSummary(String source, LocalDate startDate, LocalDate endDate, Map<String, BigDecimal> metrics) {
        this.source = Objects.requireNonNull(source, "source");
        this.startDate = Objects.requireNonNull(startDate, "startDate");
        this.endDate = Objects.requireNonNull(endDate, "endDate");
        this.metrics = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(metrics, "metrics")));
    }

    /** @return the metric value, or ZERO if the key is absent */
    public BigDecimal getMetric(String key) {
        return metrics.getOrDefault(key, BigDecimal.ZERO);
    }

    public Map<String, BigDecimal> getMetrics() {
        return metrics;
    }

    public String getSource() {
        return source;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }
}
