package com.mes.dashboard.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mes.common.entity.Bom;
import com.mes.common.entity.BomItem;
import com.mes.common.entity.Material;
import com.mes.common.exception.BizException;
import com.mes.common.result.PageResult;
import com.mes.common.security.UserContext;
import com.mes.dashboard.entity.Inventory;
import com.mes.dashboard.entity.InventoryTransaction;
import com.mes.dashboard.mapper.BomItemMapper;
import com.mes.dashboard.mapper.BomMapper;
import com.mes.dashboard.mapper.InventoryMapper;
import com.mes.dashboard.mapper.InventoryTransactionMapper;
import com.mes.dashboard.mapper.MaterialMapper;
import com.mes.dashboard.service.BomService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class BomServiceImpl implements BomService {

    private static final Set<String> MATERIAL_TYPES = Set.of("RAW", "SEMI", "FINISHED", "SUPPLY");
    private static final Set<String> MATERIAL_STATUSES = Set.of("ACTIVE", "INACTIVE");
    private static final Set<String> BOM_STATUSES = Set.of("DRAFT", "VALIDATED", "PUBLISHED", "RELEASED");

    private final MaterialMapper materialMapper;
    private final BomMapper bomMapper;
    private final BomItemMapper bomItemMapper;
    private final InventoryMapper inventoryMapper;
    private final InventoryTransactionMapper inventoryTransactionMapper;

    // ==================== Material ====================

    @Override
    public Material createMaterial(Material material) {
        normalizeAndValidateMaterial(material);
        ensureUniqueMaterialCode(material.getMaterialCode(), null);
        material.setId(null);
        material.setCreateTime(null);
        material.setUpdateTime(null);
        material.setDeleted(0);
        material.setInventoryQuantity(null);
        materialMapper.insert(material);
        log.info("Material created: {}", material.getMaterialCode());
        return material;
    }

    @Override
    public Material updateMaterial(Material material) {
        if (material == null || material.getId() == null) {
            throw new BizException(400, "物料ID不能为空");
        }
        Material existing = materialMapper.selectById(material.getId());
        if (existing == null) {
            throw new BizException(404, "物料不存在");
        }
        normalizeAndValidateMaterial(material);
        ensureUniqueMaterialCode(material.getMaterialCode(), material.getId());
        material.setDeleted(null);
        material.setCreateTime(null);
        material.setUpdateTime(null);
        material.setInventoryQuantity(null);
        materialMapper.updateById(material);
        log.info("Material updated: {}", material.getId());
        return material;
    }

    @Override
    public void deleteMaterial(Long id) {
        if (id == null) {
            throw new BizException(400, "物料ID不能为空");
        }
        Material existing = materialMapper.selectById(id);
        if (existing == null) {
            throw new BizException(404, "物料不存在");
        }
        if (materialMapper.countActiveBomItems(id) > 0
                || materialMapper.countActiveBomsAsProduct(id) > 0
                || materialMapper.countInventoryRows(id) > 0
                || materialMapper.countInventoryTransactions(id) > 0) {
            throw new BizException(400, "物料已被 BOM、库存或交易记录引用，无法删除");
        }
        materialMapper.deleteById(id);
        log.info("Material deleted: {}", id);
    }

    @Override
    public Material getMaterial(Long id) {
        return materialMapper.selectById(id);
    }

    @Override
    public PageResult<Material> listMaterials(String keyword, String materialType, String status, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        Page<Material> p = new Page<>(Math.max(page, 1), safeSize);
        LambdaQueryWrapper<Material> query = new LambdaQueryWrapper<>();
        String kw = trimToNull(keyword);
        if (kw != null) {
            query.and(w -> w.like(Material::getMaterialCode, kw)
                    .or()
                    .like(Material::getMaterialName, kw));
        }
        String type = trimToNull(materialType);
        if (type != null) {
            query.eq(Material::getMaterialType, normalizeMaterialType(type));
        }
        String st = trimToNull(status);
        if (st != null) {
            query.eq(Material::getStatus, st.toUpperCase(Locale.ROOT));
        }
        query.eq(Material::getDeleted, 0);
        query.orderByDesc(Material::getCreateTime);
        Page<Material> result = materialMapper.selectPage(p, query);
        enrichInventoryQuantities(result.getRecords());
        return PageResult.of(result);
    }

    private void enrichInventoryQuantities(List<Material> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        List<Long> materialIds = records.stream()
                .map(Material::getId)
                .filter(id -> id != null)
                .toList();
        Map<Long, BigDecimal> totals = new HashMap<>();
        if (!materialIds.isEmpty()) {
            List<Inventory> inventories = inventoryMapper.selectList(
                    new LambdaQueryWrapper<Inventory>().in(Inventory::getMaterialId, materialIds));
            for (Inventory inv : inventories) {
                if (inv.getMaterialId() == null || inv.getQuantity() == null) {
                    continue;
                }
                totals.merge(inv.getMaterialId(), inv.getQuantity(), BigDecimal::add);
            }
        }
        for (Material material : records) {
            material.setInventoryQuantity(totals.getOrDefault(material.getId(), BigDecimal.ZERO));
        }
    }

    private void normalizeAndValidateMaterial(Material material) {
        if (material == null) {
            throw new BizException(400, "物料信息不能为空");
        }
        String code = trimToNull(material.getMaterialCode());
        if (code == null) {
            throw new BizException(400, "物料编码不能为空");
        }
        if (code.length() > 50) {
            throw new BizException(400, "物料编码长度不能超过50个字符");
        }
        String name = trimToNull(material.getMaterialName());
        if (name == null) {
            throw new BizException(400, "物料名称不能为空");
        }
        if (name.length() > 200) {
            throw new BizException(400, "物料名称长度不能超过200个字符");
        }
        String type = normalizeMaterialType(material.getMaterialType());
        String unit = trimToNull(material.getUnit());
        if (unit == null) {
            unit = "个";
        }
        if (unit.length() > 20) {
            throw new BizException(400, "单位长度不能超过20个字符");
        }
        String spec = trimToNull(material.getSpec());
        if (spec != null && spec.length() > 200) {
            throw new BizException(400, "规格型号长度不能超过200个字符");
        }
        BigDecimal defaultPrice = material.getDefaultPrice() == null ? BigDecimal.ZERO : material.getDefaultPrice();
        if (defaultPrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new BizException(400, "默认单价不能小于0");
        }
        BigDecimal minStock = material.getMinStock() == null ? BigDecimal.ZERO : material.getMinStock();
        BigDecimal maxStock = material.getMaxStock() == null ? BigDecimal.ZERO : material.getMaxStock();
        if (minStock.compareTo(BigDecimal.ZERO) < 0 || maxStock.compareTo(BigDecimal.ZERO) < 0) {
            throw new BizException(400, "库存上下限不能小于0");
        }
        if (minStock.compareTo(maxStock) > 0) {
            throw new BizException(400, "最低库存不能大于最高库存");
        }
        String materialStatus = trimToNull(material.getStatus());
        if (materialStatus == null) {
            materialStatus = "ACTIVE";
        }
        materialStatus = materialStatus.toUpperCase(Locale.ROOT);
        if (!MATERIAL_STATUSES.contains(materialStatus)) {
            throw new BizException(400, "物料状态无效: " + materialStatus);
        }
        material.setMaterialCode(code);
        material.setMaterialName(name);
        material.setMaterialType(type);
        material.setUnit(unit);
        material.setSpec(spec == null ? "" : spec);
        material.setDefaultPrice(defaultPrice);
        material.setMinStock(minStock);
        material.setMaxStock(maxStock);
        material.setStatus(materialStatus);
        String description = trimToNull(material.getDescription());
        material.setDescription(description == null ? "" : description);
    }

    private String normalizeMaterialType(String raw) {
        String value = trimToNull(raw);
        if (value == null) {
            throw new BizException(400, "物料类型不能为空");
        }
        value = switch (value) {
            case "原材料" -> "RAW";
            case "半成品" -> "SEMI";
            case "成品" -> "FINISHED";
            case "辅助", "辅助材料" -> "SUPPLY";
            default -> value.toUpperCase(Locale.ROOT);
        };
        if (!MATERIAL_TYPES.contains(value)) {
            throw new BizException(400, "物料类型无效: " + raw);
        }
        return value;
    }

    private void ensureUniqueMaterialCode(String code, Long excludeId) {
        Long count = materialMapper.selectCount(new LambdaQueryWrapper<Material>()
                .eq(Material::getMaterialCode, code)
                .eq(Material::getDeleted, 0)
                .ne(excludeId != null, Material::getId, excludeId));
        if (count != null && count > 0) {
            throw new BizException(400, "物料编码已存在: " + code);
        }
    }

    private Material requireMaterial(Long materialId, String context) {
        if (materialId == null) {
            throw new BizException(400, "物料ID不能为空" + (context == null ? "" : " (" + context + ")"));
        }
        Material material = materialMapper.selectById(materialId);
        if (material == null || (material.getDeleted() != null && material.getDeleted() != 0)) {
            throw new BizException(400, "物料不存在: id=" + materialId + (context == null ? "" : " (" + context + ")"));
        }
        return material;
    }

    // ==================== BOM ====================

    @Override
    @Transactional
    public Bom createBom(Bom bom) {
        normalizeAndValidateBom(bom);
        boolean autoCode = bom.getBomCode() == null;
        if (autoCode) {
            bom.setBomCode(generateBomCode());
        } else {
            ensureUniqueBomCode(bom.getBomCode(), null);
        }
        bom.setCreateBy(UserContext.getUserId());
        bom.setUpdateBy(UserContext.getUserId());
        if (!autoCode) {
            try {
                insertNewBom(bom);
            } catch (DuplicateKeyException e) {
                throw new BizException(400, "BOM编号已存在: " + bom.getBomCode());
            }
            log.info("BOM created: {}", bom.getBomCode());
            return bom;
        }
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                insertNewBom(bom);
                log.info("BOM created: {}", bom.getBomCode());
                return bom;
            } catch (DuplicateKeyException e) {
                bom.setBomCode(generateBomCode());
            }
        }
        throw new BizException(400, "自动生成BOM编号失败，请重试");
    }

    private void insertNewBom(Bom bom) {
        bom.setId(null);
        bom.setCreateTime(null);
        bom.setUpdateTime(null);
        bom.setDeleted(0);
        bomMapper.insert(bom);
    }

    private void normalizeAndValidateBom(Bom bom) {
        if (bom == null) {
            throw new BizException(400, "BOM信息不能为空");
        }
        String code = trimToNull(bom.getBomCode());
        if (code != null && code.length() > 50) {
            throw new BizException(400, "BOM编号长度不能超过50个字符");
        }
        String name = trimToNull(bom.getBomName());
        if (name == null) {
            throw new BizException(400, "BOM名称不能为空");
        }
        if (name.length() > 200) {
            throw new BizException(400, "BOM名称长度不能超过200个字符");
        }
        requireMaterial(bom.getProductId(), "BOM " + (code == null ? "" : code));
        BigDecimal productQuantity = bom.getProductQuantity() == null ? BigDecimal.ONE : bom.getProductQuantity();
        if (productQuantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException(400, "产出数量必须大于0");
        }
        String version = trimToNull(bom.getVersion());
        if (version == null) {
            version = "V1.0";
        }
        if (version.length() > 20) {
            throw new BizException(400, "版本长度不能超过20个字符");
        }
        String status = trimToNull(bom.getStatus());
        if (status == null) {
            status = "DRAFT";
        }
        status = status.toUpperCase(Locale.ROOT);
        if (!BOM_STATUSES.contains(status)) {
            throw new BizException(400, "BOM状态无效: " + status);
        }
        bom.setBomCode(code);
        bom.setBomName(name);
        bom.setProductQuantity(productQuantity);
        bom.setVersion(version);
        bom.setStatus(status);
        String description = trimToNull(bom.getDescription());
        bom.setDescription(description == null ? "" : description);
    }

    private void ensureUniqueBomCode(String bomCode, Long excludeId) {
        Long count = bomMapper.selectCount(new LambdaQueryWrapper<Bom>()
                .eq(Bom::getBomCode, bomCode)
                .eq(Bom::getDeleted, 0)
                .ne(excludeId != null, Bom::getId, excludeId));
        if (count != null && count > 0) {
            throw new BizException(400, "BOM编号已存在: " + bomCode);
        }
    }

    private String generateBomCode() {
        String prefix = "BOM-" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd")) + "-";
        LambdaQueryWrapper<Bom> wrapper = new LambdaQueryWrapper<Bom>()
            .likeRight(Bom::getBomCode, prefix)
            .orderByDesc(Bom::getBomCode)
            .last("LIMIT 1");
        Bom last = bomMapper.selectOne(wrapper);
        int next = 1;
        if (last != null && last.getBomCode() != null && last.getBomCode().length() > prefix.length()) {
            String suffix = last.getBomCode().substring(prefix.length());
            try { next = Integer.parseInt(suffix) + 1; } catch (NumberFormatException ignored) {}
        }
        return prefix + String.format("%04d", next);
    }

    @Override
    public Bom updateBom(Bom bom) {
        if (bom == null || bom.getId() == null) {
            throw new BizException(400, "BOM ID不能为空");
        }
        Bom existing = bomMapper.selectById(bom.getId());
        if (existing == null) {
            throw new BizException(404, "BOM不存在");
        }
        normalizeAndValidateBom(bom);
        if (bom.getBomCode() == null) {
            throw new BizException(400, "BOM编号不能为空");
        }
        ensureUniqueBomCode(bom.getBomCode(), bom.getId());
        bom.setDeleted(null);
        bom.setCreateTime(null);
        bom.setUpdateTime(null);
        bom.setCreateBy(null);
        bom.setUpdateBy(UserContext.getUserId());
        bomMapper.updateById(bom);
        log.info("BOM updated: {}", bom.getId());
        return bom;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteBom(Long id) {
        if (id == null) {
            throw new BizException(400, "BOM ID不能为空");
        }
        Bom existing = bomMapper.selectById(id);
        if (existing == null) {
            throw new BizException(404, "BOM不存在");
        }
        bomItemMapper.delete(new LambdaQueryWrapper<BomItem>().eq(BomItem::getBomId, id));
        bomMapper.deleteById(id);
        log.info("BOM deleted: {}", id);
    }

    @Override
    public Bom getBom(Long id) {
        return bomMapper.selectById(id);
    }

    @Override
    public List<Bom> listBoms(String keyword, String status) {
        LambdaQueryWrapper<Bom> query = new LambdaQueryWrapper<>();
        String kw = trimToNull(keyword);
        if (kw != null) {
            query.and(w -> w.like(Bom::getBomCode, kw)
                    .or()
                    .like(Bom::getBomName, kw));
        }
        String st = trimToNull(status);
        if (st != null) {
            query.eq(Bom::getStatus, st.toUpperCase(Locale.ROOT));
        }
        query.eq(Bom::getDeleted, 0);
        query.orderByDesc(Bom::getCreateTime).orderByDesc(Bom::getId);
        return bomMapper.selectList(query);
    }

    // ==================== BOM Item ====================

    @Override
    public BomItem createBomItem(Long bomId, BomItem bomItem) {
        normalizeAndValidateBomItem(bomId, bomItem);
        bomItem.setId(null);
        bomItem.setCreateTime(null);
        bomItem.setUpdateTime(null);
        bomItem.setDeleted(0);
        bomItemMapper.insert(bomItem);
        log.info("BOM item created: bomId={}, materialId={}", bomItem.getBomId(), bomItem.getMaterialId());
        return bomItem;
    }

    @Override
    public BomItem updateBomItem(Long bomId, BomItem bomItem) {
        if (bomItem == null || bomItem.getId() == null) {
            throw new BizException(400, "BOM行项ID不能为空");
        }
        BomItem existing = bomItemMapper.selectById(bomItem.getId());
        if (existing == null) {
            throw new BizException(404, "BOM行项不存在");
        }
        if (bomId == null || !bomId.equals(existing.getBomId())) {
            throw new BizException(400, "BOM行项不属于指定的BOM");
        }
        normalizeAndValidateBomItem(bomId, bomItem);
        bomItem.setDeleted(null);
        bomItem.setCreateTime(null);
        bomItem.setUpdateTime(null);
        bomItemMapper.updateById(bomItem);
        log.info("BOM item updated: id={}, bomId={}", bomItem.getId(), bomId);
        return bomItem;
    }

    @Override
    public void deleteBomItem(Long bomId, Long id) {
        if (id == null) {
            throw new BizException(400, "BOM行项ID不能为空");
        }
        BomItem existing = bomItemMapper.selectById(id);
        if (existing == null) {
            throw new BizException(404, "BOM行项不存在");
        }
        if (bomId == null || !bomId.equals(existing.getBomId())) {
            throw new BizException(400, "BOM行项不属于指定的BOM");
        }
        bomItemMapper.deleteById(id);
        log.info("BOM item deleted: id={}, bomId={}", id, bomId);
    }

    @Override
    public List<BomItem> listBomItems(Long bomId) {
        if (bomId == null) {
            throw new BizException(400, "BOM ID不能为空");
        }
        LambdaQueryWrapper<BomItem> query = new LambdaQueryWrapper<>();
        query.eq(BomItem::getBomId, bomId);
        query.eq(BomItem::getDeleted, 0);
        query.orderByAsc(BomItem::getSequence).orderByAsc(BomItem::getId);
        return bomItemMapper.selectList(query);
    }

    @Override
    public Map<String, Object> compareBoms(Long leftId, Long rightId) {
        if (leftId == null || rightId == null) {
            throw new BizException(400, "版本对比需要指定两个 BOM");
        }
        Bom left = bomMapper.selectById(leftId);
        Bom right = bomMapper.selectById(rightId);
        if (left == null || right == null) {
            throw new BizException(404, "BOM 不存在");
        }
        List<BomItem> leftItems = listBomItems(leftId);
        List<BomItem> rightItems = listBomItems(rightId);
        Map<Long, BigDecimal> leftQty = new java.util.LinkedHashMap<>();
        Map<Long, BigDecimal> rightQty = new java.util.LinkedHashMap<>();
        Map<Long, String> units = new HashMap<>();
        for (BomItem item : leftItems) {
            if (item.getMaterialId() == null) continue;
            leftQty.merge(item.getMaterialId(), item.getQuantity() == null ? BigDecimal.ZERO : item.getQuantity(), BigDecimal::add);
            units.putIfAbsent(item.getMaterialId(), item.getUnit());
        }
        for (BomItem item : rightItems) {
            if (item.getMaterialId() == null) continue;
            rightQty.merge(item.getMaterialId(), item.getQuantity() == null ? BigDecimal.ZERO : item.getQuantity(), BigDecimal::add);
            units.putIfAbsent(item.getMaterialId(), item.getUnit());
        }
        java.util.Set<Long> materialIds = new java.util.LinkedHashSet<>();
        materialIds.addAll(leftQty.keySet());
        materialIds.addAll(rightQty.keySet());
        Map<Long, Material> materials = new HashMap<>();
        if (!materialIds.isEmpty()) {
            List<Material> list = materialMapper.selectBatchIds(materialIds);
            if (list != null) {
                for (Material m : list) materials.put(m.getId(), m);
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        int added = 0, removed = 0, changed = 0, same = 0;
        for (Long materialId : materialIds) {
            BigDecimal lq = leftQty.get(materialId);
            BigDecimal rq = rightQty.get(materialId);
            Material material = materials.get(materialId);
            String change;
            if (lq == null) {
                change = "ADDED"; added++;
            } else if (rq == null) {
                change = "REMOVED"; removed++;
            } else if (lq.compareTo(rq) != 0) {
                change = "CHANGED"; changed++;
            } else {
                change = "UNCHANGED"; same++;
            }
            BigDecimal delta = rq == null ? (lq == null ? BigDecimal.ZERO : lq.negate())
                    : (lq == null ? rq : rq.subtract(lq));
            Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("materialId", String.valueOf(materialId));
            row.put("materialCode", material == null ? String.valueOf(materialId) : material.getMaterialCode());
            row.put("materialName", material == null ? null : material.getMaterialName());
            row.put("unit", units.get(materialId) != null ? units.get(materialId) : (material == null ? "" : material.getUnit()));
            row.put("leftQuantity", lq);
            row.put("rightQuantity", rq);
            row.put("delta", delta);
            row.put("changeType", change);
            rows.add(row);
        }
        rows.sort((a, b) -> String.valueOf(a.get("materialCode")).compareTo(String.valueOf(b.get("materialCode"))));
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("left", left);
        result.put("right", right);
        result.put("summary", Map.of("added", added, "removed", removed, "changed", changed, "unchanged", same, "total", rows.size()));
        result.put("rows", rows);
        return result;
    }

    private void normalizeAndValidateBomItem(Long bomId, BomItem bomItem) {
        if (bomId == null) {
            throw new BizException(400, "BOM ID不能为空");
        }
        Bom bom = bomMapper.selectById(bomId);
        if (bom == null || (bom.getDeleted() != null && bom.getDeleted() != 0)) {
            throw new BizException(404, "BOM不存在: id=" + bomId);
        }
        if (bomItem == null) {
            throw new BizException(400, "BOM行项信息不能为空");
        }
        requireMaterial(bomItem.getMaterialId(), "BOM " + bom.getBomCode());
        if (bomItem.getQuantity() == null || bomItem.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException(400, "BOM行项数量必须大于0");
        }
        String unit = trimToNull(bomItem.getUnit());
        if (unit != null && unit.length() > 20) {
            throw new BizException(400, "BOM行项单位长度不能超过20个字符");
        }
        BigDecimal scrapRate = bomItem.getScrapRate() == null ? BigDecimal.ZERO : bomItem.getScrapRate();
        if (scrapRate.compareTo(BigDecimal.ZERO) < 0 || scrapRate.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw new BizException(400, "损耗率必须在0到100之间");
        }
        int sequence = bomItem.getSequence() == null ? 0 : bomItem.getSequence();
        if (sequence < 0) {
            throw new BizException(400, "工序序号不能小于0");
        }
        String remark = trimToNull(bomItem.getRemark());
        if (remark != null && remark.length() > 500) {
            throw new BizException(400, "备注长度不能超过500个字符");
        }
        bomItem.setBomId(bomId);
        bomItem.setUnit(unit == null ? "" : unit);
        bomItem.setScrapRate(scrapRate);
        bomItem.setSequence(sequence);
        bomItem.setRemark(remark == null ? "" : remark);
    }

    @Override
    @Transactional
    public void validateBom(Long bomId) {
        if (bomId == null) {
            throw new BizException(400, "BOM ID不能为空");
        }
        Bom bom = bomMapper.selectById(bomId);
        if (bom == null || (bom.getDeleted() != null && bom.getDeleted() != 0)) {
            throw new BizException(404, "BOM不存在: " + bomId);
        }
        requireMaterial(bom.getProductId(), "BOM " + bom.getBomCode());
        List<BomItem> items = listBomItems(bomId);
        if (items.isEmpty()) {
            throw new BizException(400, "BOM没有行项: " + bom.getBomCode());
        }
        Set<Long> ancestors = new HashSet<>();
        ancestors.add(bom.getProductId());
        assertNoCircularReferences(bom, items, ancestors);

        bom.setStatus("VALIDATED");
        bomMapper.updateById(bom);
        log.info("BOM validated: {}", bom.getBomCode());
    }

    private void assertNoCircularReferences(Bom bom, List<BomItem> items, Set<Long> ancestorMaterialIds) {
        for (BomItem item : items) {
            requireMaterial(item.getMaterialId(), "BOM " + bom.getBomCode());
            if (item.getQuantity() == null || item.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
                throw new BizException(400, "BOM行项数量必须大于0: " + bom.getBomCode());
            }
            if (ancestorMaterialIds.contains(item.getMaterialId())) {
                throw new BizException(400, "BOM存在循环引用: " + bom.getBomCode());
            }
            List<Bom> childBoms = bomMapper.selectList(new LambdaQueryWrapper<Bom>()
                    .eq(Bom::getProductId, item.getMaterialId())
                    .eq(Bom::getDeleted, 0));
            if (childBoms.isEmpty()) {
                continue;
            }
            Set<Long> nextAncestors = new HashSet<>(ancestorMaterialIds);
            nextAncestors.add(item.getMaterialId());
            for (Bom child : childBoms) {
                if (child.getId() != null && child.getId().equals(bom.getId())) {
                    throw new BizException(400, "BOM存在循环引用: " + bom.getBomCode());
                }
                assertNoCircularReferences(child, listBomItems(child.getId()), nextAncestors);
            }
        }
    }

    // ==================== Inventory ====================

    @Override
    public List<Inventory> listInventory(Long materialId, String warehouse) {
        LambdaQueryWrapper<Inventory> query = new LambdaQueryWrapper<>();
        if (materialId != null) {
            query.eq(Inventory::getMaterialId, materialId);
        }
        if (hasText(warehouse)) {
            query.eq(Inventory::getWarehouse, warehouse.trim());
        }
        query.orderByDesc(Inventory::getUpdateTime);
        return inventoryMapper.selectList(query);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Inventory createInventory(Long materialId, String warehouse, String batchNo,
                                     BigDecimal quantity, String remark) {
        requireMaterial(materialId, "库存初始化");
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException(400, "初始库存数量必须大于0");
        }
        String wh = trimToNull(warehouse);
        if (wh == null) {
            wh = "主仓库";
        }
        if (wh.length() > 50) {
            throw new BizException(400, "仓库名称长度不能超过50个字符");
        }
        String batch = trimToNull(batchNo);
        if (batch == null) {
            batch = "DEFAULT";
        }
        if (batch.length() > 100) {
            throw new BizException(400, "批次号长度不能超过100个字符");
        }
        Long exists = inventoryMapper.selectCount(new LambdaQueryWrapper<Inventory>()
                .eq(Inventory::getMaterialId, materialId)
                .eq(Inventory::getWarehouse, wh)
                .eq(Inventory::getBatchNo, batch));
        if (exists != null && exists > 0) {
            throw new BizException(400, "该物料在此仓库和批次下已有库存记录，请直接调整库存");
        }
        LocalDateTime now = LocalDateTime.now();
        Inventory inv = new Inventory();
        inv.setMaterialId(materialId);
        inv.setWarehouse(wh);
        inv.setBatchNo(batch);
        inv.setQuantity(quantity);
        inv.setLockedQuantity(BigDecimal.ZERO);
        inv.setLastTransactionTime(now);
        try {
            inventoryMapper.insert(inv);
        } catch (DuplicateKeyException e) {
            throw new BizException(400, "该物料在此仓库和批次下已有库存记录，请直接调整库存");
        }
        Inventory latest = inventoryMapper.selectById(inv.getId());
        BigDecimal balanceAfter = latest != null && latest.getQuantity() != null ? latest.getQuantity() : quantity;
        InventoryTransaction tx = new InventoryTransaction();
        tx.setTransactionNo(generateTransactionNo());
        tx.setMaterialId(materialId);
        tx.setTransactionType("RECEIVE");
        tx.setQuantity(quantity);
        tx.setBalanceAfter(balanceAfter);
        tx.setBatchNo(batch);
        tx.setReferenceType("ADJUST");
        tx.setReferenceId(inv.getId());
        tx.setRemark(trimToNull(remark));
        tx.setCreateBy(UserContext.getUserId());
        inventoryTransactionMapper.insert(tx);
        log.info("Inventory created: id={}, materialId={}, warehouse={}, batch={}, quantity={}",
                inv.getId(), materialId, wh, batch, quantity);
        return latest != null ? latest : inv;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Inventory adjustInventory(Long inventoryId, BigDecimal quantity, String remark) {
        if (inventoryId == null) {
            throw new BizException(400, "库存ID不能为空");
        }
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) == 0) {
            throw new BizException(400, "调整数量不能为 0");
        }
        Inventory inv = inventoryMapper.selectById(inventoryId);
        if (inv == null) {
            throw new BizException(404, "库存记录不存在: " + inventoryId);
        }
        BigDecimal oldQuantity = inv.getQuantity() == null ? BigDecimal.ZERO : inv.getQuantity();
        BigDecimal lockedQuantity = inv.getLockedQuantity() == null ? BigDecimal.ZERO : inv.getLockedQuantity();
        if (lockedQuantity.compareTo(BigDecimal.ZERO) < 0) {
            throw new BizException(400, "锁定库存不能小于0");
        }
        // Outbound adjustments must keep enough on-hand stock to cover locked quantities.
        BigDecimal minRequired = quantity.compareTo(BigDecimal.ZERO) < 0
                ? quantity.negate().add(lockedQuantity)
                : BigDecimal.ZERO;
        LocalDateTime now = LocalDateTime.now();
        int updated = inventoryMapper.update(null, new LambdaUpdateWrapper<Inventory>()
                .setSql("quantity = quantity + {0}", quantity)
                .eq(Inventory::getId, inventoryId)
                .ge(Inventory::getQuantity, minRequired)
                .set(Inventory::getLastTransactionTime, now));
        if (updated == 0) {
            BigDecimal availableQuantity = oldQuantity.subtract(lockedQuantity).max(BigDecimal.ZERO);
            throw new BizException(400, "可用库存不足或记录已被其他操作修改，当前可用=" + availableQuantity + "，调整量=" + quantity);
        }

        Inventory latest = inventoryMapper.selectById(inventoryId);
        BigDecimal balanceAfter = latest != null && latest.getQuantity() != null
                ? latest.getQuantity()
                : oldQuantity.add(quantity);

        InventoryTransaction tx = new InventoryTransaction();
        tx.setTransactionNo(generateTransactionNo());
        tx.setMaterialId(inv.getMaterialId());
        tx.setTransactionType(quantity.compareTo(BigDecimal.ZERO) >= 0 ? "RECEIVE" : "ISSUE");
        tx.setQuantity(quantity);
        tx.setBalanceAfter(balanceAfter);
        tx.setBatchNo(inv.getBatchNo());
        tx.setReferenceType("ADJUST");
        tx.setReferenceId(inventoryId);
        tx.setRemark(trimToNull(remark));
        tx.setCreateBy(UserContext.getUserId());
        inventoryTransactionMapper.insert(tx);

        if (latest != null) {
            log.info("Inventory adjusted: id={}, old={}, new={}, delta={}", inventoryId, oldQuantity, balanceAfter, quantity);
            return latest;
        }
        inv.setQuantity(balanceAfter);
        BigDecimal locked = inv.getLockedQuantity() == null ? BigDecimal.ZERO : inv.getLockedQuantity();
        inv.setAvailableQuantity(balanceAfter.subtract(locked));
        inv.setLastTransactionTime(now);
        log.info("Inventory adjusted: id={}, old={}, new={}, delta={}", inventoryId, oldQuantity, balanceAfter, quantity);
        return inv;
    }

    @Override
    public List<InventoryTransaction> listTransactions(Long materialId, String transactionType) {
        LambdaQueryWrapper<InventoryTransaction> query = new LambdaQueryWrapper<>();
        if (materialId != null) {
            query.eq(InventoryTransaction::getMaterialId, materialId);
        }
        if (hasText(transactionType)) {
            query.eq(InventoryTransaction::getTransactionType, transactionType.trim().toUpperCase(Locale.ROOT));
        }
        query.orderByDesc(InventoryTransaction::getCreateTime);
        return inventoryTransactionMapper.selectList(query);
    }

    private String generateTransactionNo() {
        String datePart = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String rand = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        return "TX" + datePart + rand;
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
