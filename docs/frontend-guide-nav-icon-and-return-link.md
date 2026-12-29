# 前端实施指导：导航栏图标可编辑 + 生产任务退库单联动

> 日期：2026-12-29
> 后端（`New-erp`）已完成改造；前端（`C:\Work\Java\art-design-pro-main`）改动已回滚，本文档供前端实施参考。
> 本次前端涉及目录：`src/api/`、`src/views/permission_management/`、`src/views/production_task/`、`src/views/return_order/`。

---

## 0. 开发前必读

- 后端已新增两列并已执行迁移脚本：`src/main/resources/Data/migration/20261229_nav_icon_and_return_work_order.sql`
  - `permission.icon`（导航菜单图标）
  - `return_order.work_order_id` / `return_order.work_order_code`（退库单关联的生产任务）
- 其他环境（含生产）**部署前必须先执行该迁移脚本**，脚本可重复执行。
- 前端菜单为后端模式（`.env` 中 `VITE_ACCESS_MODE = backend`），菜单树来自 `/api/system/menus/simple`，侧边栏图标已通过 `getMenuIcon(item.meta.title, item.meta.icon)` 优先读取 `meta.icon`。

---

## 1. 需求一：导航栏图标可编辑

### 1.1 后端接口约定（已完成）

| 接口 | 说明 |
|------|------|
| `GET /api/Permission/search` | 权限列表/树数据中每条记录新增 `icon` 字段（如 `"ri:home-4-line"`，可为空） |
| `POST /api/Permission` | 请求体新增 `icon` 字段（字符串，菜单图标名） |
| `PUT /api/Permission/{id}` | 请求体新增 `icon` 字段：传字符串即更新；传空字符串 `""` 表示清空图标；不传（null）保持原值 |
| `GET /api/system/menus/simple` | 每条菜单的 `meta.icon` 返回 `permission.icon`，为空时不返回/为 null，前端按现有规则回退默认图标 |

图标名使用 Iconify 命名（全项目统一 `ri:*`，如 `ri:home-4-line`）。`src/utils/icon.ts` 的 `getMenuIcon` 已有兜底逻辑（按菜单名称映射 `menuIconMap`），无需改动侧边栏组件。

### 1.2 前端改造点

#### （1）权限管理页 `src/views/permission_management/index.vue`

1. **表格新增“菜单图标”列**（放在“显示顺序”后）：
   - 有值：用 `ArtSvgIcon`（`@/components/core/base/art-svg-icon/index.vue`）渲染图标 + 图标名文本；
   - 无值：显示 `-`。
2. **新增/编辑弹窗**（`createForm` 增加 `icon: ''`）：
   - 新增表单项“菜单图标”，提示文案：`仅菜单类型生效，留空则按菜单名称使用默认图标；保存后刷新页面生效`；
   - `openCreateDialog` / `openCreateChildDialog` 重置 `icon: ''`，`openEditDialog` 回填 `icon: r.icon ?? ''`；
   - `submitCreate` 的 `payload` 增加 `icon: (createForm.icon || '').trim()`。
3. **查看弹窗**：增加“菜单图标”描述项，显示图标 + 图标名。
4. **可选优化**：保存图标成功后，菜单路由缓存在路由守卫中，需要整页刷新（`window.location.reload()`）或提示用户手动刷新后才能在侧边栏看到新图标。建议保持提示方式，避免保存时误刷新页面。

#### （2）新增图标选择组件

建议新建 `src/views/permission_management/components/IconPicker.vue`，实现 `v-model` 字符串：

- 左侧 `ElInput` 可直接手输 Iconify 图标名，前缀用 `ArtSvgIcon` 实时预览；
- 右侧 `ElButton`（“选择图标”）配 `ElPopover`，展示常用 `ri:*` 图标网格（8 列，点击即选中并回填），当前选中项高亮；
- 候选图标建议覆盖：首页、报表、审批、系统设置、用户/角色/权限、基础信息、车间/仓库/设备、生产计划/任务/领料、入库/出库/库存、采购/供应商、质检/检验、文件/单据、统计图表等常用 `ri:*` 图标。
- 选择器只产出图标名字符串，不绑定业务逻辑。

---

## 2. 需求二：生产任务退库单与物料管理退库管理联动

### 2.1 后端接口约定（已完成）

| 接口 | 说明 |
|------|------|
| `GET /api/warehouse/return-orders?keyword=...` | 列表与原来一致；`keyword` 新增支持匹配生产任务编号；返回的 `ReturnOrder` 新增 `workOrderId`、`workOrderCode`、`workOrderName`（历史退库单也会按出库单反查补全） |
| `GET /api/warehouse/return-orders/available-out-orders?workOrderId={id}` | **新增可选参数** `workOrderId`：不传行为不变；传入时仅返回该生产任务领料发料生成、且仍有可退额度的生产领料出库单 |
| `GET /api/warehouse/return-orders/out-order-materials/{outOrderNo}` | 不变，返回物料明细与可退数量 |
| `POST /api/warehouse/return-orders` | 请求体不变；后端会根据出库单自动关联生产领料单/生产任务，写入 `work_order_id`、`work_order_code`。无论从退库管理还是生产任务发起，生成的退库单都会出现在两边 |
| `GET /api/warehouse/return-orders/by-work-order/{workOrderId}` | **新增**：返回该生产任务关联的退库单列表（`List<ReturnOrder>`，按创建时间倒序，含计划名、制剂名、任务信息） |
| `GET /api/warehouse/return-orders/{id}` | 详情新增 `workOrderId`、`workOrderCode`、`workOrderName` |

### 2.2 数据流与联动关系

```
生产任务详情 → 新增退库单（只列出本任务的领料出库单）→ POST /api/warehouse/return-orders
   → 后端校验可退数量、回增库存、落库 return_order（带 work_order_id/code）
   → 物料管理-退库管理列表可查到该退库单（带生产任务编号）
   → 生产任务详情「退库单」页签同样可查到该退库单
```

历史退库单没有 `work_order_id` 时，后端按 `out_order_no → 生产领料单/工单号` 实时反查，所以「退库单」页签和退库管理列表都能正确显示归属。

### 2.3 前端改造点

#### （1）`src/api/return-order.ts`

- `ReturnOrder`、`ReturnOrderDetailDto` 增加字段：`workOrderId?: number | null`、`workOrderCode?: string | null`、`workOrderName?: string | null`；
- `fetchAvailableOutOrders(workOrderId?: number)`：有值时带 `{ workOrderId }` 查询参数；
- 新增 `fetchReturnOrdersByWorkOrder(workOrderId: number)`：`GET /api/warehouse/return-orders/by-work-order/${workOrderId}`，返回 `ReturnOrder[]`。

#### （2）生产任务详情 `src/views/production_task/components/TaskDetail.vue`

1. 顶部操作区：原“打印退料单”按钮改为“退库单”，点击切换到“退库单”页签（原纯打印弹窗 `PrintPickReturnDialog` 的 return 用法不再使用；`pick` 用法保留不动）。
2. `ElTabs` 新增页签 `label="退库单" name="return" lazy`：
   - 顶部说明文案 + “刷新”按钮 + “新增退库单”按钮；
   - 表格列建议：退库单号（蓝色高亮）、关联出库单号、物料种数、退库总量、总价（元）、退库人、验收人、审核人、退库时间、操作（查看详情）；
   - 空态文案：`暂无退库单，可点击“新增退库单”发起退库`。
3. 逻辑：
   - `activeTab` 类型扩展 `'return'`；切换/打开该页签时调用 `fetchReturnOrdersByWorkOrder(detail.workOrderId)` 加载列表；
   - 弹窗关闭重开时 `activeTab` 回到 `'detail'`（现有逻辑已处理）；
   - 挂载新增退库弹窗 `TaskReturnDialog`（传 `workOrderId` 等），提交成功后刷新列表；
   - “查看详情”复用 `return_order/modules/return-order-detail.vue`。

#### （3）新增退库弹窗 `src/views/production_task/components/TaskReturnDialog.vue`

可直接以 `src/views/return_order/modules/return-order-dialog.vue` 为模板改造，差异：

- 出库单下拉调用 `fetchAvailableOutOrders(props.workOrderId)`，只展示本任务的出库单；
- 可选优化：只有 1 张可退出库单时自动选中并加载物料明细；
- 其余表单（外包装检查、性状检查、退库时间、退库人/验收人/审核人远程搜索在职人员、出库单物料表格与退库数量、备注、合计）与退库管理新增弹窗一致；
- 提交仍调 `createReturnOrder`，成功后提示“退库成功，已同步至物料管理退库管理”，`emit('success')` 通知父组件刷新列表；
- 可选优化：复用 `return-order-dialog.vue` 增加 `workOrderId` prop，避免维护两份相似弹窗。

#### （4）退库管理页 `src/views/return_order/index.vue`

- 表格“生产计划编号”后新增“生产任务编号”列（`workOrderCode`，空显示 `-`）；
- 搜索框 placeholder 改为 `退库单号/出库单号/生产任务编号/物料名称`；
- （可选）如需按生产任务筛选，可在后端再补列表接口的 `workOrderId` 参数。

#### （5）退库单详情 `src/views/return_order/modules/return-order-detail.vue`

- 详情描述区增加“关联生产任务”：`workOrderCode（workOrderName）`；
- 建议增加“打印退库单”按钮（`v-print` 指令已在项目全局可用，参考 `PrintPickReturnDialog.vue` 的打印区域写法），打印内容包含：退库单号、关联出库单号、生产计划编号、生产任务编号/名称、退库时间、物料明细表（物料名称/分类/批号/仓库/出库数量/退库数量/单位/单价/金额）、外包装/性状检查、退库人/验收人/审核人、备注。

---

## 3. 自测要点

### 导航栏图标
- [ ] 权限管理列表显示每条权限的图标列；
- [ ] 编辑某个菜单权限，选择/输入 `ri:*` 图标并保存后刷新页面，左侧导航该菜单图标变为新图标；
- [ ] 清空图标保存并刷新后，恢复按菜单名称的默认图标；
- [ ] 新增菜单权限时可同时设置图标。

### 退库联动
- [ ] 选择一个“已发料”的领料出库的生产任务，打开详情 → 退库单页签，能看到历史退库单（如有）；
- [ ] 点击“新增退库单”，出库单下拉中只出现本任务领料生成的出库单，物料明细可退数量正确；
- [ ] 提交退库后，生产任务退库单页签立即出现新单；切到 物料管理 → 退库管理，列表中能查到同一退库单且“生产任务编号”正确；
- [ ] 反向验证：从退库管理新增同一任务的退库单后，回到生产任务详情刷新，退库单页签也能看到；
- [ ] 退库数量超过可退数量时被拦截并提示；退库成功后库存数量回增、生成退库流水。
