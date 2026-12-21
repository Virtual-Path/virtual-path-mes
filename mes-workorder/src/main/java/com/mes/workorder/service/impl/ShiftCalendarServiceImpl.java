package com.mes.workorder.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mes.common.exception.BizException;
import com.mes.workorder.dto.ShiftDTO;
import com.mes.workorder.dto.WorkCalendarDayDTO;
import com.mes.workorder.entity.Shift;
import com.mes.workorder.entity.WorkCalendarDay;
import com.mes.workorder.mapper.ShiftMapper;
import com.mes.workorder.mapper.WorkCalendarMapper;
import com.mes.workorder.service.ShiftCalendarService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * 班次与排产工作日历维护实现。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ShiftCalendarServiceImpl implements ShiftCalendarService {

    private final ShiftMapper shiftMapper;
    private final WorkCalendarMapper workCalendarMapper;

    // ==================== Shift ====================

    @Override
    public List<Shift> listShifts() {
        return shiftMapper.selectList(new LambdaQueryWrapper<Shift>()
                .orderByAsc(Shift::getStartTime)
                .orderByAsc(Shift::getId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Shift createShift(ShiftDTO dto) {
        String code = normalizeShiftCode(dto);
        validateShift(dto, code);
        ensureUniqueShiftCode(code, null);

        Shift shift = new Shift();
        applyShift(shift, dto, code);
        LocalDateTime now = LocalDateTime.now();
        shift.setCreateTime(now);
        shift.setUpdateTime(now);
        shiftMapper.insert(shift);
        log.info("Shift created: id={}, code={}", shift.getId(), code);
        return shift;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Shift updateShift(Long id, ShiftDTO dto) {
        Shift existing = requireShift(id);
        String code = normalizeShiftCode(dto);
        validateShift(dto, code);
        ensureUniqueShiftCode(code, id);
        applyShift(existing, dto, code);
        existing.setUpdateTime(LocalDateTime.now());
        shiftMapper.updateById(existing);
        log.info("Shift updated: id={}, code={}", id, code);
        return existing;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteShift(Long id) {
        Shift existing = requireShift(id);
        if (existing.getIsWork() != null && existing.getIsWork() == 1) {
            Long remaining = shiftMapper.selectCount(new LambdaQueryWrapper<Shift>()
                    .eq(Shift::getIsWork, 1)
                    .ne(Shift::getId, id));
            if (remaining == null || remaining == 0) {
                throw new BizException(400, "至少需要保留一个可用于排产的班次");
            }
        }
        shiftMapper.deleteById(id);
        log.info("Shift deleted: id={}, code={}", id, existing.getShiftCode());
    }

    private Shift requireShift(Long id) {
        if (id == null) {
            throw new BizException(400, "班次ID不能为空");
        }
        Shift shift = shiftMapper.selectById(id);
        if (shift == null) {
            throw new BizException(404, "班次不存在: id=" + id);
        }
        return shift;
    }

    private String normalizeShiftCode(ShiftDTO dto) {
        if (dto == null) {
            throw new BizException(400, "班次信息不能为空");
        }
        String raw = dto.getShiftCode() == null ? "" : dto.getShiftCode().trim();
        if (raw.isEmpty()) {
            throw new BizException(400, "班次编码不能为空");
        }
        if (raw.length() > 20) {
            throw new BizException(400, "班次编码长度不能超过20个字符");
        }
        if (!raw.matches("^[A-Za-z0-9_-]+$")) {
            throw new BizException(400, "班次编码仅允许字母、数字、下划线与连字符");
        }
        return raw.toUpperCase(Locale.ROOT);
    }

    private void validateShift(ShiftDTO dto, String code) {
        String name = dto.getShiftName() == null ? "" : dto.getShiftName().trim();
        if (name.isEmpty()) {
            throw new BizException(400, "班次名称不能为空");
        }
        if (name.length() > 50) {
            throw new BizException(400, "班次名称长度不能超过50个字符");
        }
        if (dto.getStartTime() == null || dto.getEndTime() == null) {
            throw new BizException(400, "班次开始时间和结束时间不能为空");
        }
        if (dto.getStartTime().equals(dto.getEndTime())) {
            throw new BizException(400, "班次开始时间和结束时间不能相同");
        }
        if (dto.getIsWork() != null && dto.getIsWork() != 0 && dto.getIsWork() != 1) {
            throw new BizException(400, "是否排产可用只能为0或1");
        }
        dto.setShiftCode(code);
        dto.setShiftName(name);
    }

    private void applyShift(Shift shift, ShiftDTO dto, String code) {
        shift.setShiftCode(code);
        shift.setShiftName(dto.getShiftName().trim());
        shift.setStartTime(dto.getStartTime());
        shift.setEndTime(dto.getEndTime());
        shift.setIsWork(dto.getIsWork() == null ? 1 : dto.getIsWork());
    }

    private void ensureUniqueShiftCode(String code, Long excludeId) {
        Long count = shiftMapper.selectCount(new LambdaQueryWrapper<Shift>()
                .eq(Shift::getShiftCode, code)
                .ne(excludeId != null, Shift::getId, excludeId));
        if (count != null && count > 0) {
            throw new BizException(400, "班次编码已存在: " + code);
        }
    }

    // ==================== Work Calendar ====================

    @Override
    public List<WorkCalendarDay> listCalendar(LocalDate startDate, LocalDate endDate) {
        if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
            throw new BizException(400, "结束日期不能早于开始日期");
        }
        LambdaQueryWrapper<WorkCalendarDay> query = new LambdaQueryWrapper<>();
        if (startDate != null) {
            query.ge(WorkCalendarDay::getWorkDate, startDate);
        }
        if (endDate != null) {
            query.le(WorkCalendarDay::getWorkDate, endDate);
        }
        query.orderByAsc(WorkCalendarDay::getWorkDate);
        return workCalendarMapper.selectList(query);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WorkCalendarDay createCalendarDay(WorkCalendarDayDTO dto) {
        validateCalendar(dto);
        ensureUniqueWorkDate(dto.getWorkDate(), null);
        WorkCalendarDay day = new WorkCalendarDay();
        applyCalendar(day, dto);
        day.setCreateTime(LocalDateTime.now());
        workCalendarMapper.insert(day);
        log.info("Work calendar day created: date={}, workday={}", day.getWorkDate(), day.getIsWorkday());
        return day;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WorkCalendarDay updateCalendarDay(Long id, WorkCalendarDayDTO dto) {
        WorkCalendarDay existing = requireCalendarDay(id);
        validateCalendar(dto);
        ensureUniqueWorkDate(dto.getWorkDate(), id);
        applyCalendar(existing, dto);
        workCalendarMapper.updateById(existing);
        log.info("Work calendar day updated: id={}, date={}, workday={}", id, existing.getWorkDate(), existing.getIsWorkday());
        return existing;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteCalendarDay(Long id) {
        WorkCalendarDay existing = requireCalendarDay(id);
        workCalendarMapper.deleteById(id);
        log.info("Work calendar day deleted: id={}, date={}", id, existing.getWorkDate());
    }

    private WorkCalendarDay requireCalendarDay(Long id) {
        if (id == null) {
            throw new BizException(400, "日历记录ID不能为空");
        }
        WorkCalendarDay day = workCalendarMapper.selectById(id);
        if (day == null) {
            throw new BizException(404, "工作日历记录不存在: id=" + id);
        }
        return day;
    }

    private void validateCalendar(WorkCalendarDayDTO dto) {
        if (dto == null || dto.getWorkDate() == null) {
            throw new BizException(400, "日期不能为空");
        }
        if (dto.getIsWorkday() != null && dto.getIsWorkday() != 0 && dto.getIsWorkday() != 1) {
            throw new BizException(400, "是否工作日只能为0或1");
        }
        String remark = dto.getRemark() == null ? null : dto.getRemark().trim();
        if (remark != null && remark.length() > 200) {
            throw new BizException(400, "备注长度不能超过200个字符");
        }
        dto.setRemark(remark == null || remark.isEmpty() ? null : remark);
    }

    private void applyCalendar(WorkCalendarDay day, WorkCalendarDayDTO dto) {
        day.setWorkDate(dto.getWorkDate());
        day.setIsWorkday(dto.getIsWorkday() == null ? 1 : dto.getIsWorkday());
        day.setRemark(dto.getRemark());
    }

    private void ensureUniqueWorkDate(LocalDate workDate, Long excludeId) {
        Long count = workCalendarMapper.selectCount(new LambdaQueryWrapper<WorkCalendarDay>()
                .eq(WorkCalendarDay::getWorkDate, workDate)
                .ne(excludeId != null, WorkCalendarDay::getId, excludeId));
        if (count != null && count > 0) {
            throw new BizException(400, "该日期已存在工作日历记录: " + workDate);
        }
    }
}
