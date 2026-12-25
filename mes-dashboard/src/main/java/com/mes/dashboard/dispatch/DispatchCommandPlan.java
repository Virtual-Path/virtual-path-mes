package com.mes.dashboard.dispatch;

/**
 * One planned device write derived deterministically from a scenario station.
 *
 * @param deviceId   target device id (station tag {@code device:<id>} or default)
 * @param address    point address, e.g. {@code holding:40001}
 * @param dataType   gateway data type, e.g. {@code UInt16}
 * @param valueText  resolved value formatted for the data type
 * @param parameter  documented parameter name (cycleTimeMeanSec / setupSec / scrapRateBp / orderQty)
 * @param stationId  originating station id
 */
public record DispatchCommandPlan(
        String deviceId,
        String address,
        String dataType,
        String valueText,
        String parameter,
        String stationId) {
}
