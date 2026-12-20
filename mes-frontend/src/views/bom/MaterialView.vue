<template>
  <div class="page-view basic-list-page">
    <div class="page-header">
      <div class="header-left">
        <div class="page-title">
          <el-icon size="24"><Box /></el-icon>
          <h1>{{ $t('物料管理') }}</h1>
        </div>
        <p class="page-desc">{{ $t('物料主数据 · 库存查询 · BOM关联') }}</p>
      </div>
      <div class="header-actions">
        <el-button v-if="canManage" type="primary" class="create-btn" @click="handleCreate"><el-icon><Plus /></el-icon>{{ $t('新建物料') }}</el-button>
      </div>
    </div>

    <div class="filter-bar">
      <el-input v-model="searchForm.keyword" :placeholder="$t('搜索物料名称或编码...')" clearable class="search-input" prefix-icon="Search" @keyup.enter="handleSearch" @clear="handleSearch" />
      <el-select v-model="searchForm.materialType" :placeholder="$t('全部类型')" clearable style="width:140px" @change="handleSearch">
        <el-option :label="$t('原材料')" value="RAW" /><el-option :label="$t('半成品')" value="SEMI" /><el-option :label="$t('成品')" value="FINISHED" /><el-option :label="$t('辅助材料')" value="SUPPLY" />
      </el-select>
      <el-button type="primary" :loading="loading" @click="handleSearch"><el-icon><Search /></el-icon>{{ $t('查询') }}</el-button>
      <el-button @click="handleReset"><el-icon><RefreshLeft /></el-icon>{{ $t('重置') }}</el-button>
      <i18n-t keypath="共 {n} 种物料" tag="span" class="result-count">
        <template #n><b>{{ pagination.total }}</b></template>
      </i18n-t>
    </div>

    <div class="table-wrapper">
      <div v-if="loading && !tableData.length" class="skeleton-wrap">
        <div v-for="i in 6" :key="i" class="skeleton-row">
          <el-skeleton animated>
            <template #template>
              <el-skeleton-item variant="rect" style="height: 44px; border-radius: 8px" />
            </template>
          </el-skeleton>
        </div>
      </div>
      <el-table v-else v-loading="loading" :data="tableData" stripe class="material-table" style="width:100%" :empty-text="$t('暂无物料数据')">
        <el-table-column type="index" label="#" width="56" align="center" />
        <el-table-column prop="materialCode" :label="$t('物料编码')" min-width="130">
          <template #default="{ row }"><span class="cell-code">{{ row.materialCode }}</span></template>
        </el-table-column>
        <el-table-column prop="materialName" :label="$t('物料名称')" min-width="180" show-overflow-tooltip />
        <el-table-column :label="$t('类型')" width="110" align="center">
          <template #default="{ row }"><el-tag :type="typeMap[row.materialType] || 'info'" size="small" effect="plain">{{ typeLabel(row.materialType) }}</el-tag></template>
        </el-table-column>
        <el-table-column prop="unit" :label="$t('单位')" width="70" align="center"><template #default="{ row }">{{ unitLabel(row.unit) }}</template></el-table-column>
        <el-table-column prop="spec" :label="$t('规格')" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">{{ row.spec || '-' }}</template>
        </el-table-column>
        <el-table-column prop="defaultPrice" :label="$t('单价')" width="110" align="right">
          <template #default="{ row }"><span class="price-text">{{ row.defaultPrice ? '¥' + Number(row.defaultPrice).toFixed(2) : '-' }}</span></template>
        </el-table-column>
        <el-table-column :label="$t('库存')" width="120" align="center">
          <template #default="{ row }">
            <span class="stock-chip" :class="{ 'is-low': Number(row.inventoryQuantity || 0) <= Number(row.minStock || 0) }">
              {{ Number(row.inventoryQuantity || 0) }}{{ unitLabel(row.unit) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="status" :label="$t('状态')" width="108" align="center">
          <template #default="{ row }"><el-tag :type="row.status === 'ACTIVE' ? 'success' : 'info'" size="small" effect="plain">{{ row.status === 'ACTIVE' ? $t('启用') : $t('停用') }}</el-tag></template>
        </el-table-column>
        <el-table-column v-if="canManage" :label="$t('操作')" width="240" fixed="right" align="center">
          <template #default="{ row }">
            <div class="action-group">
              <el-button text type="primary" size="small" @click="handleEdit(row)"><el-icon><Edit /></el-icon>{{ $t('编辑') }}</el-button>
              <el-button text type="primary" size="small" @click="openInventory(row)"><el-icon><Box /></el-icon>{{ $t('库存') }}</el-button>
              <el-button text type="danger" size="small" @click="handleDelete(row)"><el-icon><Delete /></el-icon>{{ $t('删除') }}</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>
      <div class="pagination-bar">
        <el-pagination v-model:current-page="pagination.page" v-model:page-size="pagination.size" small :total="pagination.total" :page-sizes="[10,20,50]" layout="total, sizes, prev, pager, next" background @size-change="handleSizeChange" @current-change="loadData" />
      </div>
    </div>

    <el-dialog v-model="dialogVisible" :title="form.id ? $t('编辑物料') : $t('新建物料')" width="900px" top="6vh" class="theme-dialog entity-dialog" :close-on-click-modal="false" @closed="resetForm">
      <el-form ref="materialFormRef" :model="form" :rules="rules" label-position="top" class="entity-form" @submit.prevent>
        <div class="entity-summary-bar">
          <div class="entity-summary-bar__main">
            <span class="entity-summary-bar__icon"><el-icon><Box /></el-icon></span>
            <div>
              <div class="entity-summary-bar__title">{{ form.id ? $t('编辑物料') : $t('新建物料') }}</div>
              <div class="entity-summary-bar__desc">{{ $t('维护物料编码、类型、规格、价格与库存阈值') }}</div>
            </div>
          </div>
          <div class="entity-summary-bar__tags">
            <el-tag v-if="form.materialCode" class="entity-summary-bar__badge" size="small" effect="plain">{{ form.materialCode }}</el-tag>
            <el-tag v-if="form.id" class="entity-summary-bar__badge" size="small" type="success" effect="plain">{{ $t('当前库存') }} {{ formatQty(form.inventoryQuantity) }}</el-tag>
          </div>
        </div>

        <section class="entity-section">
          <div class="entity-section__head">
            <span class="entity-section__icon"><el-icon><Box /></el-icon></span>
            <div>
              <div class="entity-section__title">{{ $t('基础属性') }}</div>
              <div class="entity-section__desc">{{ $t('用于列表展示、BOM 与库存关联') }}</div>
            </div>
          </div>
          <div class="entity-section__body">
            <div class="entity-grid">
              <el-form-item :label="$t('物料编码')" prop="materialCode">
                <el-input v-model="form.materialCode" :placeholder="$t('如 RAW-001')" maxlength="50" clearable />
                <div class="field-hint">{{ $t('物料编码建议使用字母、数字和横线组合') }}</div>
              </el-form-item>
              <el-form-item :label="$t('物料名称')" prop="materialName">
                <el-input v-model="form.materialName" :placeholder="$t('请输入{label}', { label: $t('名称') })" maxlength="100" clearable />
                <div class="field-hint">{{ $t('建议填写清晰物料名称，便于 BOM 与库存识别') }}</div>
              </el-form-item>
              <el-form-item :label="$t('类型')" prop="materialType">
                <el-select v-model="form.materialType" style="width: 100%">
                  <el-option :label="$t('原材料')" value="RAW" />
                  <el-option :label="$t('半成品')" value="SEMI" />
                  <el-option :label="$t('成品')" value="FINISHED" />
                  <el-option :label="$t('辅助材料')" value="SUPPLY" />
                </el-select>
                <div class="field-hint">{{ $t('类型会影响 BOM 产出校验与库存统计口径') }}</div>
              </el-form-item>
              <el-form-item :label="$t('状态')" prop="status">
                <el-radio-group v-model="form.status" class="status-choice">
                  <el-radio-button value="ACTIVE">
                    <el-icon><CircleCheck /></el-icon> {{ $t('启用') }}
                  </el-radio-button>
                  <el-radio-button value="INACTIVE">
                    <el-icon><CircleClose /></el-icon> {{ $t('停用') }}
                  </el-radio-button>
                </el-radio-group>
              </el-form-item>
            </div>
          </div>
        </section>

        <section class="entity-section">
          <div class="entity-section__head">
            <span class="entity-section__icon"><el-icon><PriceTag /></el-icon></span>
            <div>
              <div class="entity-section__title">{{ $t('规格与价格') }}</div>
              <div class="entity-section__desc">{{ $t('用于采购参考、成本估算与库存金额') }}</div>
            </div>
          </div>
          <div class="entity-section__body">
            <div class="entity-grid">
              <el-form-item :label="$t('单位')" prop="unit">
                <el-select v-model="form.unit" style="width: 100%" allow-create filterable>
                  <el-option :label="$t('个')" value="pcs" />
                  <el-option :label="$t('张')" value="sheet" />
                  <el-option label="kg" value="kg" />
                  <el-option :label="$t('米')" value="m" />
                  <el-option :label="$t('件')" value="件" />
                  <el-option :label="$t('桶')" value="pail" />
                </el-select>
                <div class="field-hint">{{ $t('支持选择常用单位或直接输入自定义单位') }}</div>
              </el-form-item>
              <el-form-item :label="$t('单价')" prop="defaultPrice">
                <el-input-number v-model="form.defaultPrice" :precision="2" :min="0" controls-position="right" style="width: 100%" />
                <div class="field-hint">{{ $t('默认单价为不含税参考价时可填写 0，AI 检查会给出提醒') }}</div>
              </el-form-item>
              <el-form-item class="span-2" :label="$t('规格型号')" prop="spec">
                <el-input v-model="form.spec" :placeholder="$t('如 1200x800x2mm')" maxlength="200" clearable />
                <div class="field-hint">{{ $t('规格型号可填写尺寸、材质或型号信息') }}</div>
              </el-form-item>
            </div>
          </div>
        </section>

        <section class="entity-section">
          <div class="entity-section__head">
            <span class="entity-section__icon"><el-icon><Odometer /></el-icon></span>
            <div>
              <div class="entity-section__title">{{ $t('库存阈值') }}</div>
              <div class="entity-section__desc">{{ $t('用于低库存预警与库存健康判断') }}</div>
            </div>
          </div>
          <div class="entity-section__body">
            <div class="entity-grid">
              <el-form-item :label="$t('最低库存')" prop="minStock">
                <el-input-number v-model="form.minStock" :min="0" :precision="2" controls-position="right" style="width: 100%" />
              </el-form-item>
              <el-form-item :label="$t('最高库存')" prop="maxStock">
                <el-input-number v-model="form.maxStock" :min="0" :precision="2" controls-position="right" style="width: 100%" />
                <div class="field-hint">{{ $t('最低库存与最高库存均为 0 时，不启用低库存预警') }}</div>
              </el-form-item>
            </div>
          </div>
        </section>

        <section class="entity-section">
          <div class="entity-section__head">
            <span class="entity-section__icon"><el-icon><Document /></el-icon></span>
            <div>
              <div class="entity-section__title">{{ $t('说明备注') }}</div>
              <div class="entity-section__desc">{{ $t('补充用途、材质或采购注意事项') }}</div>
            </div>
          </div>
          <div class="entity-section__body">
            <el-form-item :label="$t('备注')" prop="description">
              <el-input v-model="form.description" type="textarea" :rows="3" maxlength="300" show-word-limit :placeholder="$t('可选，填写物料说明')" />
            </el-form-item>
          </div>
        </section>

        <AiFormCheck ref="aiCheckRef" entity-type="material" :payload="materialCheckPayload" :context="materialCheckContext" />
      </el-form>
      <template #footer>
        <div class="entity-dialog-footer">
          <span class="entity-dialog-footer__tip"><el-icon><MagicStick /></el-icon>{{ $t('保存前可先运行 AI 检查编码、单价与库存区间') }}</span>
          <div class="entity-dialog-footer__actions">
            <el-button :disabled="saving" @click="dialogVisible = false">{{ $t('取消') }}</el-button>
            <el-button type="primary" :loading="saving" @click="handleSubmit">{{ $t('保存') }}</el-button>
          </div>
        </div>
      </template>
    </el-dialog>

    <el-dialog v-model="inventoryVisible" :title="inventoryTitle" width="960px" top="5vh" class="theme-dialog entity-dialog" :close-on-click-modal="false" @closed="resetInventory">
      <div class="inventory-dialog">
        <div v-if="inventoryMaterial" class="inventory-hero">
          <div class="inventory-hero-main">
            <span class="cell-code">{{ inventoryMaterial.materialCode }}</span>
            <span class="inventory-hero-name">{{ inventoryMaterial.materialName }}</span>
            <el-tag size="small" effect="plain" :type="typeMap[inventoryMaterial.materialType] || 'info'">{{ typeLabel(inventoryMaterial.materialType) }}</el-tag>
          </div>
          <div class="inventory-hero-stats">
            <div class="inventory-stat">
              <span>{{ $t('总库存') }}</span>
              <b>{{ formatQty(inventoryTotal) }} {{ unitLabel(inventoryMaterial.unit) }}</b>
            </div>
            <div class="inventory-stat">
              <span>{{ $t('可用库存') }}</span>
              <b>{{ formatQty(inventoryAvailable) }} {{ unitLabel(inventoryMaterial.unit) }}</b>
            </div>
            <div class="inventory-stat">
              <span>{{ $t('最低库存') }}</span>
              <b>{{ formatQty(inventoryMaterial.minStock) }}</b>
            </div>
            <div class="inventory-stat">
              <span>{{ $t('最高库存') }}</span>
              <b>{{ formatQty(inventoryMaterial.maxStock) }}</b>
            </div>
          </div>
        </div>

        <div class="inventory-block">
          <div class="inventory-block-head">
            <span class="inventory-block-title">{{ $t('库存记录') }}</span>
            <div class="inventory-block-actions">
              <el-button v-if="canManage" size="small" type="primary" plain @click="openCreateInventory">
                <el-icon><Plus /></el-icon>{{ $t('新增库存') }}
              </el-button>
              <el-button size="small" :loading="inventoryLoading" @click="loadInventory">
                <el-icon><Refresh /></el-icon>{{ $t('刷新') }}
              </el-button>
            </div>
          </div>
          <el-table v-loading="inventoryLoading" :data="inventoryRows" size="small" stripe :empty-text="$t('暂无库存记录')" style="width: 100%">
            <el-table-column prop="warehouse" :label="$t('仓库')" min-width="110">
              <template #default="{ row }">{{ row.warehouse || '-' }}</template>
            </el-table-column>
            <el-table-column prop="batchNo" :label="$t('批次')" min-width="110">
              <template #default="{ row }">{{ row.batchNo || '-' }}</template>
            </el-table-column>
            <el-table-column prop="quantity" :label="$t('库存数量')" width="104" align="right">
              <template #default="{ row }"><span class="qty-strong">{{ formatQty(row.quantity) }}</span></template>
            </el-table-column>
            <el-table-column prop="lockedQuantity" :label="$t('锁定数量')" width="104" align="right">
              <template #default="{ row }">{{ formatQty(row.lockedQuantity) }}</template>
            </el-table-column>
            <el-table-column prop="availableQuantity" :label="$t('可用数量')" width="104" align="right">
              <template #default="{ row }">
                <span :class="['qty-available', { 'is-zero': Number(row.availableQuantity || 0) <= 0 }]">{{ formatQty(row.availableQuantity) }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="lastTransactionTime" :label="$t('最近变动')" width="146" align="center">
              <template #default="{ row }">{{ formatDateTime(row.lastTransactionTime) }}</template>
            </el-table-column>
            <el-table-column v-if="canManage" :label="$t('操作')" width="82" align="center" fixed="right">
              <template #default="{ row }">
                <el-button text type="primary" size="small" @click="handleAdjust(row)">{{ $t('调整') }}</el-button>
              </template>
            </el-table-column>
          </el-table>
        </div>

        <div class="inventory-block">
          <div class="inventory-block-head">
            <span class="inventory-block-title">{{ $t('库存流水') }}</span>
            <span class="inventory-block-count">{{ transactionRows.length }}</span>
          </div>
          <el-table v-loading="inventoryLoading" :data="transactionRows" size="small" stripe max-height="230" :empty-text="$t('暂无库存流水')" style="width: 100%">
            <el-table-column prop="createTime" :label="$t('时间')" width="146">
              <template #default="{ row }">{{ formatDateTime(row.createTime) }}</template>
            </el-table-column>
            <el-table-column prop="transactionNo" :label="$t('单号')" min-width="150">
              <template #default="{ row }"><span class="mono-text">{{ row.transactionNo || '-' }}</span></template>
            </el-table-column>
            <el-table-column prop="transactionType" :label="$t('交易类型')" width="92" align="center">
              <template #default="{ row }">
                <el-tag size="small" effect="plain" :type="txTagType(row.transactionType)">{{ txTypeLabel(row.transactionType) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="quantity" :label="$t('数量')" width="100" align="right">
              <template #default="{ row }">
                <span :class="Number(row.quantity) >= 0 ? 'qty-positive' : 'qty-negative'">{{ formatSignedQty(row.quantity) }}</span>
              </template>
            </el-table-column>
            <el-table-column prop="balanceAfter" :label="$t('结存')" width="100" align="right">
              <template #default="{ row }">{{ formatQty(row.balanceAfter) }}</template>
            </el-table-column>
            <el-table-column prop="batchNo" :label="$t('批次')" width="100">
              <template #default="{ row }">{{ row.batchNo || '-' }}</template>
            </el-table-column>
            <el-table-column prop="remark" :label="$t('备注')" min-width="120" show-overflow-tooltip>
              <template #default="{ row }">{{ row.remark || '-' }}</template>
            </el-table-column>
          </el-table>
        </div>
      </div>
      <template #footer>
        <el-button @click="inventoryVisible = false">{{ $t('关闭') }}</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="initVisible" :title="initTitle" width="560px" append-to-body class="theme-dialog entity-dialog entity-dialog--compact" :close-on-click-modal="false" @closed="resetInitForm">
      <el-form ref="initFormRef" :model="initForm" :rules="initRules" label-position="top" class="entity-form" @submit.prevent>
        <div class="entity-summary-bar">
          <div class="entity-summary-bar__main">
            <span class="entity-summary-bar__icon"><el-icon><Box /></el-icon></span>
            <div>
              <div class="entity-summary-bar__title">{{ initTitle }}</div>
              <div class="entity-summary-bar__desc">{{ $t('为尚无库存的物料或在新的仓库/批次下创建库存记录') }}</div>
            </div>
          </div>
        </div>
        <section class="entity-section">
          <div class="entity-section__head">
            <span class="entity-section__icon"><el-icon><Box /></el-icon></span>
            <div>
              <div class="entity-section__title">{{ $t('库存信息') }}</div>
              <div class="entity-section__desc">{{ $t('库存记录是在仓库与批次维度跟踪库存的基础') }}</div>
            </div>
          </div>
          <div class="entity-section__body">
            <div class="entity-grid">
              <el-form-item :label="$t('仓库')" prop="warehouse">
                <el-input v-model="initForm.warehouse" maxlength="50" clearable :placeholder="$t('如 主仓库（留空默认主仓库）')" />
              </el-form-item>
              <el-form-item :label="$t('批次')" prop="batchNo">
                <el-input v-model="initForm.batchNo" maxlength="100" clearable :placeholder="$t('如 INIT-BATCH（留空为 DEFAULT）')" />
              </el-form-item>
              <el-form-item class="span-2" :label="$t('库存数量')" prop="quantity">
                <el-input-number v-model="initForm.quantity" :min="0.01" :precision="2" :step="1" controls-position="right" style="width: 100%" />
              </el-form-item>
              <el-form-item class="span-2" :label="$t('备注')" prop="remark">
                <el-input v-model="initForm.remark" type="textarea" :rows="2" maxlength="200" show-word-limit :placeholder="$t('可选，填写备注')" />
              </el-form-item>
            </div>
          </div>
        </section>
        <AiFormCheck ref="initAiRef" entity-type="inventoryInit" :payload="initCheckPayload" :context="initCheckContext" />
      </el-form>
      <template #footer>
        <div class="entity-dialog-footer">
          <span class="entity-dialog-footer__tip"><el-icon><MagicStick /></el-icon>{{ $t('确认库存信息后保存，将自动生成入库流水') }}</span>
          <div class="entity-dialog-footer__actions">
            <el-button :disabled="initSaving" @click="initVisible = false">{{ $t('取消') }}</el-button>
            <el-button type="primary" :loading="initSaving" @click="submitCreateInventory">{{ $t('确定') }}</el-button>
          </div>
        </div>
      </template>
    </el-dialog>

    <el-dialog v-model="adjustVisible" :title="adjustTitle" width="560px" append-to-body class="theme-dialog entity-dialog entity-dialog--compact" :close-on-click-modal="false" @closed="resetAdjustForm">
      <el-form ref="adjustFormRef" :model="adjustForm" :rules="adjustRules" label-position="top" class="entity-form" @submit.prevent>
        <div class="entity-summary-bar">
          <div class="entity-summary-bar__main">
            <span class="entity-summary-bar__icon"><el-icon><Refresh /></el-icon></span>
            <div>
              <div class="entity-summary-bar__title">{{ adjustTitle }}</div>
              <div class="entity-summary-bar__desc">{{ $t('库存调整会同步更新库存数量并记录流水') }}</div>
            </div>
          </div>
        </div>
        <div v-if="adjustRow" class="adjust-summary">
          <div class="adjust-summary-row"><span>{{ $t('仓库') }}</span><b>{{ adjustRow.warehouse || '-' }}</b></div>
          <div class="adjust-summary-row"><span>{{ $t('批次') }}</span><b>{{ adjustRow.batchNo || '-' }}</b></div>
          <div class="adjust-summary-row"><span>{{ $t('当前库存') }}</span><b>{{ formatQty(adjustRow.quantity) }}</b></div>
          <div class="adjust-summary-row"><span>{{ $t('可用库存') }}</span><b>{{ formatQty(adjustRow.availableQuantity) }}</b></div>
        </div>
        <section class="entity-section">
          <div class="entity-section__head">
            <span class="entity-section__icon"><el-icon><Edit /></el-icon></span>
            <div>
              <div class="entity-section__title">{{ $t('库存调整') }}</div>
              <div class="entity-section__desc">{{ $t('出库数量不能超过可用库存，锁定库存将自动保留') }}</div>
            </div>
          </div>
          <div class="entity-section__body">
            <el-form-item :label="$t('调整方式')" prop="mode">
              <el-radio-group v-model="adjustForm.mode" class="status-choice">
                <el-radio-button value="in">
                  <el-icon><Plus /></el-icon> {{ $t('入库') }}
                </el-radio-button>
                <el-radio-button value="out">
                  <el-icon><Minus /></el-icon> {{ $t('出库') }}
                </el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item :label="$t('调整数量')" prop="amount">
              <el-input-number v-model="adjustForm.amount" :min="0.01" :precision="2" :step="1" controls-position="right" style="width: 100%" />
            </el-form-item>
            <el-form-item :label="$t('调整原因')" prop="remark">
              <el-input v-model="adjustForm.remark" type="textarea" :rows="2" maxlength="200" show-word-limit :placeholder="$t('可选，填写调整原因')" />
            </el-form-item>
          </div>
        </section>
        <AiFormCheck ref="adjustAiRef" entity-type="inventoryAdjust" :payload="adjustCheckPayload" :context="adjustCheckContext" />
      </el-form>
      <template #footer>
        <div class="entity-dialog-footer">
          <span class="entity-dialog-footer__tip"><el-icon><MagicStick /></el-icon>{{ $t('保存前可先运行 AI 输入检查') }}</span>
          <div class="entity-dialog-footer__actions">
            <el-button :disabled="adjusting" @click="adjustVisible = false">{{ $t('取消') }}</el-button>
            <el-button type="primary" :loading="adjusting" @click="submitAdjust">{{ $t('确定') }}</el-button>
          </div>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Box, Plus, Refresh, Edit, Delete, Search, RefreshLeft } from '@element-plus/icons-vue'
import request from '@/api'
import { useUserStore } from '@/stores/user'
import AiFormCheck from '@/components/common/AiFormCheck.vue'

const { t } = useI18n()
const userStore = useUserStore()
const canManage = computed(() => ['ADMIN', 'MANAGER'].includes(String(userStore.userInfo?.role || '')))

const loading = ref(false)
const saving = ref(false)
const tableData = ref<any[]>([])
const dialogVisible = ref(false)
const materialFormRef = ref()
const searchForm = reactive({ keyword: '', materialType: '' })
const pagination = reactive({ page: 1, size: 20, total: 0 })
const form = reactive<any>({})
const rules = computed(() => ({
  materialCode: [{ required: true, message: t('请输入{label}', { label: t('物料编码') }), trigger: 'blur' }],
  materialName: [{ required: true, message: t('请输入{label}', { label: t('物料名称') }), trigger: 'blur' }],
  materialType: [{ required: true, message: t('请选择{label}', { label: t('物料类型') }), trigger: 'change' }],
  unit: [{ required: true, message: t('请选择{label}', { label: t('单位') }), trigger: 'change' }],
  status: [{ required: true, message: t('请选择{label}', { label: t('状态') }), trigger: 'change' }],
  maxStock: [{
    validator: (_rule: any, value: any, callback: any) => {
      if (Number(value || 0) < Number(form.minStock || 0)) callback(new Error(t('最高库存不能小于最低库存')))
      else callback()
    },
    trigger: 'change'
  }]
}))

const aiCheckRef = ref()
const initAiRef = ref()
const adjustAiRef = ref()
const materialCheckPayload = computed(() => ({
  materialCode: form.materialCode?.trim() || '',
  materialName: form.materialName?.trim() || '',
  materialType: form.materialType || 'RAW',
  unit: String(form.unit || '').trim(),
  spec: form.spec?.trim() || '',
  defaultPrice: Number(form.defaultPrice || 0),
  minStock: Number(form.minStock || 0),
  maxStock: Number(form.maxStock || 0),
  status: form.status || 'ACTIVE',
  description: form.description?.trim() || '',
}))
const materialCheckContext = computed(() => ({
  currentStock: Number(form.inventoryQuantity || 0),
  isEdit: form.id !== undefined && form.id !== null && form.id !== '',
}))

const inventoryVisible = ref(false)
const inventoryLoading = ref(false)
const inventoryMaterial = ref<any>(null)
const inventoryRows = ref<any[]>([])
const transactionRows = ref<any[]>([])
const initVisible = ref(false)
const initSaving = ref(false)
const initFormRef = ref()
const initForm = reactive({ warehouse: '主仓库', batchNo: 'INIT-BATCH', quantity: 1, remark: '' })
const adjustVisible = ref(false)
const adjusting = ref(false)
const adjustRow = ref<any>(null)
const adjustFormRef = ref()
const adjustForm = reactive<{ mode: 'in' | 'out'; amount: number; remark: string }>({ mode: 'in', amount: 1, remark: '' })
const initCheckPayload = computed(() => ({
  warehouse: initForm.warehouse?.trim() || '',
  batchNo: initForm.batchNo?.trim() || '',
  quantity: Number(initForm.quantity || 0),
  remark: initForm.remark?.trim() || '',
}))
const initCheckContext = computed(() => {
  const warehouse = initForm.warehouse?.trim() || '主仓库'
  const batchNo = initForm.batchNo?.trim() || 'DEFAULT'
  const hasDuplicate = inventoryRows.value.some((row: any) =>
    String(row.warehouse || '').trim() === warehouse && String(row.batchNo || '').trim() === batchNo,
  )
  return { hasDuplicate }
})
const adjustCheckPayload = computed(() => ({
  mode: adjustForm.mode,
  amount: Number(adjustForm.amount || 0),
  remark: adjustForm.remark?.trim() || '',
}))
const adjustCheckContext = computed(() => ({
  availableQuantity: Number(adjustRow.value?.availableQuantity || 0),
  quantity: Number(adjustRow.value?.quantity || 0),
}))

const inventoryTitle = computed(() => {
  const m = inventoryMaterial.value
  const name = m ? `${m.materialCode || ''} ${m.materialName || ''}`.trim() : ''
  return t('库存管理 - {name}', { name })
})
const initTitle = computed(() => {
  const m = inventoryMaterial.value
  const name = m ? `${m.materialCode || ''} ${m.materialName || ''}`.trim() : ''
  return t('新增库存 - {name}', { name })
})
const adjustTitle = computed(() => {
  const m = inventoryMaterial.value
  return t('调整库存 - {name}', { name: m?.materialName || '' })
})
const inventoryTotal = computed(() => inventoryRows.value.reduce((sum, row) => sum + Number(row.quantity || 0), 0))
const inventoryAvailable = computed(() => inventoryRows.value.reduce((sum, row) => sum + Number(row.availableQuantity || 0), 0))
const initRules = computed(() => ({
  quantity: [{
    validator: (_rule: any, value: any, callback: any) => {
      const quantity = Number(value)
      if (!Number.isFinite(quantity) || quantity <= 0) callback(new Error(t('库存数量必须大于0')))
      else callback()
    },
    trigger: 'change'
  }]
}))
const adjustRules = computed(() => ({
  amount: [{
    validator: (_rule: any, value: any, callback: any) => {
      const amount = Number(value)
      if (!Number.isFinite(amount) || amount <= 0) {
        callback(new Error(t('调整数量必须大于0')))
        return
      }
      if (adjustForm.mode === 'out' && amount > Number(adjustRow.value?.availableQuantity || 0)) {
        callback(new Error(t('出库数量不能超过可用库存')))
        return
      }
      callback()
    },
    trigger: 'change'
  }]
}))

function resetForm() {
  materialFormRef.value?.clearValidate?.()
  saving.value = false
  aiCheckRef.value?.reset?.()
}
const handleSearch = () => {
  pagination.page = 1
  loadData()
}
const handleReset = () => {
  searchForm.keyword = ''
  searchForm.materialType = ''
  pagination.page = 1
  loadData()
}
const handleSizeChange = () => {
  pagination.page = 1
  loadData()
}

const typeMap: Record<string, string> = {
  RAW: 'warning', SEMI: 'primary', FINISHED: 'success', SUPPLY: 'info',
  '原材料': 'warning', '半成品': 'primary', '成品': 'success', '辅助': 'info',
}
function typeLabel(v: string) {
  const m: Record<string, string> = {
    RAW: t('原材料'), SEMI: t('半成品'), FINISHED: t('成品'), SUPPLY: t('辅助材料'),
    '原材料': t('原材料'), '半成品': t('半成品'), '成品': t('成品'), '辅助': t('辅助材料'),
  }
  return m[v] || v
}
function unitLabel(v: string) {
  const m: Record<string, string> = {
    pcs: t('个'), sheet: t('张'), kg: 'kg', m: 'm', '件': t('件'), pail: t('桶'),
    '个': t('个'), '张': t('张'), '米': t('米'), '桶': t('桶'),
  }
  return m[v] || v || ''
}

async function loadData() {
  loading.value = true
  try {
    const res = await request({ url: '/dashboard/material/list', method: 'get', params: { ...searchForm, page: pagination.page, size: pagination.size } })
    const d = res?.data || res || []
    tableData.value = d.records || []
    pagination.total = d.total || 0
    const maxPage = Math.max(1, Math.ceil(pagination.total / pagination.size))
    if (pagination.page > maxPage) {
      pagination.page = maxPage
      await loadData()
    }
  } catch { ElMessage.error(t('加载失败')) }
  finally { loading.value = false }
}

function handleCreate() {
  Object.assign(form, { id: undefined, materialCode: '', materialName: '', materialType: 'RAW', unit: 'pcs', spec: '', defaultPrice: 0, minStock: 0, maxStock: 0, status: 'ACTIVE', description: '', inventoryQuantity: 0 })
  dialogVisible.value = true
  aiCheckRef.value?.reset?.()
  materialFormRef.value?.clearValidate?.()
}

function handleEdit(row: any) {
  Object.assign(form, {
    id: row.id,
    materialCode: row.materialCode || '',
    materialName: row.materialName || '',
    materialType: row.materialType || 'RAW',
    unit: row.unit || 'pcs',
    spec: row.spec || '',
    defaultPrice: row.defaultPrice ?? 0,
    minStock: row.minStock ?? 0,
    maxStock: row.maxStock ?? 0,
    status: row.status || 'ACTIVE',
    description: row.description || '',
    inventoryQuantity: row.inventoryQuantity ?? 0,
  })
  dialogVisible.value = true
  aiCheckRef.value?.reset?.()
  materialFormRef.value?.clearValidate?.()
}

async function handleSubmit() {
  if (saving.value) return
  const valid = await materialFormRef.value?.validate().catch(() => false)
  if (valid === false) return
  saving.value = true
  try {
    const payload = {
      ...(form.id ? { id: form.id } : {}),
      materialCode: form.materialCode?.trim(),
      materialName: form.materialName?.trim(),
      materialType: form.materialType,
      unit: String(form.unit || '').trim(),
      spec: form.spec?.trim() || '',
      defaultPrice: Number(form.defaultPrice || 0),
      minStock: Number(form.minStock || 0),
      maxStock: Number(form.maxStock || 0),
      status: form.status || 'ACTIVE',
      description: form.description?.trim() || '',
    }
    if (form.id) { await request({ url: `/dashboard/material/${form.id}`, method: 'put', data: payload }); ElMessage.success(t('更新成功')) }
    else { await request({ url: '/dashboard/material', method: 'post', data: payload }); ElMessage.success(t('创建成功')) }
    dialogVisible.value = false; loadData()
  } catch (e: any) { ElMessage.error(e?.response?.data?.message || e?.message || t('保存失败')) }
  finally { saving.value = false }
}

function handleDelete(row: any) {
  ElMessageBox.confirm(t('确认删除「{name}」？', { name: row.materialName }), t('删除确认'), { type: 'warning', confirmButtonText: t('删除'), cancelButtonText: t('取消') })
    .then(async () => {
      try {
        await request({ url: `/dashboard/material/${row.id}`, method: 'delete' })
        ElMessage.success(t('已删除'))
        loadData()
      } catch (e: any) {
        ElMessage.error(e?.response?.data?.message || e?.message || t('删除失败'))
      }
    }).catch(() => {})
}

function formatQty(value: any) {
  const n = Number(value)
  return Number.isFinite(n) ? String(Number(n.toFixed(2))) : '0'
}
function formatSignedQty(value: any) {
  const n = Number(value)
  if (!Number.isFinite(n)) return '0'
  return `${n > 0 ? '+' : ''}${formatQty(n)}`
}
function formatDateTime(value: any) {
  if (!value) return '-'
  return String(value).replace('T', ' ').substring(0, 16)
}
function txTypeLabel(type: string) {
  const map: Record<string, string> = {
    RECEIVE: t('入库'), ISSUE: t('出库'), TRANSFER: t('调拨'), ADJUST: t('调整'), RETURN: t('退回'),
  }
  return map[String(type || '').toUpperCase()] || type || '-'
}
function txTagType(type: string): 'success' | 'warning' | 'primary' | 'info' | 'danger' {
  const map: Record<string, 'success' | 'warning' | 'primary' | 'info' | 'danger'> = {
    RECEIVE: 'success', ISSUE: 'danger', TRANSFER: 'primary', ADJUST: 'warning', RETURN: 'info',
  }
  return map[String(type || '').toUpperCase()] || 'info'
}
function listFrom(res: any) {
  const payload = res?.data ?? res
  if (Array.isArray(payload)) return payload
  if (Array.isArray(payload?.records)) return payload.records
  return []
}

async function openInventory(row: any) {
  inventoryMaterial.value = row
  inventoryRows.value = []
  transactionRows.value = []
  inventoryVisible.value = true
  await loadInventory()
}

async function loadInventory() {
  const materialId = inventoryMaterial.value?.id
  if (!materialId) return
  inventoryLoading.value = true
  try {
    const [invResult, txResult] = await Promise.allSettled([
      request({ url: '/dashboard/inventory/list', method: 'get', params: { materialId } }),
      request({ url: '/dashboard/inventory/transaction/list', method: 'get', params: { materialId } }),
    ])
    let failed = false
    if (invResult.status === 'fulfilled') inventoryRows.value = listFrom(invResult.value)
    else { inventoryRows.value = []; failed = true }
    if (txResult.status === 'fulfilled') transactionRows.value = listFrom(txResult.value)
    else { transactionRows.value = []; failed = true }
    if (failed) ElMessage.error(t('获取库存失败'))
  } finally {
    inventoryLoading.value = false
  }
}

function resetInventory() {
  initVisible.value = false
  adjustVisible.value = false
  inventoryMaterial.value = null
  inventoryRows.value = []
  transactionRows.value = []
  inventoryLoading.value = false
}

function openCreateInventory() {
  initForm.warehouse = '主仓库'
  initForm.batchNo = 'INIT-BATCH'
  initForm.quantity = 1
  initForm.remark = ''
  initVisible.value = true
  initAiRef.value?.reset?.()
}

function resetInitForm() {
  initForm.warehouse = '主仓库'
  initForm.batchNo = 'INIT-BATCH'
  initForm.quantity = 1
  initForm.remark = ''
  initSaving.value = false
  initFormRef.value?.clearValidate?.()
  initAiRef.value?.reset?.()
}

async function submitCreateInventory() {
  if (initSaving.value || !inventoryMaterial.value?.id) return
  const valid = await initFormRef.value?.validate().catch(() => false)
  if (valid === false) return
  initSaving.value = true
  try {
    await request({
      url: '/dashboard/inventory',
      method: 'post',
      data: {
        materialId: inventoryMaterial.value.id,
        warehouse: initForm.warehouse?.trim() || '',
        batchNo: initForm.batchNo?.trim() || '',
        quantity: Number(Number(initForm.quantity || 0).toFixed(2)),
        remark: initForm.remark?.trim() || '',
      },
    })
    ElMessage.success(t('库存记录已创建'))
    initVisible.value = false
    await loadInventory()
    loadData()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('创建失败'))
  } finally {
    initSaving.value = false
  }
}

function handleAdjust(row: any) {
  adjustRow.value = row
  adjustForm.mode = 'in'
  adjustForm.amount = 1
  adjustForm.remark = ''
  adjustVisible.value = true
  adjustAiRef.value?.reset?.()
}

function resetAdjustForm() {
  adjustRow.value = null
  adjustForm.mode = 'in'
  adjustForm.amount = 1
  adjustForm.remark = ''
  adjusting.value = false
  adjustFormRef.value?.clearValidate?.()
  adjustAiRef.value?.reset?.()
}

async function submitAdjust() {
  if (adjusting.value || !adjustRow.value) return
  const valid = await adjustFormRef.value?.validate().catch(() => false)
  if (valid === false) return
  adjusting.value = true
  try {
    const amount = Number(adjustForm.amount || 0)
    const signedQuantity = Number((adjustForm.mode === 'out' ? -amount : amount).toFixed(2))
    await request({
      url: '/dashboard/inventory/adjust',
      method: 'post',
      data: {
        inventoryId: adjustRow.value.id,
        quantity: signedQuantity,
        remark: adjustForm.remark?.trim() || '',
      },
    })
    ElMessage.success(t('库存调整成功'))
    adjustVisible.value = false
    await loadInventory()
    loadData()
  } catch (e: any) {
    ElMessage.error(e?.response?.data?.message || e?.message || t('调整失败'))
  } finally {
    adjusting.value = false
  }
}

onMounted(() => loadData())
</script>

<style scoped>
.page-view { display: flex; flex-direction: column; gap: 16px; min-height: 100%; }

.search-input { width: 260px; }

.result-count {
  margin-left: auto;
  font-size: 12px;
  color: var(--text-tertiary);
  padding: 5px 12px;
  border-radius: 999px;
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
  white-space: nowrap;
}
.result-count b { color: var(--accent); font-weight: 700; margin: 0 2px; }

.skeleton-wrap { display: flex; flex-direction: column; gap: 8px; padding: 16px; }

.table-wrapper {
  background: var(--bg-card);
  border: 1px solid var(--border-color);
  border-radius: 16px;
  overflow: hidden;
  box-shadow: var(--shadow-sm);
}
.table-wrapper :deep(.material-table) { background: transparent; }
.table-wrapper :deep(.el-table__header-wrapper th.el-table__cell) {
  background: var(--bg-hover) !important;
  border-bottom: 1px solid var(--border-color) !important;
}
.cell-code {
  font-family: 'SF Mono', Consolas, monospace;
  color: var(--accent);
  font-weight: 600;
  font-size: 12.5px;
  letter-spacing: .2px;
  padding: 3px 8px;
  border-radius: 7px;
  background: var(--accent-light);
  border: 1px solid rgba(59, 130, 246, 0.2);
  display: inline-block;
  white-space: nowrap;
}
.price-text { font-family: 'SF Mono', Consolas, monospace; font-weight: 600; color: var(--text-primary); white-space: nowrap; }
.stock-chip {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 64px;
  padding: 2px 9px;
  border-radius: 999px;
  font-family: 'SF Mono', Consolas, monospace;
  font-size: 12px;
  font-weight: 600;
  color: var(--success);
  background: var(--success-light);
  border: 1px solid rgba(16, 185, 129, 0.22);
  white-space: nowrap;
}
.stock-chip.is-low {
  color: var(--danger);
  background: var(--danger-light);
  border-color: rgba(239, 68, 68, 0.28);
}
.action-group { display: inline-flex; align-items: center; justify-content: center; gap: 2px; white-space: nowrap; }
.action-group :deep(.el-button) { margin: 0 !important; padding: 4px 7px !important; }

.pagination-bar {
  display: flex;
  justify-content: flex-end;
  padding: 12px 16px;
  border-top: 1px solid var(--border-light);
  background: var(--bg-card);
}

.inventory-dialog { display: flex; flex-direction: column; gap: 16px; }
.inventory-hero {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 14px 16px;
  border: 1px solid var(--border-color);
  border-radius: 12px;
  background: var(--bg-hover);
}
.inventory-hero-main { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.inventory-hero-name { font-size: 15px; font-weight: 600; color: var(--text-primary); }
.inventory-hero-stats { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; }
.inventory-stat {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 8px 10px;
  border: 1px solid var(--border-light);
  border-radius: 10px;
  background: var(--bg-card);
}
.inventory-stat span { font-size: 12px; color: var(--text-tertiary); }
.inventory-stat b { font-size: 14px; color: var(--text-primary); font-family: 'SF Mono', Consolas, monospace; }
.inventory-block { display: flex; flex-direction: column; gap: 8px; }
.inventory-block-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.inventory-block-actions { display: flex; align-items: center; gap: 6px; }
.inventory-block-actions :deep(.el-button) { margin-left: 0 !important; }
.inventory-block-title { font-size: 14px; font-weight: 600; color: var(--text-primary); }
.inventory-block-count {
  font-size: 12px;
  color: var(--text-tertiary);
  padding: 1px 9px;
  border-radius: 999px;
  background: var(--bg-hover);
  border: 1px solid var(--border-light);
}
.inventory-dialog :deep(.el-table th.el-table__cell) { background: var(--bg-hover); }
.qty-strong { font-family: 'SF Mono', Consolas, monospace; font-weight: 600; color: var(--text-primary); }
.qty-available { font-family: 'SF Mono', Consolas, monospace; font-weight: 600; color: var(--success); }
.qty-available.is-zero { color: var(--danger); }
.qty-positive { font-family: 'SF Mono', Consolas, monospace; font-weight: 600; color: var(--success); }
.qty-negative { font-family: 'SF Mono', Consolas, monospace; font-weight: 600; color: var(--danger); }
.mono-text { font-family: 'SF Mono', Consolas, monospace; font-size: 12px; color: var(--text-secondary); }
.adjust-summary {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-bottom: 14px;
  padding: 12px 14px;
  border: 1px solid var(--border-light);
  border-radius: 10px;
  background: var(--bg-hover);
}
.adjust-summary-row { display: flex; justify-content: space-between; gap: 12px; font-size: 13px; }
.adjust-summary-row span { color: var(--text-tertiary); }
.adjust-summary-row b { color: var(--text-primary); font-weight: 600; }
@media (max-width: 720px) {
  .inventory-hero-stats { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
</style>