package com.mes.dashboard.service;

import com.mes.common.result.PageResult;

import java.util.Map;

/**
 * 库存中心只读查询（库存总览与库存流水）。
 */
public interface InventoryQueryService {

    /**
     * 库存总览：按物料 + 仓库 + 批次聚合，包含未建库存的物料与低库存标记。
     */
    Map<String, Object> getOverview(String keyword, String warehouse, Boolean lowStock);

    /**
     * 分页查询库存流水，并补充物料编码 / 名称 / 单位。
     */
    PageResult<Map<String, Object>> pageTransactions(Long materialId, String transactionType,
                                                      String keyword, int current, int size);
}
