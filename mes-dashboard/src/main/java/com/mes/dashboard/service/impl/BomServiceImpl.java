package com.mes.dashboard.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.StringUtils;
import com.mes.common.entity.Bom;
import com.mes.common.entity.BomItem;
import com.mes.common.entity.Material;
import com.mes.common.exception.BizException;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mes.common.result.PageResult;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class BomServiceImpl implements BomService {

    private final MaterialMapper materialMapper;
    private final BomMapper bomMapper;
    private final BomItemMapper bomItemMapper;
    private final InventoryMapper inventoryMapper;
    private final InventoryTransactionMapper inventoryTransactionMapper;

    // ==================== Material ====================

    @Override
    public Material createMaterial(Material material) {
        material.setDeleted(0);
        materialMapper.insert(material);
        log.info("Material created: {}", material.getMaterialCode());
        return material;
    }

    @Override
    public Material updateMaterial(Material material) {
        materialMapper.updateById(material);
        log.info("Material updated: {}", material.getId());
        return material;
    }

    @Override
    public void deleteMaterial(Long id) {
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
        if (StringUtils.isNotBlank(keyword)) {
            query.and(w -> w.like(Material::getMaterialCode, keyword)
                    .or()
                    .like(Material::getMaterialName, keyword));
        }
        if (StringUtils.isNotBlank(materialType)) {
            query.eq(Material::getMaterialType, materialType);
        }
        if (StringUtils.isNotBlank(status)) {
            query.eq(Material::getStatus, status);
        }
        query.eq(Material::getDeleted, 0);
        query.orderByDesc(Material::getCreateTime);
        Page<Material> result = materialMapper.selectPage(p, query);
        return PageResult.of(result);
    }

    // ==================== BOM ====================

    @Override
    @Transactional
    public Bom createBom(Bom bom) {
        bom.setDeleted(0);
        if (StringUtils.isBlank(bom.getBomCode())) {
            bom.setBomCode(generateBomCode());
        }
        try {
            bomMapper.insert(bom);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            bom.setBomCode(generateBomCode());
            bomMapper.insert(bom);
        }
        log.info("BOM created: {}", bom.getBomCode());
        return bom;
    }

    private String generateBomCode() {
        String prefix = "BOM-" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd")) + "-";
        LambdaQueryWrapper<Bom> wrapper = new LambdaQueryWrapper<Bom>()
            .like(Bom::getBomCode, prefix)
            .orderByDesc(Bom::getCreateTime)
            .last("LIMIT 1");
        Bom last = bomMapper.selectOne(wrapper);
        int next = 1;
        if (last != null && last.getBomCode() != null) {
            String suffix = last.getBomCode().substring(prefix.length());
            try { next = Integer.parseInt(suffix) + 1; } catch (NumberFormatException ignored) {}
        }
        return prefix + String.format("%04d", next);
    }

    @Override
    public Bom updateBom(Bom bom) {
        bomMapper.updateById(bom);
        log.info("BOM updated: {}", bom.getId());
        return bom;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteBom(Long id) {
        bomMapper.deleteById(id);
        bomItemMapper.delete(new LambdaQueryWrapper<BomItem>().eq(BomItem::getBomId, id));
        log.info("BOM deleted: {}", id);
    }

    @Override
    public Bom getBom(Long id) {
        return bomMapper.selectById(id);
    }

    @Override
    public List<Bom> listBoms(String keyword, String status) {
        LambdaQueryWrapper<Bom> query = new LambdaQueryWrapper<>();
        if (StringUtils.isNotBlank(keyword)) {
            query.and(w -> w.like(Bom::getBomCode, keyword)
                    .or()
                    .like(Bom::getBomName, keyword));
        }
        if (StringUtils.isNotBlank(status)) {
            query.eq(Bom::getStatus, status);
        }
        query.eq(Bom::getDeleted, 0);
        query.orderByDesc(Bom::getCreateTime);
        return bomMapper.selectList(query);
    }

    // ==================== BOM Item ====================

    @Override
    public BomItem createBomItem(BomItem bomItem) {
        bomItem.setDeleted(0);
        bomItemMapper.insert(bomItem);
        log.info("BOM item created: bomId={}, materialId={}", bomItem.getBomId(), bomItem.getMaterialId());
        return bomItem;
    }

    @Override
    public BomItem updateBomItem(BomItem bomItem) {
        bomItemMapper.updateById(bomItem);
        return bomItem;
    }

    @Override
    public void deleteBomItem(Long id) {
        bomItemMapper.deleteById(id);
        log.info("BOM item deleted: {}", id);
    }

    @Override
    public List<BomItem> listBomItems(Long bomId) {
        LambdaQueryWrapper<BomItem> query = new LambdaQueryWrapper<>();
        query.eq(BomItem::getBomId, bomId);
        query.eq(BomItem::getDeleted, 0);
        query.orderByAsc(BomItem::getSequence);
        return bomItemMapper.selectList(query);
    }

    @Override
    @Transactional
    public void validateBom(Long bomId) {
        Bom bom = bomMapper.selectById(bomId);
        if (bom == null) {
            throw new BizException("BOM not found: " + bomId);
        }

        List<BomItem> items = listBomItems(bomId);
        if (items.isEmpty()) {
            throw new BizException("BOM has no items: " + bom.getBomCode());
        }

        for (BomItem item : items) {
            Material material = materialMapper.selectById(item.getMaterialId());
            if (material == null) {
                throw new BizException("Material not found: id=" + item.getMaterialId()
                        + " in BOM: " + bom.getBomCode());
            }

            if (item.getMaterialId().equals(bom.getProductId())) {
                throw new BizException("Circular reference: material id=" + item.getMaterialId()
                        + " is the same as product in BOM: " + bom.getBomCode());
            }
        }

        bom.setStatus("VALIDATED");
        bomMapper.updateById(bom);
        log.info("BOM validated: {}", bom.getBomCode());
    }

    // ==================== Inventory ====================

    @Override
    public List<Inventory> listInventory(Long materialId, String warehouse) {
        LambdaQueryWrapper<Inventory> query = new LambdaQueryWrapper<>();
        if (materialId != null) {
            query.eq(Inventory::getMaterialId, materialId);
        }
        if (StringUtils.isNotBlank(warehouse)) {
            query.eq(Inventory::getWarehouse, warehouse);
        }
        // inventory 表无 deleted / create_time 列（见实体注释），按更新时间倒序
        query.orderByDesc(Inventory::getUpdateTime);
        return inventoryMapper.selectList(query);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Inventory adjustInventory(Long inventoryId, BigDecimal quantity, String remark) {
        if (quantity == null || quantity.compareTo(BigDecimal.ZERO) == 0) {
            throw new BizException("调整数量不能为 0");
        }
        Inventory inv = inventoryMapper.selectById(inventoryId);
        if (inv == null) {
            throw new BizException("Inventory not found: " + inventoryId);
        }
        BigDecimal oldQuantity = inv.getQuantity() == null ? BigDecimal.ZERO : inv.getQuantity();

        // 并发安全：把「加法」放到 SQL 里做（增量更新），而不是读-改-写绝对值。
        // 否则两个并发 +5 都会读到 10、都算出 15、都通过 WHERE，最后都写 15，丢一次增量。
        // {0} 占位符参数化，杜绝拼接注入。WHERE 上的 ge 只是防负库存的护栏，
        // 不再承担并发正确性（并发正确性由数据库对行的行锁 + 增量表达式保证）。
        BigDecimal minRequired = quantity.compareTo(BigDecimal.ZERO) >= 0 ? BigDecimal.ZERO : quantity.negate();
        int updated = inventoryMapper.update(null, new LambdaUpdateWrapper<Inventory>()
                .setSql("quantity = quantity + {0}", quantity)
                .eq(Inventory::getId, inventoryId)
                .ge(Inventory::getQuantity, minRequired)
                .set(Inventory::getLastTransactionTime, LocalDateTime.now()));
        if (updated == 0) {
            throw new BizException("库存不足或已被并发调整，当前库存=" + oldQuantity + "，调整量=" + quantity);
        }

        // 更新后重读，取真实的结存（可能已包含其它事务刚提交的增量），
        // 保证交易记录里的 balance_after 与库中实际值一致。
        Inventory latest = inventoryMapper.selectById(inventoryId);
        BigDecimal balanceAfter = latest != null && latest.getQuantity() != null
                ? latest.getQuantity()
                : oldQuantity.add(quantity);

        InventoryTransaction tx = new InventoryTransaction();
        tx.setTransactionNo(generateTransactionNo());
        tx.setMaterialId(inv.getMaterialId());
        tx.setTransactionType(quantity.compareTo(BigDecimal.ZERO) >= 0 ? "IN" : "OUT");
        tx.setQuantity(quantity);
        tx.setBalanceAfter(balanceAfter);
        tx.setBatchNo(inv.getBatchNo());
        tx.setReferenceType("ADJUST");
        tx.setReferenceId(inventoryId);
        tx.setRemark(remark);
        // create_by 在 DDL 中是 BIGINT，系统自动调整没有登录用户时留空
        tx.setCreateBy(com.mes.common.security.UserContext.getUserId());
        inventoryTransactionMapper.insert(tx);

        inv.setQuantity(balanceAfter);
        // available_quantity 为数据库生成列，仅用于响应展示，不做持久化赋值
        inv.setAvailableQuantity(balanceAfter.subtract(
                inv.getLockedQuantity() == null ? BigDecimal.ZERO : inv.getLockedQuantity()));
        inv.setLastTransactionTime(LocalDateTime.now());

        log.info("Inventory adjusted: id={}, old={}, new={}, delta={}", inventoryId, oldQuantity, balanceAfter, quantity);
        return inv;
    }

    @Override
    public List<InventoryTransaction> listTransactions(Long materialId, String transactionType) {
        LambdaQueryWrapper<InventoryTransaction> query = new LambdaQueryWrapper<>();
        if (materialId != null) {
            query.eq(InventoryTransaction::getMaterialId, materialId);
        }
        if (StringUtils.isNotBlank(transactionType)) {
            query.eq(InventoryTransaction::getTransactionType, transactionType);
        }
        // inventory_transaction 表无 deleted 列，不能按 deleted=0 过滤（否则 SQL 报 1054）
        query.orderByDesc(InventoryTransaction::getCreateTime);
        return inventoryTransactionMapper.selectList(query);
    }

    /**
     * 生成全局唯一的交易编号。
     * 原来的 {@code AtomicLong % 999999} 是 JVM 本地的：多副本部署或累计 100 万次调整后必然重复，
     * 而 transaction_no 上并没有唯一约束兜底，重复编号会让流水无法对账。
     * 这里改用 UUID 派生后缀，多副本天然不碰撞，也不需要额外基础设施。
     */
    private String generateTransactionNo() {
        String datePart = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String rand = UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        return "TX" + datePart + rand;
    }
}
