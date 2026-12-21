package com.mes.workorder.service;

import com.mes.workorder.dto.ShiftDTO;
import com.mes.workorder.dto.WorkCalendarDayDTO;
import com.mes.workorder.entity.Shift;
import com.mes.workorder.entity.WorkCalendarDay;

import java.time.LocalDate;
import java.util.List;

/**
 * 班次与排产工作日历维护。
 */
public interface ShiftCalendarService {

    List<Shift> listShifts();

    Shift createShift(ShiftDTO dto);

    Shift updateShift(Long id, ShiftDTO dto);

    void deleteShift(Long id);

    List<WorkCalendarDay> listCalendar(LocalDate startDate, LocalDate endDate);

    WorkCalendarDay createCalendarDay(WorkCalendarDayDTO dto);

    WorkCalendarDay updateCalendarDay(Long id, WorkCalendarDayDTO dto);

    void deleteCalendarDay(Long id);
}
