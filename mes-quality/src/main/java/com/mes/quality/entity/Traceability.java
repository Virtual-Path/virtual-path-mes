package com.mes.quality.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.mes.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 追溯记录实体类
 * @author MES
 * @description 存储产品追溯信息，支持正向追溯和反向追溯
 *
 * <p>主键与创建时间统一由 {@code BaseEntity} 提供。本类此前重复声明了
 * {@code id} 与 {@code createTime}：重复字段会遮蔽父类字段，
 * Lombok 生成的 getter 读的是子类字段（永远 null），而 MyBatis-Plus
 * 的 resultMap 回填与 {@code createTime} 自动填充作用在父类字段上，
 * 业务代码读到的却是另一个值。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("qms_traceability")
public class Traceability extends BaseEntity {

    /** 产品序列号SN */
    private String sn;

    /** 工单ID */
    private Long workOrderId;

    /** 工序步骤 */
    private String processStep;

    /** 物料批次号 */
    private String materialBatchNo;

    /** 设备ID */
    private Long equipmentId;

    /** 操作员ID */
    private Long operatorId;

    /** 参数快照 */
    private String paramSnapshot;

    /** 质量结果 */
    private String qualityResult;
}