# 电子签名 · 人员档案页内验证版方案（V1.1 · 待确认）

| 项 | 内容 |
|---|---|
| 日期 | 2026-12-03 |
| 调整原因 | 目前只有人员档案的附件支持 Word 在线编辑；先在同一界面用 Tab 切换验证完整流程，不新增菜单/路由 |
| 前端 | `art-design-pro-main`（Vue 3 + TS + Element Plus） |
| 后端 | `New-erp`（Spring Boot + MyBatis-Plus） |
| 本版定位 | **功能验证版**，不是最终产品形态 |
| 键值对 | **不做**（下一版） |

---

## 1. 方案调整

### 原方案
新增 5 个路由页面（模板列表、模板配置、记录列表、记录详情、我的签名）+ 菜单。

### 调整后
全部收敛到 **人员档案页** `src/views/personnel_file/index.vue`，用 `ElTabs` 切换：

```
人员档案页
├── Tab 1  人员档案        （现有列表 + 新增/编辑/证书，原样保留）
└── Tab 2  文档签署（验证）
     ├── 子 Tab 1  模板配置  上传 docx → 框选签名位/锁定项 → 发布
     ├── 子 Tab 2  填写签署  生成记录 → 编辑 → 点签名位 → 签署
     └── 子 Tab 3  我的签名  Canvas 采集 / 上传 / 启用
```

- 不改路由、不改菜单、不改权限；
- 验证通过后，再把 `DocSignDemo` 拆成独立页面（正式版方案见 `docs/esignature-artdesign-plan.md` 旧稿，可后续恢复）。

---

## 2. 页面改造

### 2.1 `personnel_file/index.vue`

```vue
<template>
  <div class="art-full-height">
    <ElTabs v-model="activeTab" class="personnel-tabs">
      <ElTabPane label="人员档案" name="list">
        <!-- 现有两个 ElCard + 两个 Dialog 原样放这里 -->
      </ElTabPane>

      <ElTabPane label="文档签署（验证）" name="doc-sign" lazy>
        <DocSignDemo />
      </ElTabPane>
    </ElTabs>
  </div>
</template>
```

要点：

- `lazy`：只有切到该 Tab 才加载 demo，避免影响人员列表首屏；
- 现有查询、分页、弹窗状态不动；
- Tab 状态不需要持久化。

### 2.2 `DocSignDemo.vue`（新增）

```
src/views/personnel_file/components/doc-sign/
├── DocSignDemo.vue        # 容器：子 Tab + 顶部“当前签署人”选择
├── TemplatePanel.vue      # 模板配置
├── RecordPanel.vue        # 填写与签署
├── ProfilePanel.vue       # 我的签名
├── DocPaper.vue           # 文档渲染 + 拖选
├── SignDialog.vue         # 签名弹窗
└── SignaturePad.vue       # 手写板
```

`DocSignDemo` 顶部放一个**验证用签署人选择器**（人员下拉），默认当前登录人绑定的人员档案；用于模拟“检查人 / 复核人”两个角色，不必反复切换账号。

> 仅验证版使用：签署请求可带 `signerPersonnelId`，后端在 `esign.demo-mode=true` 时才接受；正式版忽略该参数，强制取当前登录人。

---

## 3. 三个子 Tab 的交互

### 3.1 模板配置

1. `ElUpload` 拖入 `.docx`（`auto-upload=false`）；
2. `POST /api/doc/templates/parse` → 返回 `{fileId, html, page, elementCount}`；
3. `DocPaper` 渲染：
   - 按 `page`（twips）设置纸张宽高、方向、页边距；
   - 注入 `@page` 打印规则；
4. 拖选：
   - 普通段落/单元格：按下拖动，按文档顺序收集；
   - 表格：矩形框选；
   - `Ctrl` 加选；
5. 选中 1 个 → 选角色 →「设为签名位」；
6. 选中多个 →「创建锁定项」并命名；
7. 每个签名位选择锁定目标（自动 / 整篇 / 仅签名元素 / 自定义锁定项）；
8. 「保存草稿」`PUT /api/doc/templates/{id}`；
9. 「发布」`POST /publish`；
10. 「下载带配置 docx」`GET /api/doc/templates/{id}/docx`。

### 3.2 填写与签署

1. 「新建记录」选择当前模板 → `POST /api/doc/records`；
2. `DocPaper` 可编辑（`contenteditable`）；
3. 输入防抖 800ms → `PUT /api/doc/records/{id}/html`；
4. 409 → 提示“锁定元素被修改”，重新拉详情；
5. 点击签名位 → `SignDialog`：
   - 显示签名图、锁定范围（名称 + 元素数）；
   - 输入密码；
   - `POST /api/doc/records/{id}/sign`；
6. 用返回 HTML 刷新，签名计数 `1/2`、`2/2`；
7. 全部完成 → 只读；
8. 「验签」`GET /verify`；「打印」隐藏 iframe + `@page`。

### 3.3 我的签名

- Canvas 手写（Pointer 事件、DPR 适配、裁剪空白）；
- 或上传 PNG/JPG；
- 限制 ≤1000×400、≤200KB；
- 保存 `POST /api/esign/profile/image`；
- 启用/停用；
- 预览图走 `GET /api/esign/profile/image`（blob）。

---

## 4. API（与后端对齐）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/esign/profile/image` | 上传签名图 |
| GET | `/api/esign/profile` | 当前签名档案 |
| GET | `/api/esign/profile/image` | 签名图 blob |
| POST | `/api/esign/profile/enable` / `disable` | 启用/停用 |
| POST | `/api/doc/templates/parse` | 上传 docx 并解析 |
| POST | `/api/doc/templates` | 新建草稿 |
| PUT | `/api/doc/templates/{id}` | 保存配置 |
| POST | `/api/doc/templates/{id}/publish` | 发布 |
| GET | `/api/doc/templates` | 列表 |
| GET | `/api/doc/templates/{id}` | 详情 |
| GET | `/api/doc/templates/{id}/docx` | 下载带配置 docx |
| POST | `/api/doc/records` | 创建记录 |
| GET | `/api/doc/records` | 列表 |
| GET | `/api/doc/records/{id}` | 详情 |
| PUT | `/api/doc/records/{id}/html` | 保存 HTML（锁定校验） |
| POST | `/api/doc/records/{id}/sign` | 签署 |
| GET | `/api/doc/records/{id}/signatures` | 签名列表 |
| POST | `/api/doc/records/{id}/lock` | 整篇锁定 |
| GET | `/api/doc/records/{id}/verify` | 验签 |

前端 API 模块（新增）：

```
src/api/esign.ts        # 签名档案
src/api/doc.ts          # 模板 + 记录（验证版合并，正式版再拆）
```

分页仍用 `items / totalCount / pageIndex / pageSize`，适配成 `records/total/current/size`。

---

## 5. 后端改造（验证版）

- 解析：POI 读 `sectPr`（纸张/方向/页边距）、`tblGrid`（列宽）、`trHeight`、`w:sz`（字号），输出 HTML（`data-el`）+ `page`；
- 表：`doc_template`、`doc_template_version`、`doc_record`、`doc_record_lock`；
- 签名：复用 `sys_esign_record`，加 `slot_id`；
- 签名插入：服务端用 jsoup 定位 `slot.elId`，插入签名块并重算锁定哈希；
- 锁定校验：保存时逐元素比对 `outerHTML` 哈希，不一致返回 409；
- 配置回写：`customXml/esignConfig.xml`，再次上传可识别；
- 验证开关：`esign.demo-mode=true` 时允许 `signerPersonnelId` 指定签署人；
- 文件：源 docx、签名图、归档 PDF 走 `file_info`；`file-types.yml` 增加 `DOC_TEMPLATE` / `DOC_RECORD_PDF`。

表结构、签名流程细节沿用 `docs/esignature-implementation-plan.md`。

---

## 6. 文件清单

### 修改

```
src/views/personnel_file/index.vue     # 外层加 ElTabs + 引入 DocSignDemo
```

### 新增

```
src/views/personnel_file/components/doc-sign/DocSignDemo.vue
src/views/personnel_file/components/doc-sign/TemplatePanel.vue
src/views/personnel_file/components/doc-sign/RecordPanel.vue
src/views/personnel_file/components/doc-sign/ProfilePanel.vue
src/views/personnel_file/components/doc-sign/DocPaper.vue
src/views/personnel_file/components/doc-sign/SignDialog.vue
src/views/personnel_file/components/doc-sign/SignaturePad.vue

src/api/esign.ts
src/api/doc.ts

src/utils/doc/print.ts
src/utils/doc/pageStyle.ts
```

### 不做

- 不新增路由/菜单；
- 不做字段键值对；
- 不做服务端 PDF（验证版先用浏览器打印）。

---

## 7. 工期（验证版）

| 阶段 | 内容 | 后端 | 前端 |
|---|---|---|---|
| P0 | 签名档案接口 + ProfilePanel | 2d | 2d |
| P1 | docx 解析 + 模板 CRUD | 4d | — |
| P2 | TemplatePanel（上传、框选、签名位、锁定项、发布） | 1d | 5d |
| P3 | RecordPanel（创建、编辑、锁定校验） | 2d | 3d |
| P4 | SignDialog + 服务端插签名 + 验签 | 2d | 2d |
| P5 | 联调、打印、边界处理 | 2d | 2d |

合计约 **11 人日后端 + 14 人日前端**，2 人并行约 2.5 周。

---

## 8. 风险

| 风险 | 对策 |
|---|---|
| 人员档案页变重 | demo 用 `lazy`，样式隔离在 `doc-sign` 目录内 |
| 验证用签署人切换与正式逻辑冲突 | 用 `demo-mode` 开关隔离，正式版删除该参数 |
| 打印仍有页眉页脚 | 验证版接受提示；正式版服务端 PDF |
| Word 复杂版式 | 解析 warnings；验证版允许轻微差异 |

---

## 9. 待确认

1. Tab 放在**人员档案列表页**（本方案），还是放进**人员编辑弹窗**里？
2. 验证时是否允许下拉选择“当前签署人”（`demo-mode`），还是必须切换登录账号？
3. 模板 docx 在 demo 内单独上传，还是复用人员附件里已有的 Word 文件？
4. 验证版是否需要“下载带配置 docx”，还是先只做在线配置+签署？
