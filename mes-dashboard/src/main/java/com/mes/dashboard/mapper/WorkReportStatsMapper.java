package com.mes.dashboard.mapper;

import com.mes.dashboard.dto.OeeDailyAverage;
import com.mes.dashboard.dto.WorkReportStatRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 生产报表实时数据查询：以已审核报工记录为主要数量来源。
 */
@Mapper
public interface WorkReportStatsMapper {

    @Select("""
            SELECT DATE_FORMAT(wr.report_time, '%Y-%m-%d') AS statDate,
                   HOUR(wr.report_time) AS reportHour,
                   wr.work_order_id AS workOrderId,
                   wo.workstation_id AS workstationId,
                   wo.order_no AS orderNo,
                   wo.product_name AS productName,
                   wo.product_model AS productModel,
                   SUM(wr.report_quantity) AS outputQuantity,
                   SUM(COALESCE(wr.qualified_quantity, wr.report_quantity)) AS qualifiedQuantity,
                   SUM(COALESCE(wr.defective_quantity, 0)) AS defectiveQuantity
            FROM wo_work_report wr
            JOIN wo_work_order wo ON wo.id = wr.work_order_id AND wo.deleted = 0
            WHERE wr.deleted = 0
              AND wr.audit_status = 'APPROVED'
              AND wr.report_time >= #{start}
              AND wr.report_time < #{endExclusive}
            GROUP BY DATE_FORMAT(wr.report_time, '%Y-%m-%d'), HOUR(wr.report_time), wr.work_order_id, wo.workstation_id, wo.order_no, wo.product_name, wo.product_model
            ORDER BY statDate ASC, wr.work_order_id ASC
            """)
    List<WorkReportStatRow> selectApprovedReportStats(@Param("start") LocalDateTime start,
                                                      @Param("endExclusive") LocalDateTime endExclusive);

    @Select("SELECT shift_code AS shiftCode, shift_name AS shiftName, start_time AS startTime, end_time AS endTime "
            + "FROM mes_shift ORDER BY start_time ASC")
    List<com.mes.dashboard.dto.ShiftRef> selectShifts();

    @Select("""
            SELECT LEFT(date_hour, 10) AS statDate,
                   AVG(availability) AS availability,
                   AVG(performance) AS performance
            FROM dash_oee_data
            WHERE deleted = 0
              AND LEFT(date_hour, 10) >= #{startDate}
              AND LEFT(date_hour, 10) <= #{endDate}
            GROUP BY LEFT(date_hour, 10)
            """)
    List<OeeDailyAverage> selectDailyOeeAverages(@Param("startDate") String startDate,
                                                 @Param("endDate") String endDate);
}
