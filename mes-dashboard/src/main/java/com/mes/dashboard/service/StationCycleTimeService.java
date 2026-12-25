package com.mes.dashboard.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Actual station cycle-time source used by simulation calibration (M5).
 *
 * <p>The production implementation reads InfluxDB measurement {@code station_cycle_time}
 * (tag {@code station_id}, field {@code cycle_time} in seconds). Gracefully disabled when
 * InfluxDB is not configured.</p>
 */
public interface StationCycleTimeService {

    /** Whether the underlying time-series store is configured. */
    boolean isEnabled();

    /**
     * Query measured cycle times (seconds) for a station within {@code [from, to)}.
     *
     * @param window optional aggregation window; when set, raw samples are averaged per window
     *               bucket (chronological order). {@code null} returns raw samples.
     * @throws IllegalArgumentException for invalid station id / range / window
     * @throws IllegalStateException    when the time-series query fails
     */
    List<Double> queryCycleTimes(String stationId, Instant from, Instant to, Duration window);
}
