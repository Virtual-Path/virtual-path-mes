package com.mes.workorder.service.impl;

import com.mes.common.exception.BizException;
import com.mes.workorder.dto.ShiftDTO;
import com.mes.workorder.dto.WorkCalendarDayDTO;
import com.mes.workorder.entity.Shift;
import com.mes.workorder.entity.WorkCalendarDay;
import com.mes.workorder.mapper.ShiftMapper;
import com.mes.workorder.mapper.WorkCalendarMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ShiftCalendarServiceImplTest {

    @Mock
    private ShiftMapper shiftMapper;
    @Mock
    private WorkCalendarMapper workCalendarMapper;
    @InjectMocks
    private ShiftCalendarServiceImpl service;

    @Test
    void createShiftNormalizesCodeAndDefaultsWorkFlag() {
        ShiftDTO dto = new ShiftDTO();
        dto.setShiftCode(" day_a ");
        dto.setShiftName(" Day Shift ");
        dto.setStartTime(LocalTime.of(8, 0));
        dto.setEndTime(LocalTime.of(18, 0));
        when(shiftMapper.selectCount(any())).thenReturn(0L);
        when(shiftMapper.insert(any(Shift.class))).thenReturn(1);

        Shift created = service.createShift(dto);

        ArgumentCaptor<Shift> captor = ArgumentCaptor.forClass(Shift.class);
        verify(shiftMapper).insert(captor.capture());
        Shift saved = captor.getValue();
        assertEquals("DAY_A", saved.getShiftCode());
        assertEquals("Day Shift", saved.getShiftName());
        assertEquals(1, saved.getIsWork());
        assertNotNull(saved.getCreateTime());
        assertNotNull(created.getShiftName());
    }

    @Test
    void createShiftRejectsDuplicateCode() {
        ShiftDTO dto = new ShiftDTO();
        dto.setShiftCode("day");
        dto.setShiftName("Day");
        dto.setStartTime(LocalTime.of(8, 0));
        dto.setEndTime(LocalTime.of(18, 0));
        when(shiftMapper.selectCount(any())).thenReturn(1L);

        BizException ex = assertThrows(BizException.class, () -> service.createShift(dto));
        assertTrue(ex.getMessage().contains("已存在"));
        verify(shiftMapper, never()).insert(any(Shift.class));
    }

    @Test
    void createShiftRejectsZeroLengthWindow() {
        ShiftDTO dto = new ShiftDTO();
        dto.setShiftCode("EVENING");
        dto.setShiftName("Evening");
        dto.setStartTime(LocalTime.of(20, 0));
        dto.setEndTime(LocalTime.of(20, 0));

        BizException ex = assertThrows(BizException.class, () -> service.createShift(dto));
        assertTrue(ex.getMessage().contains("不能相同"));
    }

    @Test
    void createShiftAllowsOvernightWindow() {
        ShiftDTO dto = new ShiftDTO();
        dto.setShiftCode("night");
        dto.setShiftName("Night");
        dto.setStartTime(LocalTime.of(20, 0));
        dto.setEndTime(LocalTime.of(6, 0));
        dto.setIsWork(1);
        when(shiftMapper.selectCount(any())).thenReturn(0L);
        when(shiftMapper.insert(any(Shift.class))).thenReturn(1);

        Shift created = service.createShift(dto);

        assertEquals("NIGHT", created.getShiftCode());
        assertTrue(created.getEndTime().isBefore(created.getStartTime()));
    }

    @Test
    void deleteLastWorkingShiftIsBlocked() {
        Shift shift = new Shift();
        shift.setId(1L);
        shift.setShiftCode("DAY");
        shift.setIsWork(1);
        when(shiftMapper.selectById(1L)).thenReturn(shift);
        when(shiftMapper.selectCount(any())).thenReturn(0L);

        BizException ex = assertThrows(BizException.class, () -> service.deleteShift(1L));
        assertTrue(ex.getMessage().contains("至少需要保留一个"));
        verify(shiftMapper, never()).deleteById(1L);
    }

    @Test
    void calendarRejectsDuplicateDateAndInvalidRange() {
        WorkCalendarDayDTO dto = new WorkCalendarDayDTO();
        dto.setWorkDate(LocalDate.of(2026, 10, 1));
        dto.setIsWorkday(0);
        when(workCalendarMapper.selectCount(any())).thenReturn(1L);

        BizException duplicate = assertThrows(BizException.class, () -> service.createCalendarDay(dto));
        assertTrue(duplicate.getMessage().contains("已存在"));

        BizException range = assertThrows(BizException.class,
                () -> service.listCalendar(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 10, 1)));
        assertTrue(range.getMessage().contains("结束日期"));
    }

    @Test
    void createCalendarDayTrimsRemarkAndDefaultsWorkday() {
        WorkCalendarDayDTO dto = new WorkCalendarDayDTO();
        dto.setWorkDate(LocalDate.of(2026, 10, 1));
        dto.setRemark("  National Day  ");
        when(workCalendarMapper.selectCount(any())).thenReturn(0L);
        when(workCalendarMapper.insert(any(WorkCalendarDay.class))).thenReturn(1);

        WorkCalendarDay created = service.createCalendarDay(dto);

        assertEquals(1, created.getIsWorkday());
        assertEquals("National Day", created.getRemark());
        verify(workCalendarMapper).insert(any(WorkCalendarDay.class));
    }
}
