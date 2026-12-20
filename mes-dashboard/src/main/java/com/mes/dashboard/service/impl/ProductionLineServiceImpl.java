package com.mes.dashboard.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mes.common.entity.ProductionLine;
import com.mes.common.exception.BizException;
import com.mes.common.mapper.ProductionLineMapper;
import com.mes.dashboard.service.ProductionLineService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class ProductionLineServiceImpl implements ProductionLineService {

    private static final Set<String> ALLOWED_STATUSES = Set.of("NORMAL", "STOPPED");

    private final ProductionLineMapper productionLineMapper;

    @Override
    public ProductionLine createProductionLine(ProductionLine line) {
        normalizeAndValidate(line);
        ensureUniqueCode(line.getLineCode(), null);
        line.setId(null);
        line.setCreateTime(null);
        line.setUpdateTime(null);
        line.setDeleted(0);
        productionLineMapper.insert(line);
        log.info("ProductionLine created: {}", line.getLineCode());
        return line;
    }

    @Override
    public ProductionLine updateProductionLine(ProductionLine line) {
        if (line == null || line.getId() == null) {
            throw new BizException(400, "生产线ID不能为空");
        }
        ProductionLine existing = productionLineMapper.selectById(line.getId());
        if (existing == null) {
            throw new BizException(404, "生产线不存在");
        }
        normalizeAndValidate(line);
        ensureUniqueCode(line.getLineCode(), line.getId());
        line.setDeleted(null);
        line.setCreateTime(null);
        line.setUpdateTime(null);
        productionLineMapper.updateById(line);
        log.info("ProductionLine updated: {}", line.getId());
        return line;
    }

    @Override
    public void deleteProductionLine(Long id) {
        if (id == null) {
            throw new BizException(400, "生产线ID不能为空");
        }
        ProductionLine existing = productionLineMapper.selectById(id);
        if (existing == null) {
            throw new BizException(404, "生产线不存在");
        }
        if (productionLineMapper.countActiveWorkstations(id) > 0) {
            throw new BizException(400, "该生产线下存在工位，请先删除或转移工位");
        }
        productionLineMapper.deleteById(id);
        log.info("ProductionLine deleted: {}", id);
    }

    @Override
    public ProductionLine getProductionLine(Long id) {
        return productionLineMapper.selectById(id);
    }

    @Override
    public List<ProductionLine> listProductionLines() {
        return productionLineMapper.selectList(
            new LambdaQueryWrapper<ProductionLine>()
                .eq(ProductionLine::getDeleted, 0)
                .orderByAsc(ProductionLine::getCreateTime)
                .orderByAsc(ProductionLine::getId)
        );
    }

    private void normalizeAndValidate(ProductionLine line) {
        if (line == null) {
            throw new BizException(400, "生产线信息不能为空");
        }
        String code = trimToNull(line.getLineCode());
        if (code == null) {
            throw new BizException(400, "生产线编码不能为空");
        }
        if (code.length() > 50) {
            throw new BizException(400, "生产线编码长度不能超过50个字符");
        }
        String name = trimToNull(line.getLineName());
        if (name == null) {
            throw new BizException(400, "生产线名称不能为空");
        }
        if (name.length() > 100) {
            throw new BizException(400, "生产线名称长度不能超过100个字符");
        }
        String status = trimToNull(line.getStatus());
        if (status == null) {
            status = "NORMAL";
        }
        status = status.toUpperCase();
        if (!ALLOWED_STATUSES.contains(status)) {
            throw new BizException(400, "生产线状态无效: " + status);
        }
        line.setLineCode(code);
        line.setLineName(name);
        line.setStatus(status);
    }

    private void ensureUniqueCode(String lineCode, Long excludeId) {
        Long count = productionLineMapper.selectCount(
            new LambdaQueryWrapper<ProductionLine>()
                .eq(ProductionLine::getLineCode, lineCode)
                .eq(ProductionLine::getDeleted, 0)
                .ne(excludeId != null, ProductionLine::getId, excludeId)
        );
        if (count != null && count > 0) {
            throw new BizException(400, "生产线编码已存在: " + lineCode);
        }
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
