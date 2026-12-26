# 2026-12-26 后端改动与前端参考修改说明

本次需求（PDA 扫码必选配置、货物验收包装规格、制剂工序顺序、生产任务刷新工序模板）**仅改后端**。
前端（`art-design-pro-main`）请按本文档调整；PDA 移动端页面位于 `art-design-pro-main/pda/`。

---

## 0. 数据库迁移（部署前执行）

按项目约定仅在测试库 `192.168.5.100 / erp_db` 执行验证，禁止写生产库 `8.148.27.237`。

| 脚本 | 作用 |
|---|---|
| `src/main/resources/Data/migration/add_pda_scan_required_config.sql` | 新增系统配置项：`stock.pda.required.inbound`、`stock.pda.required.outbound`（默认 `false`） |
| `src/main/resources/Data/migration/add_acceptance_package_spec.sql` | `acceptance_detail.package_spec`、`stock_in_detail.package_spec` 加列（幂等） |

---

## 1. 配置页：是否必须 PDA 扫码入库 / 出库

### 1.1 配置项

在 `system_config` 表新增（迁移脚本已插入，`INSERT IGNORE` 幂等）：

| config_key | config_name | config_group | value_type | 默认值 |
|---|---|---|---|---|
| `stock.pda.required.inbound` | 是否必须PDA扫码入库 | 库存管理 | bool | `false` |
| `stock.pda.required.outbound` | 是否必须PDA扫码出库 | 库存管理 | bool | `false` |

- 配置页 `system_settings/index.vue` 由 `GET /api/system/config` 驱动，`value_type=bool` 已自动渲染为开关并保存 `'true'/'false'`，**配置页无需改代码**（如需可把 `stock.pda.required.` 关键字加到搜索/分组说明）。
- 配置修改后即时生效（后端每次读库，无缓存）。

### 1.2 后端拦截行为（开启时）

**入库（`stock.pda.required.inbound=true`）**
- `POST /api/stockin/withDetails`（网页直接入库/库存管理"确认入库"）、`POST /api/stockin` → 拒绝，提示：
  `当前已开启必须PDA扫码入库，请在PDA端打印标签、逐条扫码并签名确认入库`
- `PUT /api/stockin/{id}` 把状态从非"已入库"改为"已入库" → 拒绝，提示：
  `当前已开启必须PDA扫码入库，不能直接将入库单状态改为已入库`
- **审核放行自动生成的成品入库（`createFinishedStockInbound`）不受此开关限制**，仍为直接已入库。
- 货物验收整单入库、PDA 打印标签/扫码/确认流程不变。

**出库（`stock.pda.required.outbound=true`）**
- `POST /api/stockout/direct-outbound`（批量直接出库）、`POST /api/stockout` → 拒绝，提示：
  `当前已开启必须PDA扫码出库，请在PDA端逐条扫码并签名确认出库`
- `PUT /api/stockout/{id}` 把状态从非"已出库"改为"已出库"（出库管理页"确认出库"、审批工作台回写出库状态）→ 拒绝，同样提示
- 销售出库台账、生产领料、成品出库等上游仍只生成**草稿出库单**，由 PDA 扫码确认入账。

### 1.3 前端参考修改

- 库存管理/入库单管理/出库管理页可按配置禁用按钮（可选，后端报错信息已可兜底）：
  1. 页面加载时调用 `GET /api/system/config/group/库存管理`（或 `GET /api/system/config/stock.pda.required.inbound`），解析 `configValue === 'true'`；
  2. `stock.pda.required.inbound === true` 时：
     - 库存管理"确认入库"（`POST /api/stockin/withDetails`）按钮禁用并提示"已开启必须PDA扫码入库，请在PDA端扫码入库"；
     - 入库单编辑弹窗中状态字段禁止选择"已入库"（或直接隐藏）；
  3. `stock.pda.required.outbound === true` 时：
     - 出库管理"批量出库/直接出库"（`POST /api/stockout/direct-outbound`）按钮禁用并提示；
     - 出库管理列表"确认出库"按钮（`PUT /api/stockout/{id}` → `outStatus: '已出库'`）禁用并提示"请在PDA端扫码确认出库"。
- 直接展示后端返回的错误文案即可，无需自定义。

---

## 2. 货物验收新增"包装规格"，PDA 标签打印

### 2.1 字段与数据流

| 位置 | 字段 | 说明 |
|---|---|---|
| `acceptance_detail` 表 | `package_spec VARCHAR(100)` | 包装规格（验收明细录入） |
| `stock_in_detail` 表 | `package_spec VARCHAR(100)` | 验收整单入库时从验收明细快照带入，供标签打印 |
| 验收明细接口返回 | `packageSpec` | 验收详情/明细列表/新增更新请求均直接使用该字段 |
| PDA 标签相关接口 | `packageSpec` | 含义见下 |

- 验收明细新增/修改接口自动读写 `packageSpec`：
  - `POST /api/acceptance/withDetails` 请求体 `details[].packageSpec`
  - `PUT /api/acceptance/detail` 请求体每项可传 `packageSpec`（传空串可清空；不传保持原值）
  - `GET /api/acceptance/{id}` / `search-with-details` 返回明细含 `packageSpec`
- 验收整单入库（`POST /api/acceptance/{id}/inbound`）时，`packageSpec` 从验收明细写入 `stock_in_detail.package_spec`；合并同物料同批号行时取首个非空值。
- 标签数据接口已返回 `packageSpec`：
  - `GET /api/pda/stock/tasks/{type}/{id}` → `lines[].packageSpec`（入库任务标签打印）
  - `GET /api/pda/stock/labels` → 列表项 `packageSpec`（补打候选标签）
  - `POST /api/pda/stock/tasks/INBOUND/{id}/labels/{lineId}/reprint` → 返回 `packageSpec`
- 验收导出（`GET /api/purchase-orders/annual-statistics/export`，货物验收表 Excel）数据行新增最后一列 **包装规格**。
- 后端未强制 `packageSpec` 必填（避免存量验收单无法入库）；如需必填，前端在验收明细/整单入库前做校验，或后续告知后端加校验。

### 2.2 前端参考修改

**A. 货物验收页面（`src/views/acceptance_inspection/`）**

1. `components/AcceptanceDetail.vue`（验收明细弹窗表格）新增列，例如批号列后：
   ```vue
   <ElTableColumn label="包装规格" min-width="130">
     <template #default="{ row }">
       <ElInput v-model="row.packageSpec" placeholder="包装规格" :disabled="!isEditable(row)" />
     </template>
   </ElTableColumn>
   ```
   保存时 `PUT /api/acceptance/detail` 的每行原来已整体提交 row，`packageSpec` 会自动带上；如保存前有字段裁剪，请记得保留 `packageSpec`。
2. `components/AcceptanceDialog.vue`（新增验收单弹窗）明细表格新增"包装规格"可编辑列（`row.packageSpec`），并在 `AcceptanceItemForm` 类型中加 `packageSpec?: string`，初始化明细对象时加 `packageSpec: ''`；提交创建时 `details` 中带上。
3. `components/AcceptanceViewDialog.vue` 查看弹窗明细表新增展示列 `prop="packageSpec" label="包装规格"`。
4. 明细查看/导出展示（如页面内已有导出按钮，后端导出已含该列无需前端处理）。

**B. PDA 标签打印（两处都需要加"包装规格"）**

1. 管理端 PDA 页面：`src/views/pda_stock_task/index.vue` 调用 `src/utils/pda-label-print.ts` 的 `buildPdaLabelPrintHtml`。
   在 `buildPdaLabelPrintHtml` 中标签字段区（`fields`）新增：
   ```ts
   ${field('包装规格', line.packageSpec || '—')}
   ```
   建议放在"批号/有效期"之后。注意 58×40mm 标签现有 6 个字段（2 列网格），加第 7 个后约多一行，可适当缩小 `.fields` 的 `gap` / `.field b` 字号或行高，打印时确认不溢出。
2. PDA 移动端：`pda/src/views/StockTaskDetailView.vue`
   - 屏幕预览（`.lp-fields`）新增：
     ```vue
     <div class="lp-field"><span>包装规格</span><b>{{ line.packageSpec || '—' }}</b></div>
     ```
   - 实际打印区域（`.label-print-root` 内 `.lp-fields`）同上；
   - 行内打印拼接函数（约 170-185 行 `labelField('批号', ...)` 处）新增：
     ```js
     ${labelField('包装规格', line.packageSpec || '—')}
     ```
3. 类型定义：`src/api/pda.ts` 的 `PdaStockLine`（以及补打标签类型如有）补充 `packageSpec?: string`。
4. `pda_stock_reprint` 补打页面如展示标签详情，可按需加"包装规格"展示列。

---

## 3. 制剂信息（产品信息）：工序顺序可新增、可修改

### 3.1 后端行为变化

- `POST /api/preparationProcessTemplate/batch?preparationId={id}`
  - 请求体数组每行的 `stepOrder` 现在**按填写的值生效**：
    - 必须为正整数；同一制剂内**不允许重复**（重复返回错误：`工序顺序不能重复：第 N 步被 M 条工序使用，请调整后再保存`）；
    - 未填写（`null` 或 `<=0`）的行自动追加到已填最大顺序之后；
    - 校验通过后按填写的 `stepOrder` 升序排序，并**归一化为连续的 1..N** 落库（如填写 1、5、3 → 落库 1、2、3）。
    - 响应返回的数组仍是请求顺序，但每个对象的 `stepOrder` 字段已被修正为落库后的实际值；保存成功后请以重新拉取 `GET /api/preparationProcessTemplate/byPreparation/{prepId}`（已按 step_order 升序）为准。
  - 其余校验（设备必填、房间由设备带出、templateId 原地更新保留附件）不变。
- `POST /api/preparationProcessTemplate`（新增单条）：`stepOrder` 可不传，后端自动取该制剂当前最大值 + 1。
- `PUT /api/preparationProcessTemplate/{id}`：如传 `stepOrder` 必须为正整数，否则返回 `工序顺序必须为正整数`。
- 查询接口均按 `step_order` 升序返回。

### 3.2 前端参考修改（`src/views/preparation_management/index.vue`）

1. 工序模板表格（编辑弹窗内 `processTemplateEdits`）：把只读"序号"列改为可编辑的"工序顺序"列：
   ```vue
   <ElTableColumn label="工序顺序" width="110" align="center">
     <template #default="{ row }">
       <ElInputNumber
         v-model="row.stepOrder"
         :min="1"
         :step="1"
         :precision="0"
         :disabled="!hasAuth(isEditMode ? 'prep_info_update' : 'prep_info_create')"
         controls-position="right"
         style="width: 90px"
       />
     </template>
   </ElTableColumn>
   ```
   原 `type="index"` 的"序号"列可保留为展示序号，或替换成上面的列。
2. 操作列可增加"上移 / 下移"按钮（可选，纯前端交换两行 `stepOrder` 后重新排序即可）：
   - 上移：与上一行交换 `stepOrder`；下移：与下一行交换 `stepOrder`；
   - 首行上移/末行下移禁用。
3. `addProcessTemplateRow()`：新增行的 `stepOrder` 改为当前最大顺序 + 1：
   ```ts
   const maxStep = processTemplateEdits.value.reduce(
     (m, r) => Math.max(m, Number(r?.stepOrder) || 0), 0)
   // stepOrder: maxStep + 1
   ```
4. `removeProcessTemplateRow()`：删除后不要再无条件 `r.stepOrder = i + 1` 覆盖用户手填的顺序；
   可保留当前 `stepOrder` 值（后端会统一归一化），或按当前升序重排为 1..N。
   （当前实现是 `forEach((r, i) => r.stepOrder = i + 1)`，会覆盖用户修改，需去掉或改为按 `stepOrder` 排序后再重排。）
5. `submitProcessTemplateEdits()`：提交前可做一次前端重复校验（可选）：
   - 校验每行 `stepOrder` 为正整数且不重复（否则提示"工序顺序不能重复"）；
   - `batchSavePreparationProcessTemplate(prepId, templates)` 请求体中已包含 `stepOrder`，无需改字段名；
   - 保存成功后刷新工序模板数据（重新调用 `fetchPreparationProcessTemplateByPreparationId`），使页面展示经过后端归一化后的顺序。
6. 查看弹窗（`processTemplateViewList`）已按 `stepOrder` 排序展示，可保持；如仍显示 `index` 列，建议改为 `prop="stepOrder"` 显示真实工序顺序。

---

## 4. 生产任务：工序可按最新模板刷新（管理员权限，继承已填数据）

### 4.1 新接口

```http
POST /api/work-orders/{workOrderId}/refresh-process-template
Authorization: Bearer <token>
```

- 无请求体。
- **权限**：仅管理员可调用。管理员口径：当前用户启用的角色名等于 `root`（忽略大小写）或包含"管理员"（如 `系统管理员`、`超级管理员`）。非管理员返回错误 `仅管理员可刷新工序模板`。
- **状态限制**：已作废（`作废`/`已作废`）、已归档（`已归档`）工单不可刷新，返回 `工单已{状态}，不能刷新工序模板`；其余状态允许（待生产/生产中/已生产/检验中/已检验/已放行/已入库等）。
- 需要工单已关联制剂（`preparationId` 非空），且该制剂已配置工序模板，否则返回明确错误。

### 4.2 响应示例

```json
{
  "code": 200,
  "message": "工序模板刷新成功",
  "data": {
    "workOrderId": 12,
    "workOrderCode": "GD202612260001",
    "addedCount": 1,
    "updatedCount": 2,
    "deletedCount": 1,
    "keptCount": 0,
    "addedProcesses": ["包装"],
    "updatedProcesses": ["提取", "浓缩"],
    "deletedProcesses": ["过滤"],
    "keptProcesses": [],
    "warnings": [],
    "message": "工序模板刷新完成：新增 1 道、更新 2 道、删除空白 1 道、保留已填数据工序 0 道"
  }
}
```

> `keptProcesses` 非空时，`warnings` 中会包含"工序【xxx】已从制剂模板移除，但工单中已有填写/执行数据，已保留并顺延至末尾"，请用 `ElMessageBox.alert` 或消息提示展示警告。

### 4.3 刷新规则（后端实现，供前端提示文案参考）

- 以该制剂**最新工序模板**为准，按**工序类型**匹配工单已有的执行记录（同工序多批次多条记录都继承）与排产计划行。
- **继承不动**：
  - 实际执行：开始/结束时间、操作人、加工数量（已填值）、参与人、PDA 提交信息、手填时间及原因、锁定/完工状态、绩效、附件（按 executionId 绑定，ID 保持不变）；
  - 排产：计划起止时间、计划数量、班组、批次、排产参与人、已排产的房间/设备。
- **从模板同步**：
  - 未开工执行行：配置室、使用设备、计量单位、关键工艺参数、工序顺序；加工数量仅空值补齐；备注已填保留；
  - 已开工/已完工执行行：配置室、设备、关键工艺参数保持原记录，仅工序顺序按模板同步；
  - 排产计划行：模板ID、工序顺序、中间品请检门禁快照；未填写排产数据的计划行同步房间/设备/单位。
- **模板新增工序**：新增执行行（待执行）；若工单已有排产计划行，同时补建一条未排产的草稿计划行（无计划时排产页会自动读取最新模板）。
- **模板移除工序**：无任何已填/执行/参与/绩效/附件/排产数据的空白行删除；存在数据的保留并顺延到模板工序末尾（返回 `keptProcesses` + `warnings`）。
- **工序顺序变化**：同步该工单关联的请检单（`inspection_request.step_order`）与检验任务（`inspection_task.step_order`），避免中间品门禁匹配失效。

### 4.4 前端参考修改

**A. 管理员判断**

`/api/user/info` 返回的 `roles` 为角色名称数组。建议新增公共判断：

```ts
const isAdmin = computed(() => {
  const roles: string[] = Array.isArray(userStore.info?.roles) ? (userStore.info.roles as string[]) : []
  return roles.some((r) => {
    const name = String(r || '').trim()
    return name.toLowerCase() === 'root' || name.includes('管理员')
  })
})
```

（后端接口同样校验，前端隐藏按钮只是体验优化。）

**B. 生产任务详情页（`src/views/production_task/components/TaskDetail.vue`）**

"生产工序表" 标题区域（`.section-header` 内）增加按钮，仅管理员且非作废/归档状态显示：

```vue
<div class="section-header">
  <div class="section-title">
    生产工序表
    <span class="section-subtitle">（工序名称、配置室、使用设备、关键工艺参数从制剂信息自动带入，不可修改）</span>
  </div>
  <ElButton
    v-if="isAdmin && canRefreshTemplate"
    type="warning"
    plain
    :loading="refreshingTemplate"
    @click="handleRefreshTemplate"
  >
    刷新模板
  </ElButton>
</div>
```

其中 `canRefreshTemplate` 可按 `detail.currentStatus !== '作废' && detail.currentStatus !== '已作废' && detail.currentStatus !== '已归档'` 判断。

```ts
const refreshingTemplate = ref(false)

async function handleRefreshTemplate() {
  const workOrderId = detail.value.workOrderId
  if (!workOrderId) return
  try {
    await ElMessageBox.confirm(
      '将按制剂最新工序模板同步本任务工序：已填写的时间、数量、参与人、排产等数据会保留；模板新增工序会补入，模板移除且无数据的工序会删除。是否继续？',
      '刷新工序模板',
      { type: 'warning', confirmButtonText: '刷新', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  refreshingTemplate.value = true
  try {
    const res: any = await request.post({
      url: `/api/work-orders/${workOrderId}/refresh-process-template`
    })
    const data = res?.data || res
    ElMessage.success(data?.message || '工序模板刷新成功')
    if (Array.isArray(data?.warnings) && data.warnings.length) {
      ElMessageBox.alert(data.warnings.join('\n'), '提示', { type: 'warning' })
    }
    await loadProcesses()
    emit('success') // 通知父组件刷新列表/排产/实际生产页签数据
  } finally {
    refreshingTemplate.value = false
  }
}
```

- 接口建议加到 `src/api/production-task.ts`（或 `work-order.ts`）：
  ```ts
  export function refreshWorkOrderProcessTemplate(workOrderId: number) {
    return request.post<any>({
      url: `/api/work-orders/${workOrderId}/refresh-process-template`
    })
  }
  ```
- 刷新后调用 `loadProcesses()` 重新拉 `GET /api/work-order-process-execution/by-work-order/{id}`；同时可关闭/重开排产 Tab（`PlanScheduleTab`）与「实际生产」Tab（`ActualProductionTab`）的缓存数据，确保新工序显示。
- 生产任务列表页如需入口（可选）：可在行操作增加"刷新工序模板"，同样仅管理员可见，调用同一接口后提示 `data.message` 并刷新列表。

---

## 5. 后端改动文件清单

### 1) PDA 扫码必选配置
- `src/main/java/com/tonghui/erp/Service/SystemConfigService.java`：新增 key 常量与 `isPdaScanRequiredInbound()` / `isPdaScanRequiredOutbound()`
- `src/main/java/com/tonghui/erp/Service/impl/SystemConfigServiceImpl.java`：实现两个读取方法（true/1/是 视为开启）
- `src/main/java/com/tonghui/erp/Service/impl/StockInServiceImpl.java`：`addStockIn` 拦截（拆分 `doAddStockIn` 供放行自动成品入库调用，不受开关限制）；`partialUpdateStockIn` 禁止草稿直接改已入库
- `src/main/java/com/tonghui/erp/Service/impl/StockOutServiceImpl.java`：`addStockOut` 拦截直接出库；`partialUpdateStockOut` 禁止网页端确认已出库
- `src/main/resources/Data/migration/add_pda_scan_required_config.sql`

### 2) 货物验收包装规格 + PDA 标签
- `src/main/java/com/tonghui/erp/Data/Entity/AcceptanceDetail.java`：`packageSpec`
- `src/main/java/com/tonghui/erp/Data/Entity/StockInDetail.java`：`packageSpec`
- `src/main/java/com/tonghui/erp/Data/Entity/StockInLabel.java`：非持久化 `packageSpec`
- `src/main/java/com/tonghui/erp/Data/mapper/StockInLabelMapper.java`：4 条查询 SQL 补 `sd.package_spec AS packageSpec`
- `src/main/java/com/tonghui/erp/Common/utils/StockInDetailMergeUtils.java`：合并明细时保留 `packageSpec`
- `src/main/java/com/tonghui/erp/Service/impl/AcceptanceOrderServiceImpl.java`：验收整单入库带入 `packageSpec`；导出 Excel 表头与数据行追加"包装规格"列
- `src/main/java/com/tonghui/erp/Common/Dto/Stock/AcceptanceExportRowDto.java`：`packageSpec`
- `src/main/java/com/tonghui/erp/Common/Dto/Pda/PdaStockLineDto.java`、`PdaLabelDto.java`：`packageSpec`
- `src/main/java/com/tonghui/erp/Service/impl/PdaStockServiceImpl.java`：`inboundLines`、`toLabelDto` 填充 `packageSpec`
- `src/main/resources/Data/migration/add_acceptance_package_spec.sql`

### 3) 制剂工序顺序
- `src/main/java/com/tonghui/erp/Service/impl/PreparationProcessTemplateServiceImpl.java`：`batchSave` 校验/归一化 `stepOrder`（正整数、不重复、按填写顺序重排 1..N）
- `src/main/java/com/tonghui/erp/Controller/PreparationProcessTemplateController.java`：单条新增未传 `stepOrder` 自动 MAX+1；修改传入 `stepOrder` 必须正整数

### 4) 生产任务刷新模板
- `src/main/java/com/tonghui/erp/Common/Dto/Production/ProcessTemplateRefreshResultDto.java`（新增）
- `src/main/java/com/tonghui/erp/Controller/WorkOrderController.java`：新增 `POST /api/work-orders/{id}/refresh-process-template`
- `src/main/java/com/tonghui/erp/Service/WorkOrderService.java`、`Service/impl/WorkOrderServiceImpl.java`：管理员校验、状态校验、委托刷新
- `src/main/java/com/tonghui/erp/Service/WorkOrderProcessExecutionService.java`、`Service/impl/WorkOrderProcessExecutionServiceImpl.java`：`refreshFromTemplate` 核心同步逻辑（执行记录/排产计划行/请检单与检验任务顺序同步）
