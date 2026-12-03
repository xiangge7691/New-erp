# 电子签名 + Word 记录 · 前端对接文档

| 项 | 内容 |
|---|---|
| 日期 | 2026-12-03 |
| 后端 | `New-erp`（Spring Boot） |
| 前端 | `art-design-pro-main`（Vue 3 + TS + Element Plus） |
| 本版范围 | 签名档案、模板配置、记录填写/签署/验签、带配置 docx 下载 |
| 不包含 | 字段键值对、CA、服务端 PDF |

---

## 1. 总体约定

### 1.1 认证

除登录外所有接口都需要：

```
Authorization: Bearer <token>
```

项目已有 `src/utils/http` 自动注入 token，直接用 `request` 即可。

### 1.2 响应格式

```json
{
  "code": 200,
  "message": "操作成功",
  "data": {},
  "warnings": null,
  "timestamp": 1796260976679
}
```

- `code=200` 成功；`400` 参数/业务校验失败；`401` 未登录；`403` 无权限；`500` 系统异常。
- `request` 封装已把 `data` 直接返回，业务代码拿到的就是 `data`。
- `400` 的 `message` 可直接展示给用户。

### 1.3 分页

后端统一返回：

```json
{ "items": [], "totalCount": 0, "pageIndex": 0, "pageSize": 20 }
```

- `pageIndex` 从 0 开始；
- 前端 `useTable` 适配：

```ts
const responseAdapter = (res: any) => ({
  records: res.items,
  total: res.totalCount,
  current: res.pageIndex + 1,
  size: res.pageSize
})
```

---

## 2. 类型定义

建议放在 `src/api/doc.ts`：

```ts
/** 页面设置（twips） */
export interface DocPage {
  w: number
  h: number
  orient: 'portrait' | 'landscape'
  margin: { top: number; right: number; bottom: number; left: number }
}

export interface DocRole {
  key: string
  name: string
}

export interface DocLock {
  id: string
  name: string
  elements: string[]
}

export interface DocSlot {
  id: string
  elId: string
  role: string
  /** AUTO | DOC | SELF | 自定义锁定项ID */
  lockId: string
  meaning?: string
}

export interface DocConfig {
  roles: DocRole[]
  locks: DocLock[]
  slots: DocSlot[]
}

export interface DocParseResult {
  fileId: number
  html: string
  page: DocPage
  elementCount: number
  warnings: string[]
}

export interface DocTemplate {
  templateId: number
  code: string
  name: string
  category?: string
  status: 'DRAFT' | 'PUBLISHED' | 'DISABLED'
  currentVersionId?: number
  sourceFileId?: number
  remark?: string
}

export interface DocTemplateVersion {
  versionId: number
  templateId: number
  versionNo: number
  html: string
  configJson: string
  pageJson: string
  status: 'DRAFT' | 'PUBLISHED'
}

export interface DocRecord {
  recordId: number
  recordNo: string
  templateId: number
  templateVersionId: number
  title: string
  status: 'DRAFT' | 'SIGNING' | 'LOCKED'
  html: string
  pageJson?: string
  signedCount: number
}

export interface EsignRecord {
  recordId: number
  signNo: string
  slotId?: string
  signScope: 'DOC' | 'BLOCK'
  blockId?: string
  signerName?: string
  employeeNo?: string
  meaning?: string
  signImageFileId?: number
  signedTime?: string
}
```

---

## 3. API 模块

### 3.1 `src/api/esign.ts`

```ts
import request from '@/utils/http'

export interface EsignProfile {
  profileId?: number
  personnelFileId?: number
  personnelName?: string
  employeeNo?: string
  signImageFileId?: number
  imageUrl?: string
  status?: number
}

/** 当前登录人签名档案（未设置时 data 为 null） */
export function getEsignProfile() {
  return request.get<EsignProfile | null>({ url: '/api/esign/profile' })
}

/** 上传/替换签名图 */
export function uploadSignature(file: File) {
  const fd = new FormData()
  fd.append('file', file)
  return request.post<EsignProfile>({ url: '/api/esign/profile/image', data: fd })
}

/** 签名图（二进制） */
export function getSignatureImage() {
  return request.request<Blob>({
    url: '/api/esign/profile/image',
    method: 'GET',
    responseType: 'blob'
  })
}

export function enableSignature() {
  return request.post<boolean>({ url: '/api/esign/profile/enable' })
}

export function disableSignature() {
  return request.post<boolean>({ url: '/api/esign/profile/disable' })
}
```

> `<img :src="...">` 不能带 Authorization，签名图必须先 `getSignatureImage()` 拿 Blob，再 `URL.createObjectURL` 显示，组件卸载时 `revokeObjectURL`。

### 3.2 `src/api/doc.ts`

```ts
import request from '@/utils/http'
import type {
  DocConfig, DocPage, DocParseResult, DocRecord,
  DocTemplate, DocTemplateVersion, EsignRecord
} from './types/doc'

/** 上传 docx 解析 */
export function parseDocx(file: File) {
  const fd = new FormData()
  fd.append('file', file)
  return request.post<DocParseResult>({
    url: '/api/doc/templates/parse',
    data: fd,
    timeout: 60000
  })
}

/** 新建模板草稿 */
export function createTemplate(data: {
  sourceFileId: number
  code: string
  name: string
  category?: string
  remark?: string
  html: string
  configJson: string
  pageJson: string
}) {
  return request.post<{ template: DocTemplate; version: DocTemplateVersion }>({
    url: '/api/doc/templates',
    data
  })
}

/** 保存模板草稿 */
export function updateTemplate(id: number, data: {
  sourceFileId?: number
  code: string
  name: string
  category?: string
  remark?: string
  html: string
  configJson: string
  pageJson: string
}) {
  return request.put<{ template: DocTemplate; version: DocTemplateVersion }>({
    url: `/api/doc/templates/${id}`,
    data
  })
}

export function publishTemplate(id: number) {
  return request.post<{ template: DocTemplate; version: DocTemplateVersion }>({
    url: `/api/doc/templates/${id}/publish`
  })
}

export function listTemplates(params: { pageIndex: number; pageSize: number; keyword?: string }) {
  return request.get<{ items: DocTemplate[]; totalCount: number }>({
    url: '/api/doc/templates',
    params
  })
}

export function getTemplate(id: number) {
  return request.get<{ template: DocTemplate; version: DocTemplateVersion }>({
    url: `/api/doc/templates/${id}`
  })
}

export function listTemplateVersions(id: number) {
  return request.get<DocTemplateVersion[]>({ url: `/api/doc/templates/${id}/versions` })
}

/** 下载带配置 docx */
export function downloadTemplateDocx(id: number) {
  return request.request<Blob>({
    url: `/api/doc/templates/${id}/docx`,
    method: 'GET',
    responseType: 'blob'
  })
}

/** 创建记录 */
export function createRecord(data: {
  templateId: number
  title?: string
  bizType?: string
  bizId?: number
}) {
  return request.post<DocRecord>({ url: '/api/doc/records', data })
}

export function listRecords(params: {
  pageIndex: number
  pageSize: number
  keyword?: string
  status?: string
}) {
  return request.get<{ items: DocRecord[]; totalCount: number }>({
    url: '/api/doc/records',
    params
  })
}

export function getRecord(id: number) {
  return request.get<{
    record: DocRecord
    config: DocConfig
    page: DocPage
    signatures: EsignRecord[]
  }>({ url: `/api/doc/records/${id}` })
}

/** 保存记录 HTML（已锁元素被改会返回 400） */
export function saveRecordHtml(id: number, html: string) {
  return request.put<DocRecord>({
    url: `/api/doc/records/${id}/html`,
    data: { html }
  })
}

/** 签署 */
export function signRecord(id: number, data: {
  slotId: string
  password: string
  /** 仅验证版、且后端 esign.demo-mode=true 时生效 */
  signerPersonnelId?: number
}) {
  return request.post<{
    signNo: string
    status: 'SIGNING' | 'LOCKED'
    html: string
    locked: string[]
  }>({ url: `/api/doc/records/${id}/sign`, data })
}

export function listSignatures(id: number) {
  return request.get<EsignRecord[]>({ url: `/api/doc/records/${id}/signatures` })
}

export function lockRecord(id: number) {
  return request.post<boolean>({ url: `/api/doc/records/${id}/lock` })
}

export function verifyRecord(id: number) {
  return request.get<{ valid: boolean; errors: string[] }>({
    url: `/api/doc/records/${id}/verify`
  })
}
```

> 下载 Blob 时 `request` 已带 token，可直接 `file-saver` 保存。

---

## 4. 页面组织

按“验证版”方案，全部放在人员档案页：

```
src/views/personnel_file/
├── index.vue                     # 外层加 ElTabs
└── components/doc-sign/
    ├── DocSignDemo.vue           # 容器：子 Tab + 签署人选择
    ├── TemplatePanel.vue         # 模板配置
    ├── RecordPanel.vue           # 填写/签署
    ├── ProfilePanel.vue          # 我的签名
    ├── DocPaper.vue              # HTML 渲染 + 选择
    ├── SignDialog.vue
    └── SignaturePad.vue
```

`index.vue`：

```vue
<ElTabs v-model="activeTab">
  <ElTabPane label="人员档案" name="list">
    <!-- 现有内容 -->
  </ElTabPane>
  <ElTabPane label="文档签署（验证）" name="doc-sign" lazy>
    <DocSignDemo />
  </ElTabPane>
</ElTabs>
```

后续要换到其他页面，只需挂 `<DocSignDemo />` 或拆出的 `TemplatePanel` / `RecordPanel`，接口不变。

---

## 5. DocPaper 渲染规范

### 5.1 页面尺寸

后端 `page` 单位是 **twips**（1/1440 英寸）：

```ts
const twipToPx = (t: number) => Math.round((t / 1440) * 96)
const twipToMm = (t: number) => (t / 1440) * 25.4
```

```ts
const width = twipToPx(page.w)
const height = twipToPx(page.h)
const padding = [
  twipToPx(page.margin.top),
  twipToPx(page.margin.right),
  twipToPx(page.margin.bottom),
  twipToPx(page.margin.left)
].join('px ') + 'px'
```

打印规则：

```css
@page { size: 297mm 210mm; margin: 0; }
@media print {
  .doc-paper { width: 297mm; min-height: 210mm; padding: 25.4mm; }
}
```

> 横向 A4：`w=16838, h=11906`；纵向：`w=11906, h=16838`。

### 5.2 渲染 HTML

```vue
<div ref="paperRef" class="doc-paper" v-html="html" />
```

注意：

- 后端返回的是 **已标准化** 的 HTML 片段，不要再 `DOMParser` 重排；
- 元素定位全部依赖 `data-el`，不要删除或改写；
- 表格列宽、合并单元格已由 `<colgroup>` / `rowspan` / `colspan` 还原。

### 5.3 选择

规则：

- 只允许选 `[data-el]`；
- `td` 内的 `p` 归一到 `td`；
- 按下拖动按文档顺序收集；
- `Ctrl` 加选/取消；
- 表格矩形框选可选做。

产出 `string[]`（elId），供“设为签名位”“创建锁定项”使用。

```ts
function normalizeEl(el: HTMLElement): HTMLElement {
  return el.tagName === 'P' && el.closest('td') ? (el.closest('td') as HTMLElement) : el
}
```

### 5.4 签名位占位符（仅前端）

模板 HTML 本身没有签名位，前端按 `config.slots` 渲染占位符：

```html
<span class="esign-slot" data-slot-id="S1" contenteditable="false">✍ 检查人</span>
```

点击占位符打开 `SignDialog`。

**保存前必须清理**（否则会写进记录 HTML）：

```ts
function sanitizeForSave(root: HTMLElement) {
  root.querySelectorAll(
    '.esign-slot, .doc-mark, .doc-selected, .lock-hint'
  ).forEach((n) => n.remove())
  return root.innerHTML
}
```

服务端返回的签名块是 `.esign-block`，**不要删除**，它是记录内容的一部分。

---

## 6. 模板配置流程

### 6.1 新建

1. `ElUpload` 选择 `.docx`；
2. `parseDocx(file)` → `{ fileId, html, page }`；
3. 渲染 `DocPaper`；
4. 选择元素 → `config.slots`；
5. 选择多个元素 → `config.locks`；
6. 填 `code/name/category`；
7. `createTemplate({ sourceFileId, code, name, html, configJson: JSON.stringify(config), pageJson: JSON.stringify(page) })`；
8. `publishTemplate(id)`。

### 6.2 配置 JSON

```json
{
  "roles": [
    { "key": "R1", "name": "检查人" },
    { "key": "R2", "name": "复核人" }
  ],
  "locks": [
    { "id": "L1", "name": "整表锁定", "elements": ["e2", "e3", "e4"] }
  ],
  "slots": [
    { "id": "S1", "elId": "e10", "role": "R1", "lockId": "L1", "meaning": "检查" },
    { "id": "S2", "elId": "e11", "role": "R2", "lockId": "L1", "meaning": "复核" }
  ]
}
```

- `lockId` 可选：`AUTO`（最近表格）、`DOC`（整篇）、`SELF`（仅签名元素）、自定义锁定项 ID；
- 发布时后端校验 `slots` 至少一个；
- 发布后版本冻结，再保存会生成新版本草稿。

### 6.3 编辑已有模板

`getTemplate(id)` → `version.html/configJson/pageJson` → 反序列化渲染。

### 6.4 下载带配置 docx

```ts
const blob = await downloadTemplateDocx(id)
saveAs(blob, `${name}-esign.docx`)
```

后端已把 `configJson` 写入 `customXml/esignConfig.xml`；把该文件重新上传时，前端可读取配置恢复（可选，后端暂不解析）。

---

## 7. 记录填写与签署

### 7.1 创建

```ts
const record = await createRecord({
  templateId,
  title: '腰痹康丸饮片干燥粉碎记录',
  bizType: 'PERSONNEL_FILE',
  bizId: personnelId
})
```

### 7.2 详情

```ts
const { record, config, page, signatures } = await getRecord(recordId)
```

- `record.html` 是服务端权威内容；
- `signatures` 用来判断哪些 `slotId` 已签。

### 7.3 编辑保存

- `contenteditable` 容器；
- 输入防抖 800ms：

```ts
const html = sanitizeForSave(paperRef.value!)
await saveRecordHtml(recordId, html)
```

- 返回 400 且 message 含“已锁定元素被修改”：
  - 提示“已锁定内容被修改，正在恢复”；
  - 重新 `getRecord` 覆盖页面。

> 锁定是元素级：`doc_record_lock` 里存了每个 `[data-el]` 的 `outerHTML` 哈希。

### 7.4 签署

点击 `.esign-slot`：

```ts
const res = await signRecord(recordId, {
  slotId: 'S1',
  password: form.password,
  signerPersonnelId: demoMode ? selectedPersonnelId : undefined
})
```

成功后：

- 用 `res.html` 替换 `DocPaper`；
- 重新渲染剩余签名位（已签的 `slotId` 跳过）；
- 状态：`SIGNING` / 全部签完 `LOCKED`；
- `LOCKED` 时关闭 `contenteditable`、隐藏保存。

密码就是**登录密码**（Argon2 校验）；输错后端返回 400 “密码错误”。

### 7.5 验签

```ts
const { valid, errors } = await verifyRecord(recordId)
```

- `valid=false` 时展示 `errors`（如“已锁定元素被修改：e12”“记录尚无签名”）。

---

## 8. 我的签名

1. Canvas 手写或上传图片；
2. 裁剪空白，导出 PNG；
3. 限制 ≤1000×400、≤500KB（后端强制）；
4. `uploadSignature(file)`；
5. 预览：`getSignatureImage()` → Blob URL；
6. 启用/停用：`enableSignature` / `disableSignature`。

Canvas 要点：

- 按 `devicePixelRatio` 设置画布尺寸；
- `pointerdown/move/up` 绘制；
- 导出前按实际笔迹裁剪透明边。

---

## 9. 打印 / PDF

一期用浏览器打印：

```ts
const page = detail.page
const wmm = twipToMm(page.w)
const hmm = twipToMm(page.h)
// 注入 @page 到打印样式，再 window.print()
```

建议用隐藏 iframe 打印，避免主页面样式干扰：

```ts
const iframe = document.createElement('iframe')
iframe.style.position = 'fixed'
iframe.style.right = '0'
iframe.style.bottom = '0'
iframe.style.width = '0'
iframe.style.height = '0'
document.body.appendChild(iframe)
iframe.contentDocument!.write(`<html><head><style>@page{size:${wmm}mm ${hmm}mm;margin:0}
.doc-paper{width:${wmm}mm;padding:${mt}mm ${mr}mm ${mb}mm ${ml}mm;box-sizing:border-box}
</style></head><body>${html}</body></html>`)
iframe.contentDocument!.close()
iframe.contentWindow!.print()
```

注意事项：

- 打印对话框里关闭“页眉和页脚”、边距选“无”；
- 长期方案是后端生成 PDF（本版未实现）。

---

## 10. 错误与提示

| 场景 | 后端返回 | 前端处理 |
|---|---|---|
| 未登录 | 401 | 已由 request 拦截跳登录 |
| 未绑定人员档案 | 400 `当前账号未绑定人员档案，不能使用电子签名` | 提示先维护人员档案 |
| 未设置签名图 | 400 `签署人尚未设置签名图片` | 跳“我的签名” |
| 密码错误 | 400 `密码错误` | 清空密码、提示 |
| 签名位已签 | 400 `该签名位已签署` | 刷新详情 |
| 锁定元素被改 | 400 `已锁定元素被修改：e12` | 重新拉详情 |
| 模板未发布 | 400 `模板尚未发布，不能创建记录` | 提示先发布 |
| 模板配置为空 | 400 `请至少配置一个签名位` | 配置页校验 |
| 文件类型 | 400 `只支持 .docx 文件...` | 上传前校验后缀 |

---

## 11. 联调顺序

1. `GET /api/esign/profile`，确认当前账号能取到人员档案；
2. 上传签名图，`GET /api/esign/profile/image` 能看到图；
3. 上传 docx，确认 `html/page` 正常；
4. 创建模板 → 发布；
5. 创建记录 → 保存 HTML；
6. 签署一个签名位 → 确认返回 HTML 出现 `.esign-block`；
7. 再改已锁元素 → 确认 400；
8. 验签 → `valid=true`；
9. 下载 docx → 用 Word 打开确认配置部件存在。

---

## 12. 后端待确认项

- 验证版签署人切换需要后端 `esign.demo-mode=true`；当前 `application.yml` 为 `false`。
- 服务端 PDF 未实现，打印仍由浏览器完成。
- `POST /parse` 只解析正文，图片/文本框暂不渲染，返回 `warnings`。
