package com.mes.workorder.service;

import com.baomidou.mybatisplus.extension.service.IService;
import com.mes.common.result.PageResult;
import com.mes.common.result.Result;
import com.mes.workorder.dto.CreateWorkOrderDTO;
import com.mes.workorder.dto.SubmitReportDTO;
import com.mes.workorder.dto.UpdateWorkOrderDTO;
import com.mes.workorder.entity.WorkOrder;
import com.mes.workorder.entity.WorkReport;

import java.util.List;
import java.util.Map;

public interface WorkOrderService extends IService<WorkOrder> {
    WorkOrder create(CreateWorkOrderDTO dto);
    void issue(Long id);
    void startProduction(Long id);
    void complete(Long id);
    void close(Long id);
    void updateStatus(Long id, UpdateWorkOrderDTO dto);
    Result<Void> delete(Long id);
    WorkReport submitReport(SubmitReportDTO dto);
    PageResult<WorkOrder> queryPage(int current, int size, String status, String keyword);
    /** 待审核报工记录（附带工单编号/产品名） */
    List<Map<String, Object>> listPendingReports();
    /** 审核通过报工：计入工单完成数量并推进状态 */
    WorkReport approveReport(Long reportId);
    /** 驳回报工：不计入完成数量 */
    WorkReport rejectReport(Long reportId, String remark);
    List<WorkReport> listReports(Long workOrderId);
}
