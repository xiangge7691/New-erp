# 电子签名 · Word 模板与签署 实施方案（待确认）

| 项 | 内容 |
|---|---|
| 日期 | 2026-12-02 |
| 状态 | 方案待确认，确认后开工 |
| 前置 | 电子签名基础模块（签名档案 + 通用签名接口，见 `docs/esignature-design.md`） |
| 原型 | `docs/prototype/esign/template.html`（Word 拖入、标记签名位/锁定项、运行签署） |
| 技术栈 | Java 21 · Spring Boot 3.5.5 · MyBatis-Plus 3.5.5 · Apache POI 5.2.3（已在 pom） |

---

## 0. 结论摘要

| 事项 | 方案 |
|---|---|
| Word 解析 | **服务端 POI 解析**，输出带稳定元素 ID 的 HTML + 文档模型；前端不再本地解析 |
| 模板配置 | 模板 + 版本；签名位、锁定项、角色存 `config_json`；发布后版本冻结 |
| 记录运行 | 按模板版本生成记录实例，HTML 快照可编辑；服务端负责锁定校验 |
| 签名插入 | **服务端插入签名块**（客户端只传 slotId + 密码），避免前端伪造签名图 |
| 锁定 | 签名时记录被锁元素的 HTML 哈希；后续保存逐个比对，变了就拒绝 |
| PDF | 一期用 HTML 快照 + 打印/PDF；二期按需接 PDF 归档（LibreOffice 或 headless Chromium） |
| 工期 | 后端 12~15 人日，前端 8~10 人日，联调测试 5 人日 |

---

## 1. 范围与前提

### 1.1 本期范围

- Word 模板上传、解析、版本管理；
- 可视化配置：签名位、锁定项、角色；
- 记录实例：创建、编辑、签署、锁定、验签；
- 权限、审计、文件存储接入现有 `file_info`。

### 1.2 不在本期

- CA / 可信时间戳（预留 `provider_code`）；
- Word 在线协同编辑（OnlyOffice/PageOffice）；
- 已签记录的 Word 回写（只保证 HTML/PDF 归档）。

### 1.3 依赖

- 电子签名基础模块：`sys_esign_profile`、`sys_esign_record`、签名图接口；
- 文件模块：`file_info`、`/api/files/upload-business`；
- 人员档案：`personnel_file`（签名人必须绑定人员）。

---

## 2. 总体架构

```
┌────────────── 前端 ──────────────┐
│ 模板配置页                        │
│  上传 docx → 渲染 HTML → 拖选     │
│  标记签名位 / 锁定项 → 保存发布   │
│                                   │
│ 记录签署页                        │
│  渲染记录 HTML → 编辑 → 点签名位  │
│  输密码 → 刷新 HTML（服务端插入） │
└───────────────┬──────────────────┘
                │ REST /api/doc-*
┌───────────────▼──────────────────┐
│ 后端                              │
│ DocTemplateController/Service     │
│ DocRecordController/Service       │
│ DocxParserService（POI）          │
│ DocHtmlGuard（jsoup 锁定校验）    │
│ EsignService（复用签名模块）      │
│ FileService（file_info）          │
└───────────────┬──────────────────┘
                │
        MySQL + 本地文件存储
```

---

## 3. 关键技术决策

### 3.1 解析放在服务端（POI）

- 原型里浏览器解压 ZIP 是为了离线演示；生产必须服务端解析，保证：
  - 元素 ID 由服务端生成，前端无法伪造；
  - 同一文件重复解析结果一致；
  - 可提取图片、页眉页脚、样式等浏览器解析做不到的内容。
- POI `XWPFDocument` 解析段落、表格、合并单元格（`getCTTc` 的 `vMerge/gridSpan`），生成统一模型后再渲染 HTML。

### 3.2 文档以 HTML 为运行时载体

- 记录实例存 HTML 快照（含 `data-el`），前端直接渲染，编辑、签名都在这份 HTML 上；
- Word 只作为模板源文件，不参与运行时；
- 好处：与原型交互一致、锁定可按元素粒度校验；
- 代价：版式与 Word 有差异，正式打印用统一 CSS 或二期转 PDF。

### 3.3 签名插入在服务端

客户端只提交 `slotId + 密码 + 签名方式`；服务端：

1. 校验人员/角色/密码；
2. 用 jsoup 找到 slot 对应元素；
3. 把签名图 + 姓名 + 时间 + 签名编号插入为 `<span class="esign-block" data-sign-no>`；
4. 重算锁定元素哈希；
5. 返回新 HTML。

这样签名图、时间、编号都无法被前端篡改。

### 3.4 锁定用"元素 HTML 哈希"

签名时对锁定项包含的每个元素计算 `sha256(outerHTML)` 存入 `doc_record_lock`；之后每次保存：

- 解析提交的 HTML；
- 对每个已锁元素重新算哈希；
- 任一不一致或元素缺失 → `409 LOCKED_ELEMENT_CHANGED`。

好处：不需要预先定义"字段"，保留自由编辑；代价：空白差异也会触发，需在保存前统一规范化（见 §9）。

---

## 4. 数据模型

### 4.1 模板

```sql
CREATE TABLE doc_template (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    code              VARCHAR(64)  NOT NULL COMMENT '模板编码（唯一）',
    name              VARCHAR(200) NOT NULL COMMENT '模板名称',
    category          VARCHAR(64)  NULL COMMENT '分类：批记录/检验/设备...',
    status            VARCHAR(16)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED/DISABLED',
    current_version_id BIGINT      NULL COMMENT '当前发布版本',
    source_file_id    BIGINT       NULL COMMENT '原始 docx（file_info.file_id）',
    remark            VARCHAR(500) NULL,
    created_by        BIGINT       NULL,
    created_time      DATETIME     NULL,
    updated_by        BIGINT       NULL,
    updated_time      DATETIME     NULL,
    is_deleted        TINYINT      NOT NULL DEFAULT 0,
    version           INT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_doc_template_code (code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Word 记录模板';
```

```sql
CREATE TABLE doc_template_version (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    template_id   BIGINT       NOT NULL,
    version_no    INT          NOT NULL COMMENT '版本号，从 1 递增',
    source_file_id BIGINT      NULL COMMENT '本版本对应的 docx',
    content_json  LONGTEXT     NULL COMMENT '解析出的文档模型',
    html          LONGTEXT     NOT NULL COMMENT '渲染后的 HTML（含 data-el）',
    config_json   LONGTEXT     NOT NULL COMMENT '角色/签名位/锁定项/字段键值对',
    status        VARCHAR(16)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/PUBLISHED',
    published_by  BIGINT       NULL,
    published_time DATETIME    NULL,
    created_by    BIGINT       NULL,
    created_time  DATETIME     NULL,
    updated_by    BIGINT       NULL,
    updated_time  DATETIME     NULL,
    is_deleted    TINYINT      NOT NULL DEFAULT 0,
    version       INT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_doc_tpl_version (template_id, version_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='模板版本';
```

`config_json` 结构：

```json
{
  "roles": [
    {"key": "R1", "name": "检查人"},
    {"key": "R2", "name": "复核人"}
  ],
  "locks": [
    {"id": "L1", "name": "整表锁定", "elements": ["e12"]}
  ],
  "fields": [
    {"key": "品名", "keyElId": "e5", "valueElId": "e6"},
    {"key": "批号", "keyElId": "e7", "valueElId": "e8"}
  ],
  "slots": [
    {"id": "S1", "elId": "e30", "role": "R1", "lockId": "L1", "meaning": "REVIEW"},
    {"id": "S2", "elId": "e31", "role": "R2", "lockId": "L1", "meaning": "RECHECK"}
  ]
}
```

### 4.2 记录

```sql
CREATE TABLE doc_record (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    record_no         VARCHAR(50)  NOT NULL COMMENT '记录编号 DR-YYYYMMDD-NNN',
    template_id       BIGINT       NOT NULL,
    template_version_id BIGINT     NOT NULL,
    title             VARCHAR(200) NOT NULL,
    biz_type          VARCHAR(64)  NULL COMMENT '关联业务类型（WORK_ORDER 等）',
    biz_id            BIGINT       NULL,
    status            VARCHAR(16)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/SIGNING/LOCKED/ARCHIVED',
    html              LONGTEXT     NOT NULL COMMENT '当前 HTML 快照',
    content_hash      CHAR(64)     NULL COMMENT '整篇摘要',
    pdf_file_id       BIGINT       NULL COMMENT '归档 PDF',
    signed_count      INT          NOT NULL DEFAULT 0,
    created_by        BIGINT       NULL,
    created_time      DATETIME     NULL,
    updated_by        BIGINT       NULL,
    updated_time      DATETIME     NULL,
    is_deleted        TINYINT      NOT NULL DEFAULT 0,
    version           INT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_doc_record_no (record_no),
    KEY idx_doc_record_tpl (template_id, template_version_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='记录实例';
```

```sql
CREATE TABLE doc_record_lock (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    record_id     BIGINT       NOT NULL,
    lock_id       VARCHAR(64)  NOT NULL COMMENT '模板中的锁定项 ID；DOC=整篇',
    element_hashes LONGTEXT    NOT NULL COMMENT 'JSON: {elId: sha256}',
    locked_by     BIGINT       NULL COMMENT '触发的签名记录 ID',
    locked_time   DATETIME     NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_doc_record_lock (record_id, lock_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='记录锁定快照';
```

签名事件复用 `sys_esign_record`，新增：

```sql
ALTER TABLE sys_esign_record
  ADD COLUMN slot_id VARCHAR(64) NULL COMMENT '文档模板签名位ID';
```

---

## 5. Word 解析与文档模型

### 5.1 解析规则

| Word 元素 | 处理 |
|---|---|
| 段落 `w:p` | 输出 `<p data-el="eN">`；识别 `Heading` → `h2`；对齐 `w:jc` |
| 页面设置 `w:sectPr` | 读取 `w:pgSz`（纸张宽高/横向）与 `w:pgMar`（页边距），渲染时设置纸张尺寸与内边距，打印时同步 `@page size` |
| 表格 `w:tbl` | 输出 `<table>`，处理 `gridSpan`（colspan）与 `vMerge`（rowspan）；按 `w:tblGrid` 还原列宽，按 `w:trHeight` 还原行高 |
| 文本 | 拼接 run 文本，保留换行 `w:br`、制表 `w:tab` |
| 图片 | 导出到 `file_info`，`<img src="/api/files/{id}">` |
| 页眉页脚 | 一期忽略（记录类文档通常无关键内容） |
| 编号列表 | 一期按文本输出，不还原自动编号 |

### 5.2 元素 ID 规则

按文档顺序对 `p`、`td`、`table` 编号 `e1…eN`，写入 HTML `data-el`，并存入 `content_json`。签名位/锁定项都引用这些 ID。

> ID 必须由后端生成并随 HTML 返回，前端只读；重新解析同一文件 ID 稳定（顺序遍历）。

### 5.3 解析接口返回

```json
{
  "html": "<div class=\"docx-doc\">…<td data-el=\"e12\">…</td>…</div>",
  "elementCount": 42,
  "sourceFileId": 1001,
  "warnings": ["已忽略图片 2 张"]
}
```

### 5.4 配置回写 Word（round-trip）

模板配置除了存数据库，还要能写回 `.docx`，让文件本身携带配置：

- 写入 OPC 自定义部件：
  - `customXml/esignConfig.xml`：`<esign:config>Base64(JSON)</esign:config>`；
  - `customXml/esignConfigProps.xml` 与 `customXml/_rels/esignConfig.xml.rels`；
  - `[Content_Types].xml` 增加对应 Override；
  - `word/_rels/document.xml.rels` 增加 customXml 关系。
- 同时记录 `word/document.xml` 的 SHA-256。
- 再次上传该文件：
  1. 正常解析正文；
  2. 读取 `customXml/esignConfig.xml`，反序列化配置；
  3. 摘要一致 → 自动恢复签名位、锁定项、字段；
  4. 摘要不一致（Word 重排过正文）→ 仍尝试恢复，但提示"文档已修改，请复核配置"。
- 后端实现：POI 的 `XWPFDocument` 支持 `getCustomXmlParts` / `addCustomXmlPart`；也可直接操作 OPC 包。保存时保留原有所有部件，避免丢图片/样式。
- 前端：配置页提供「保存为 Word（含配置）」下载；运行页不需要。

> 配置写回的意义：同一份 Word 会反复流转（QA 维护、版本归档），把配置内嵌可避免每次重新标记。

### 5.5 字段键值对（多文档提取）

- 配置期：先选「标签元素」（如“批号”“品名”），再 Ctrl 选「值元素」（对应的空单元格/值单元格），生成：

```json
{"key": "批号", "keyElId": "e8", "valueElId": "e9"}
```

- key 默认取标签元素文本（去空格、去尾部冒号），可手动覆盖；
- **key 允许重复**：同一 key 可对应多个值元素（如两张表都有“批号”），提取时按出现顺序合并为数组：`{"批号": ["A", "B"]}`；需要区分时可改名为“批号（前段）/批号（后段）”；
- 运行期：按 `valueElId` 提取文本，形成 `{批号: "20261127-01", 品名: "腰痹康丸"}`；
- 用途：
  - 多份 Word 共用同一套 key，便于汇总/对比；
  - 记录创建时可用 key 自动填充表头；
  - 对接批记录/工单时按 key 映射业务字段。
- 提取规则：取元素 `innerText`，剔除签名块/标记；单元格内多段合并为一行。

---

## 6. 接口设计

统一前缀 `/api/doc`，响应 `ApiResponse`，分页 `PageRequestDto`。

### 6.1 模板

| # | 方法 | 路径 | 说明 |
|---|---|---|---|
| 1 | POST | `/api/doc/templates/parse` | 上传 docx（multipart），返回 HTML + 元素数 |
| 2 | POST | `/api/doc/templates` | 新建模板草稿（code、name、sourceFileId、html、config） |
| 3 | PUT | `/api/doc/templates/{id}` | 保存草稿配置 |
| 4 | POST | `/api/doc/templates/{id}/publish` | 发布新版本 |
| 5 | GET | `/api/doc/templates` | 分页查询 |
| 6 | GET | `/api/doc/templates/{id}` | 详情（含当前版本 config） |
| 7 | GET | `/api/doc/templates/{id}/versions` | 版本列表 |
| 8 | GET | `/api/doc/template-versions/{vid}/html` | 取版本 HTML |
| 9 | POST | `/api/doc/templates/{id}/disable` | 停用 |
| 10 | GET | `/api/doc/templates/{id}/docx` | 下载内嵌配置的 docx（保存为 Word） |

### 6.2 记录

| # | 方法 | 路径 | 说明 |
|---|---|---|---|
| 10 | POST | `/api/doc/records` | 按模板版本创建记录（可带 bizType/bizId） |
| 11 | GET | `/api/doc/records/{id}` | 详情（html + config + 签名状态） |
| 12 | PUT | `/api/doc/records/{id}/html` | 保存编辑（校验锁定元素） |
| 13 | POST | `/api/doc/records/{id}/sign` | 签署（slotId + 密码） |
| 14 | GET | `/api/doc/records/{id}/signatures` | 签名列表 |
| 15 | POST | `/api/doc/records/{id}/lock` | 手动整篇锁定（管理员） |
| 16 | GET | `/api/doc/records/{id}/verify` | 验签 |
| 17 | GET | `/api/doc/records` | 分页查询 |
| 18 | GET | `/api/doc/records/{id}/pdf` | 导出 PDF（二期） |
| 19 | GET | `/api/doc/records/{id}/fields` | 按配置提取字段键值对 |

### 6.3 签署请求

```json
{
  "slotId": "S1",
  "password": "******",
  "requestId": "sign-20261202-001"
}
```

响应：

```json
{
  "signNo": "ES-20261202-0001",
  "status": "SIGNING",
  "html": "<div class=\"docx-doc\">…签名块已插入…</div>",
  "locked": ["L1"]
}
```

---

## 7. 后端实现要点

### 7.1 类结构

| 层 | 类 |
|---|---|
| Entity | `DocTemplate`、`DocTemplateVersion`、`DocRecord`、`DocRecordLock` |
| Mapper | 上述 4 个 + 复用 `EsignRecordMapper` |
| Service | `DocTemplateService`、`DocRecordService`、`DocSignService`、`DocxParserService`、`DocHtmlGuard` |
| Controller | `DocTemplateController`、`DocRecordController` |
| DTO | `DocParseResultDto`、`DocTemplateConfigDto`、`DocRecordDetailDto`、`DocSignRequest` |

### 7.2 解析服务（POI）

```java
DocParseResult parse(MultipartFile file) {
    try (XWPFDocument doc = new XWPFDocument(file.getInputStream())) {
        // 遍历 body elements，生成 Block 树
        // 表格处理 gridSpan / vMerge
        // 输出 HTML 与元素列表
    }
}
```

- 图片：`XWPFPictureData` 落 `file_info`，HTML 引用 `/api/files/{id}`；
- 解析失败返回明确错误（旧版 .doc、加密文档、损坏文件）。

### 7.3 保存与锁定校验（jsoup）

```java
void saveHtml(Long recordId, String html) {
    DocRecord rec = get(recordId);
    List<DocRecordLock> locks = lockMapper.selectByRecord(recordId);
    Document newDoc = Jsoup.parseBodyFragment(html);
    for (DocRecordLock lock : locks) {
        Map<String, String> expect = JSON.parseObject(lock.getElementHashes(), Map.class);
        expect.forEach((elId, hash) -> {
            Element el = newDoc.selectFirst("[data-el=" + elId + "]");
            if (el == null || !sha256(el.outerHtml()).equals(hash)) {
                throw new BizException(409, "LOCKED_ELEMENT_CHANGED", "元素 " + elId + " 已锁定");
            }
        });
    }
    rec.setHtml(html);
    rec.setContentHash(sha256(html));
    update(rec);
}
```

### 7.4 签署流程

1. 登录态 → `personnel_file`（在职）；
2. 记录状态 ∈ {DRAFT, SIGNING}；
3. `slotId` 属于当前模板版本，且未签；
4. 校验登录密码（失败锁定策略同签名模块）；
5. jsoup 定位 `slot.elId`，插入签名块：

```html
<span class="esign-block" data-sign-no="ES-..." contenteditable="false">
  <img src="/api/files/{signImageFileId}">
  <span class="meta">检查人 · 张三 · 2026-12-02 16:20:31</span>
</span>
```

6. 确定锁定项：`slot.lockId` → 元素集合；`DOC` → 整篇；
7. 计算每个元素 `outerHtml` 哈希，写 `doc_record_lock`；
8. 写 `sys_esign_record`（biz_type=`DOC_RECORD`、slot_id、sign_scope、content_hash）；
9. 若所有 slot 已签 → `status=LOCKED`；
10. 返回新 HTML + 状态。

事务边界：插入 HTML、写锁、写签名事件、更新记录必须同一事务。

### 7.5 权限

| 权限码 | 说明 |
|---|---|
| `doc:template:manage` | 上传/编辑/发布模板 |
| `doc:template:view` | 查看模板 |
| `doc:record:create` | 创建记录 |
| `doc:record:edit` | 编辑记录 |
| `doc:record:sign` | 签署 |
| `doc:record:view` | 查看记录 |
| `doc:record:lock` | 管理员强制锁定 |

签名动作还要校验：slot 角色与当前人员岗位/授权匹配（可先用角色授权表，二期）。

---

## 8. 前端实现

### 8.1 技术前提

现有前端若不是 Vue3/React，方案同样适用：页面拆成两个组件/路由，复用原型 CSS。

### 8.2 模板配置页

| 区块 | 实现 |
|---|---|
| 上传 | `<input type=file accept=".docx">` + 拖拽区，POST 到 `/parse` |
| 预览 | 直接 `v-html` 后端返回的 HTML（已含 `data-el`），**不再在前端解析 docx** |
| 选择 | 复用原型：左键拖选、表格矩形框选、Ctrl 加选 |
| 签名位 | 选中单个元素 → 选角色 → 写入 `slots` |
| 锁定项 | 拖选一片 → 创建并命名 → 写入 `locks` |
| 关联 | 签名位下拉选择锁定项（AUTO/DOC/SELF/自定义） |
| 保存/发布 | PUT 草稿；POST publish 生成新版本 |

前端状态：

```js
{
  templateId, versionId,
  html,                     // 后端返回，不本地改
  roles: [{key,name}],
  locks: [{id,name,elements}],
  fields: [{key,name,elId}],   // 字段键值对
  slots: [{id,elId,role,lockId}]
}
```

### 8.3 记录签署页

| 区块 | 实现 |
|---|---|
| 渲染 | `v-html="record.html"`，`contenteditable` 由状态控制 |
| 编辑 | 输入防抖 800ms → PUT `/html`；409 时提示"已锁定元素被修改"并回滚 |
| 签名 | 点 `.esign-slot` → 高亮该签名位对应的锁定区并显示范围 → 签名弹窗（签名图预览、密码）→ POST `/sign` |
| 刷新 | 用响应 `html` 替换容器，重新绑定点击事件 |
| 状态 | DRAFT 可编辑 / SIGNING 部分锁定 / LOCKED 只读 |
| 导出 | 一期 `window.print()`（专用打印 CSS）；二期下载 PDF |

### 8.4 与原型差异

| 原型 | 生产 |
|---|---|
| 浏览器解析 docx | 服务端解析 |
| localStorage | REST + MySQL |
| 前端插入签名 | 服务端插入并返回 HTML |
| 前端自行锁定 | 服务端哈希校验，前端只做展示 |

---

## 9. 锁定与防篡改细节

1. **HTML 规范化**：保存/哈希前统一处理
   - 去除 `contenteditable` 属性；
   - 属性排序；
   - 折叠空白（元素间空白保留一个空格）；
   - 统一签名块结构。
2. **哈希粒度**：按 `data-el` 元素 `outerHTML`；整篇另存一份总哈希。
3. **锁定不可解**：正式环境不提供"解锁"；确需修改走撤销签名（新增 REVOKE 事件）并留痕。
4. **验签**：
   - 重新解析当前 HTML，逐元素比哈希；
   - 比对各 `sys_esign_record.content_hash`；
   - 返回差异元素列表。

---

## 10. PDF 归档（二期）

| 方案 | 优点 | 缺点 |
|---|---|---|
| A. 浏览器打印 | 零依赖，一期可用 | 非服务端归档，样式受浏览器影响 |
| B. headless Chromium（Playwright） | 与页面渲染一致 | 需部署 Chromium 服务 |
| C. LibreOffice 转 docx→PDF | 版式最接近 Word | 需装 LibreOffice；签名需 PDFBox 叠加 |
| D. openhtmltopdf | 纯 Java | CSS 支持有限，表格易走样 |

建议：一期 A；二期若要求"服务端归档 PDF"，选 B（与 HTML 同源，签名已嵌入）或 C（版式优先）。需要部署环境确认。

---

## 11. 实施阶段与工期

| 阶段 | 内容 | 后端 | 前端 |
|---|---|---|---|
| P0 | docx 解析 + 模板 CRUD + 版本 | 4 天 | — |
| P1 | 模板配置页（拖选、签名位、锁定项、发布） | — | 5 天 |
| P2 | 记录创建/编辑/保存 + 锁定校验 | 3 天 | 3 天 |
| P3 | 签署（服务端插签名、锁、签名事件） | 3 天 | 2 天 |
| P4 | 列表、详情、验签、打印 | 2 天 | 2 天 |
| P5 | 权限、审计、单测、联调 | 3 天 | 1 天 |

合计约 **15 人日后端 + 13 人日前端**（含联调缓冲）。

依赖顺序：先做电子签名基础模块（签名档案/密码校验），否则 P3 无法联调。

---

## 12. 待确认问题

1. **PDF 是否必须服务端归档？** 服务器能否安装 LibreOffice 或 Chromium？还是先接受浏览器打印？
2. **记录怎么产生？** 人工新建，还是由批记录/工单自动创建并带表头数据？
3. **模板发布权限**归 QA 还是 IT？是否需要审批流？
4. **签名位角色**是否要与岗位/授权表绑定（如只有 QA 能签复核）？
5. **已签记录修改**是否允许"撤销签名→解锁→重签"？谁有权限？
6. **前端技术栈**是 Vue2 / Vue3 / React？我按对应栈给组件代码。
7. **Word 版式**要求：允许 HTML 渲染的轻微差异，还是必须与 Word 打印一致？

---

## 13. 确认后的第一步

1. 建表 + 实体 + Mapper；
2. `DocxParserService` + `/parse` 接口（先用你那份粉碎记录验证）；
3. 模板 CRUD 与发布；
4. 前端模板配置页对接。

> 建议先用真实模板跑通"上传→解析→配置→发布"，再进记录签署。
