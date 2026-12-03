# 人员档案 · 账号绑定 + 文档编辑内「签名模板」Tab 实施计划

| 项 | 内容 |
|---|---|
| 日期 | 2026-12-03 |
| 背景 | 当前账号未绑定人员档案，点击「我的签名」返回 400；模板配置希望放到 Word 编辑弹窗里 |
| 目标 | 1) 打通账号 ↔ 人员档案绑定；2) 在「编辑文档」弹窗内增加「签名模板」Tab，就地配置签名位/锁定项 |

---

## 1. 为什么提示“当前账号未绑定人员档案”

后端签名人解析逻辑：

```
当前登录 user_id
  → personnel_file.user_id = user_id
  → 取不到 → 400「当前账号未绑定人员档案，不能使用电子签名」
```

签名主体是**人员档案**，账号只是操作凭证。当前 `root` 没有对应的 `personnel_file` 记录，所以：

- 「我的签名」（不传 personnelFileId）必然 400；
- 记录签署（`POST /records/{id}/sign`）同样会 400；
- 列表行上的「签名」按钮（传了 `personnelFileId`）不受影响，可以给任意人员维护签名图。

### 解决办法

在人员档案里维护 **关联账号**（`personnel_file.user_id`）：

- 后端已支持：`PersonnelFileController` 对 `user_id` 做唯一性校验（`uk_user_id`，一个账号只能绑一份人员档案）；
- 前端缺入口：`personnelFileDialog.vue` 里 `userId` 字段被注释掉了，`userList` 已加载但未使用。

补一个「关联账号」下拉即可，不需要改后端。

---

## 2. 模板配置放在 Word 编辑弹窗里

截图位置是 `src/components/word-editor-dialog/index.vue`（人员档案附件 → 编辑 Word）。

改造为两个 Tab：

```
编辑文档 - 粉碎记录模板_已填写.docx
┌──────────────────────────────────────────┐
│  文档编辑  │  签名模板                     │  ← ElTabs
├──────────────────────────────────────────┤
│  Tab1：现有 DocxEditor（保持不变）        │
│  Tab2：DocPaper（后端解析的 HTML）        │
│        + 右侧配置面板                     │
└──────────────────────────────────────────┘
  另存到本地        保存
```

### 2.1 Tab1 文档编辑

保持现有 `DocxEditor`，不改保存逻辑（`saveToServer` → `uploadBusinessFile`）。

### 2.2 Tab2 签名模板

数据流：

```
fileId → previewFile(fileId) → Blob
  → POST /api/doc/templates/parse（multipart）
  → { fileId(模板源文件), html, page, elementCount }
  → DocPaper 渲染 + 拖选
  → 配置 roles / locks / slots
  → POST/PUT /api/doc/templates
  → POST /publish
```

要点：

- 复用当前弹窗已加载的 `docBytes`，不用让用户再选一次文件；
- 解析会生成一份新的模板源文件（`fileId`），与业务附件解耦；
- Tab2 的显示是后端 HTML 版式，不是 DocxEditor 画布，允许轻微差异；
- 保存模板不影响原 Word 附件；如需同步，可后续加“用模板源文件覆盖附件”。

### 2.3 配置面板

左侧：`DocPaper`（HTML + `data-el` + 拖选）
右侧：

- 模板编码 / 名称 / 分类；
- 签名角色（检查人/复核人）；
- 签名位列表（元素、角色、锁定目标）；
- 锁定项列表（名称、元素数）；
- 操作：设为签名位 / 创建锁定项 / 保存 / 发布。

选择逻辑沿用原型：

- 按下拖动按文档顺序收集；
- 表格矩形框选；
- `Ctrl` 加选；
- `td` 内的 `p` 归一到 `td`。

---

## 3. 改动清单

### 前端

| 文件 | 改动 |
|---|---|
| `src/views/personnel_file/personnelFileDialog.vue` | 新增「关联账号」下拉（`form.userId`），提交时带上 `userId`；提示未绑定影响 |
| `src/components/word-editor-dialog/index.vue` | 外层加 `ElTabs`；把 `docBytes` 传给模板面板；新增 `templateId` / `bizType` 可选参数 |
| `src/views/personnel_file/components/doc-sign/DocTemplatePanel.vue` | 新增：解析、配置、保存、发布 |
| `src/views/personnel_file/components/doc-sign/DocPaper.vue` | 新增：HTML 渲染 + 页面尺寸 + 拖选 |
| `src/views/personnel_file/components/doc-sign/useDocSelection.ts` | 新增：选择逻辑 |
| `src/api/doc.ts` | 新增模板相关接口（parse/create/update/publish/download） |

### 后端

理论上**不需要改**：

- `parse`、模板 CRUD、发布、下载已具备；
- 人员档案 `userId` 绑定已支持唯一性校验。

可选增强：

- `POST /api/doc/templates/parse` 支持 `fileId` 入参，省去前端重复上传（当前用 Blob 再传一次也可）。

---

## 4. 分期与工期

| 阶段 | 内容 | 工期 |
|---|---|---|
| P0 | 「关联账号」下拉 + 提交 + 验证「我的签名」可用 | 0.5d |
| P1 | Word 编辑弹窗改 Tab，Tab2 空壳 | 0.5d |
| P2 | DocPaper 渲染 + 页面尺寸 + 拖选 | 1.5d |
| P3 | 配置面板 + 保存/发布 + 下载 docx | 1.5d |
| P4 | 记录签署页（下一步） | 2d |

---

## 5. 风险与注意

1. **账号唯一绑定**：一个账号只能绑一份人员档案，前端选择时要过滤已绑定账号或给出明确报错。
2. **解析与编辑器差异**：Tab2 用 HTML 渲染，和 DocxEditor 画布不完全一致；签署最终以 HTML 为准。
3. **模板源文件**：每次解析都会生成新 `fileId`，需在模板表里记录，避免误删附件。
4. **权限**：当前 `esign.allow-manage-others=true`，任何人都能维护他人签名；正式环境应关闭并加权限码。

---

## 6. 确认项

1. 「关联账号」下拉是否允许清空（解绑）？
2. 模板 Tab 保存后，是否需要把解析出的模板源文件回写成人员附件？
3. 确认把模板配置放在**这个 Word 编辑弹窗**里，而不是人员档案列表页的独立 Tab？
