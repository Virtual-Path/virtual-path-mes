package com.mes.dashboard.dto;

import lombok.Data;

import java.time.LocalTime;

/**
 * Minimal shift reference used for OEE/report drill-down grouping.
 */
@Data
public class ShiftRef {
    private String shiftCode;
    private String shiftName;
    private LocalTime startTime;
    private LocalTime endTime;
}
