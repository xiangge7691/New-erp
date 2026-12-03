# 电子签名模块 · 设计方案（V0.3）

| 项 | 内容 |
|---|---|
| 日期 | 2026-11-27 |
| 版本 | V0.3（本期只做「我的签名 + 通用签名接口」，密码二次确认开启） |
| 状态 | 设计评审稿（未开发） |
| 范围 | 本期：签名档案（我的签名）、通用签名/取图接口、密码二次确认、签名留痕；不含业务单据接入 |
| 关联文档 | `docs/pda-warehouse-scan-design.md`（§4.7 `sys_esign_record`、§9.3 电子签名） |
| 关联代码 | `user`、`personnel_file`、`release_review`、`acceptance_order`、`business_file`/`file_info` |

---

## 0. 结论：签名归「人员档案」，账号只是「操作凭证」

**一句话：签名跟人（`personnel_file`）绑定，不跟账号（`user`）绑定；但每条签名记录必须同时留 `user_id`，因为一次签名 = 一个自然人用一个登录账号完成的一次认证动作。**

| 维度 | 绑定对象 | 说明 |
|---|---|---|
| 签名资格、签名授权 | `personnel_file_id` | 谁有资格签、能签哪些单据和签名含义 |
| 签名样式（手写图/签章图） | `personnel_file_id` | 一个自然人的签名外观，换账号不变 |
| 签名事件归属 | `personnel_file_id` + 姓名/工号/岗位/部门快照 | 离职、调岗、改名后历史签名仍可追溯到人 |
| 登录与认证 | `user_id` | 谁在操作、密码/PIN 校验、登录审计 |
| 签名事件操作者 | `user_id` + 账号快照 | 区分「以谁的名义签」和「哪个账号按的」 |

> 结论不是二选一：**主体绑人，操作绑账号，双字段落库**。只绑 `user` 会因账号停用/改名/复用导致签名链断裂；只绑 `personnel_file` 又拿不到登录态，也无法和现有审计字段对接。

### 0.1 V0.3 收敛：签名只做图片接口

按最新口径，签名模块只做「服务端接口」，不做服务端签名 UI、不采集笔迹坐标、不生成签名图：

- **前端负责**：手写板/图片选择、裁剪压缩、签名回显、签名交互与校验提示。
- **后端负责**：签名图片的存取、签名主体绑定、签名留痕、密码校验。
- **传输格式**：签名一律以图片（PNG/JPEG）通过 `multipart/form-data` 提交，以二进制流返回；不使用 base64 塞 JSON、不存矢量数据。
- **图片落点**：物理文件进 `file_info`，业务只存 `file_id`；签名档案存「当前签名图」，签名事件存「签名时快照图」。
- **后期能力**：CA/时间戳通过 `EsignProvider` 扩展点接入（见 §12），PIN、授权矩阵、PDF 签章后置；字段与接口已预留，切换时不改业务协议。

### 0.2 本期范围（V0.3）

| 做 | 不做（下一期） |
|---|---|
| 「我的签名」：上传/更换/停用本人签名图、取本人签名图 | 放行审核、PDA 验收双签等业务接入 |
| 通用签名接口：提交签名图 + 业务标识 + 含义 + 登录密码，落签名记录 | 业务状态校验、业务表回写、签名后锁定 |
| 取签名图：档案图（本人/按人员）与签名快照图 | 撤销签名、hash 链验签、签名台账 |
| 密码二次确认（`require-password: true`） | CA/时间戳、PDF 签章、授权矩阵 |
| `provider_code=LOCAL` 的本地签名实现 | — |

> 本期接口路径、字段、返回结构按最终形态定义，下一期接业务只增加适配器与校验，不改协议。

---

## 1. 现状与差距

### 1.1 已有基础（已核实）

| 对象 | 现状 | 对签名的意义 |
|---|---|---|
| `user` | `user_id`、`user_account`（唯一）、`user_name`、`user_status`、软删除 | 登录主体、JWT 主体、`created_by`/`updated_by` 都存 `user_id` |
| `personnel_file` | `personnel_file_id`、`user_id`（`uk_user_id`，一人一账号）、`employee_no`（唯一）、`name`、`department_id`、`position_id`、`status`（0 离职/1 在职）、`id_card_no` | 自然人的权威档案，可先建档后开号，离职后档案仍在 |
| 放行 | `release_review.reviewer`（字符串姓名）、`review_time` | 姓名是自由文本，可被改写，不可归因 |
| 验收 | `acceptance_order.acceptor_name`/`reviewer_name` 文本 | 同上 |
| 文件 | `file_info` + `business_file` + `BizFileType` 注册表 | 签名图可直接复用文件模块存储与鉴权 |

### 1.2 关键差距

1. **没有签名主体**：现有字段只有姓名文本，没有可唯一识别、不可转让的签名人标识。
2. **没有认证**：签名不校验密码/PIN，无法证明是本人操作。
3. **没有防篡改**：签名后业务数据可被直接修改，事后无法发现。
4. **没有失效语义**：退回上一步、作废单据后签名仍然「有效」，审计上说不清。
5. **没有签名样式**：无法在单据/PDF 上呈现手写签名或签章。
6. **已有设计待升级**：PDA 设计中 `sys_esign_record.sign_user_id` 只绑账号，需要补充 `personnel_file_id` 作为主体。

---

## 2. 为什么绑人员而不是绑账号

### 2.1 三种方案对比

| 方案 | 优点 | 致命问题 |
|---|---|---|
| A. 只绑 `user` | 实现最省事，直接取登录态 | 账号可改名/停用/删除/复用；离职删号后签名链断；`root` 等非业务账号也能签；与人事档案脱节 |
| B. 只绑 `personnel_file` | 合规语义最纯 | 登录态只有 `user_id`，每次签名要反查；无账号人员无法在系统内签名；与现有审计字段割裂 |
| C. 双字段：主体 `personnel_file_id` + 操作者 `user_id`（推荐） | 合规、可追溯、兼容现有模块 | 多一列、多一次映射校验，成本可接受 |

### 2.2 推荐方案 C 的落地规则

1. **签名前置校验**：当前登录 `user_id` → `personnel_file`（`uk_user_id`）必须存在且 `status=1`，否则返回 403「未绑定人员档案，不能签名」。
2. **一人一账号**：沿用现有 `uk_user_id` 约束；未来若放开一人多账号，签名主体仍是 `personnel_file_id`，`user_id` 只作操作者。
3. **`root`/系统管理员默认无签名资格**：除非显式建人员档案并授权，符合「非授权人员不得签名」。
4. **账号换绑人员禁止**（或需管理员确认并留痕），签名历史因有快照不受影响。
5. **签名人 ≠ 操作者要能表达**：授权代签、共用 PDA 设备等场景，双字段才能区分「谁按的」和「以谁的名义」。
6. **资格与授权分离**：有人员档案只是「能签」，具体能签哪种单据、哪个签名含义，还要看 `sys_esign_grant`。

---

## 3. 数据模型

### 3.1 关系

```
personnel_file 1 ─── 1 sys_esign_profile        签名档案（签名图/签章图，PIN 字段预留）
personnel_file 1 ─── N sys_esign_grant          签名授权（业务类型 × 签名含义）
personnel_file 1 ─── N sys_esign_record         签名事件（主体）
user           1 ─── N sys_esign_record         签名事件（操作者）
biz 表         1 ─── N sys_esign_record         biz_type + biz_id
```

### 3.2 `sys_esign_profile` 签名档案

```sql
CREATE TABLE IF NOT EXISTS sys_esign_profile (
    id                  BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    personnel_file_id   BIGINT       NOT NULL COMMENT '人员档案ID（签名主体）',
    sign_type           VARCHAR(20)  NOT NULL DEFAULT 'HANDWRITTEN' COMMENT 'HANDWRITTEN/SEAL/BOTH',
    sign_image_file_id  BIGINT       NULL COMMENT '手写签名图（file_info.file_id）',
    seal_image_file_id  BIGINT       NULL COMMENT '签章图（file_info.file_id）',
    pin_hash            VARCHAR(255) NULL COMMENT '签名PIN（Argon2），为空则用登录密码',
    pin_updated_time    DATETIME     NULL COMMENT 'PIN 最近修改时间',
    pin_fail_count      INT          NOT NULL DEFAULT 0 COMMENT '连续失败次数',
    pin_locked_until    DATETIME     NULL COMMENT '锁定截止时间',
    status              TINYINT      NOT NULL DEFAULT 1 COMMENT '0停用/1启用',
    effective_date      DATE         NULL COMMENT '生效日期',
    expire_date         DATE         NULL COMMENT '失效日期',
    created_by          BIGINT       NULL,
    created_time        DATETIME     NULL,
    updated_by          BIGINT       NULL,
    updated_time        DATETIME     NULL,
    is_deleted          TINYINT      NOT NULL DEFAULT 0,
    version             INT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_esign_profile_personnel (personnel_file_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='电子签名档案（一人一条）';
```

- 签名图、签章图走 `file_info`；`sys_esign_profile` 注册为新的 `BizFileType`，槽位 `SIGNATURE_IMAGE`、`SEAL_IMAGE`，目录映射在 `init-data/file-types.yml` 增加 `ESIGN: 电子签名` 与 `PROFILE: 签名档案`。
- 一人一条（`uk`），换签名图是更新同一行，历史签名记录保存当时的 `sign_image_file_id` 快照，不随档案变化。
- `pin_*`、`seal_image_file_id` 为 V0.2 预留字段，本期不启用，不影响建表。

### 3.3 `sys_esign_grant` 签名授权

```sql
CREATE TABLE IF NOT EXISTS sys_esign_grant (
    id                 BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    personnel_file_id  BIGINT       NOT NULL COMMENT '人员档案ID',
    biz_type           VARCHAR(64)  NOT NULL COMMENT '业务类型，如 RELEASE_REVIEW/ACCEPTANCE_ORDER',
    sign_meaning       VARCHAR(32)  NOT NULL COMMENT '签名含义，如 编制/审核/批准/复核/放行/验收/见证',
    granted_by         BIGINT       NULL COMMENT '授权人（user_id）',
    granted_time       DATETIME     NULL COMMENT '授权时间',
    valid_from         DATETIME     NULL COMMENT '生效时间',
    valid_to           DATETIME     NULL COMMENT '失效时间',
    status             TINYINT      NOT NULL DEFAULT 1 COMMENT '0停用/1启用',
    remark             VARCHAR(500) NULL,
    created_by         BIGINT       NULL,
    created_time       DATETIME     NULL,
    updated_by         BIGINT       NULL,
    updated_time       DATETIME     NULL,
    is_deleted         TINYINT      NOT NULL DEFAULT 0,
    version            INT          NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uk_esign_grant (personnel_file_id, biz_type, sign_meaning),
    KEY idx_esign_grant_personnel (personnel_file_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='电子签名授权（人员 × 业务类型 × 含义）';
```

- 授权变更写 `sys_operation_log`；已有签名不因授权收回而失效，只影响后续签名。
- 唯一键与软删除冲突：授权行采用「物理删除 + 重建」或先 `SoftDeleteCleanHelper` 清理，遵循项目既有约定。

### 3.4 `sys_esign_record` 签名事件（追加型，不可改不可删）

保留 PDA 设计中的表名，做通用化升级：

```sql
CREATE TABLE IF NOT EXISTS sys_esign_record (
    id                  BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    sign_no             VARCHAR(50)  NOT NULL COMMENT '签名编号 ES-YYYYMMDD-NNNN',
    biz_type            VARCHAR(64)  NOT NULL COMMENT '业务类型',
    biz_id              BIGINT       NOT NULL COMMENT '业务主键',
    biz_no              VARCHAR(64)  NULL COMMENT '业务单号快照',
    biz_version         INT          NULL COMMENT '签名时业务乐观锁版本',
    sign_meaning        VARCHAR(32)  NOT NULL COMMENT '签名含义：编制/审核/批准/复核/放行/验收/见证',
    sign_scope          VARCHAR(16)  NOT NULL DEFAULT 'DOC' COMMENT '签署范围：DOC-整篇/BLOCK-区块',
    block_id            VARCHAR(64)  NULL COMMENT '文档区块ID（分块签署时）',
    block_title         VARCHAR(200) NULL COMMENT '区块标题快照（分块签署时）',
    personnel_file_id   BIGINT       NOT NULL COMMENT '签名主体（人员档案ID）',
    employee_no         VARCHAR(50)  NULL COMMENT '工号快照',
    signer_name         VARCHAR(50)  NOT NULL COMMENT '姓名快照',
    position_name       VARCHAR(100) NULL COMMENT '岗位快照',
    department_name     VARCHAR(100) NULL COMMENT '部门快照',
    user_id             BIGINT       NOT NULL COMMENT '操作账号（user_id）',
    user_account        VARCHAR(50)  NULL COMMENT '操作账号快照',
    auth_method         VARCHAR(20)  NOT NULL COMMENT 'PASSWORD/PIN/CA/FINGERPRINT',
    auth_result         VARCHAR(20)  NOT NULL DEFAULT 'SUCCESS' COMMENT 'SUCCESS/FAIL',
    provider_code       VARCHAR(20)  NOT NULL DEFAULT 'LOCAL' COMMENT '签名实现：LOCAL/CA_ESIGN/CA_CFCA',
    sign_status         VARCHAR(16)  NOT NULL DEFAULT 'SIGNED' COMMENT 'SIGNED/PENDING/FAILED',
    signature_value     MEDIUMTEXT   NULL COMMENT 'CA 数字签名值(Base64)，本地签名为空',
    cert_serial         VARCHAR(128) NULL COMMENT 'CA 证书序列号',
    cert_subject        VARCHAR(255) NULL COMMENT 'CA 证书主题(CN)',
    cert_issuer         VARCHAR(255) NULL COMMENT 'CA 证书签发者',
    tsa_time            DATETIME     NULL COMMENT '可信时间戳时间',
    sign_image_file_id  BIGINT       NULL COMMENT '签名图快照（file_info.file_id）',
    content_snapshot    MEDIUMTEXT   NULL COMMENT '签名时业务内容快照(规范化JSON)，CA 验签原文',
    content_hash        CHAR(64)     NOT NULL COMMENT '业务内容摘要 SHA-256',
    prev_hash           CHAR(64)     NULL COMMENT '同单据上一条 record_hash',
    record_hash         CHAR(64)     NOT NULL COMMENT '本条记录摘要 SHA-256',
    verify_result       VARCHAR(20)  NULL COMMENT 'VALID/INVALID/UNKNOWN',
    verify_time         DATETIME     NULL COMMENT '最近验签时间',
    event_type          VARCHAR(16)  NOT NULL DEFAULT 'SIGN' COMMENT 'SIGN/REVOKE',
    related_record_id   BIGINT       NULL COMMENT '撤销事件指向的原签名ID',
    revoke_reason       VARCHAR(500) NULL COMMENT '撤销原因',
    signed_at           DATETIME     NOT NULL COMMENT '签名时间（服务端时间）',
    client_ip           VARCHAR(64)  NULL,
    device_no           VARCHAR(64)  NULL COMMENT 'PDA 设备号',
    terminal_type       VARCHAR(16)  NULL COMMENT 'PC/PDA',
    created_time        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_esign_no (sign_no),
    KEY idx_esign_biz (biz_type, biz_id, sign_meaning),
    KEY idx_esign_personnel (personnel_file_id, signed_at),
    KEY idx_esign_user (user_id, signed_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='电子签名事件（追加型，禁止 UPDATE/DELETE）';
```

与 PDA 旧设计的差异：

| 旧设计 | 新设计 | 原因 |
|---|---|---|
| `sign_stage`（ACCEPT/REVIEW/WORK/CANCEL） | `sign_meaning`（语义化中文含义码） | 一套表服务验收、放行、批记录，stage 太窄 |
| `sign_user_id` | `personnel_file_id` + `user_id` | 主体归人，操作归账号 |
| 只有 `sign_user_name` | 姓名/工号/岗位/部门四快照 | 档案变更后仍可还原签名时身份 |
| `sign_hash` | `content_hash` + `prev_hash` + `record_hash` | 链式防篡改，可验签 |
| 无签名图 | `sign_image_file_id` 快照 | 签名可呈现、可归档 |

### 3.5 `sys_esign_auth_log` 认证尝试日志

```sql
CREATE TABLE IF NOT EXISTS sys_esign_auth_log (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    personnel_file_id  BIGINT       NULL COMMENT '签名主体',
    user_id            BIGINT       NOT NULL COMMENT '操作账号',
    biz_type           VARCHAR(64)  NULL,
    biz_id             BIGINT       NULL,
    sign_meaning       VARCHAR(32)  NULL,
    auth_method        VARCHAR(20)  NOT NULL,
    auth_result        VARCHAR(20)  NOT NULL COMMENT 'SUCCESS/FAIL',
    fail_reason        VARCHAR(200) NULL COMMENT '密码错误/PIN错误/已锁定/未授权',
    client_ip          VARCHAR(64)  NULL,
    device_no          VARCHAR(64)  NULL,
    created_time       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_esign_auth_user (user_id, created_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='电子签名认证尝试日志';
```

用于失败锁定与审计统计；也可复用 `sys_operation_log`，但独立表更便于按人统计失败次数。

### 3.6 业务表接入方式

不为每张业务表硬加签名列，统一按 `biz_type + biz_id` 反查。只对需要状态机的表补最小字段：

| 表 | 新增字段 | 用途 |
|---|---|---|
| `acceptance_order` | `sign_status`（未签/验收人已签/复核人已签/双签完成/已失效） | PDA 设计已预留，继续沿用 |
| `release_review` | `release_sign_id`、`sign_status` | 放行必须签名后才能改变放行结论 |
| `stock_in`/`stock_out`/`return_order` | `work_sign_id` | PDA 作业签名，PDA 设计已预留 |

---

## 4. 签名流程

```
用户点击「签名」
  → 前端展示：姓名·工号·岗位、签名含义声明、内容摘要（本期由调用方组装 contentSnapshot）
  → 用户手写签名（首次采集）或选择已存签名图 + 输入登录密码（必填）
  → POST /api/esign/sign（multipart，图片字段 file）
      1. 校验 JWT 登录态，取 user_id
      2. user → personnel_file（不存在/离职 → 403）
      3. 校验登录密码（失败计数、5 次锁定 30 分钟）
      4. 校验图片（类型/尺寸/大小）
      5. 计算 content_hash（本期基于 contentSnapshot；接业务后基于业务表白名单）
      6. 生成 sign_no、record_hash（本期 prev_hash 可空）
      7. 图片落 file_info，插入 sys_esign_record（追加）
  → 返回签名编号、签名时间、签名图 URL（/api/esign/records/{id}/image）
```

> 虚线以后的步骤为**下一期**：`eligibility` 校验、`sys_esign_grant` 授权、业务状态校验、业务表回写。

关键规则：

- **签名时间取服务端时间**，不接受前端传入。
- **内容摘要由服务端计算**：业务表字段白名单 + `biz_version` 规范化 JSON 后 SHA-256。
- **签名后锁定**：业务记录进入不可编辑状态；确需修改必须「撤销签名 → 业务回退 → 修改 → 重签」。
- **幂等**：`biz_type + biz_id + sign_meaning` 有效签名唯一，重复提交返回已有签名，不重复插入。

---

## 5. 防篡改与验签

### 5.1 摘要规则

```
content_hash = SHA-256( canonical_json(业务字段白名单) + "|" + biz_version )
record_hash  = SHA-256( prev_hash + sign_no + biz_type + biz_id + sign_meaning
                        + personnel_file_id + user_id + content_hash + signed_at )
prev_hash    = 同一 biz_type + biz_id 上一条记录的 record_hash（首条为 NULL）
```

- 按「业务单据」维度成链，不采用全局单链：避免并发写瓶颈，也便于按单据验签。
- 并发签名同一单据时，对业务行加 `SELECT ... FOR UPDATE`，保证 `prev_hash` 顺序。

### 5.2 验签接口

- `GET /api/esign/records/{id}/verify`：重算 `content_hash` 与 `record_hash`，返回 `VALID` / `TAMPERED` / `BIZ_CHANGED`（签名后业务内容被改）。
- 列表页支持「批量验签」，导出签名台账时附带验签结果。

### 5.3 数据库层约束

- 应用层只允许 `INSERT` 签名事件；禁止提供更新/删除接口。
- 生产库账号对 `sys_esign_record` 收回 `UPDATE`/`DELETE` 权限（部署脚本说明，不写进代码）。
- 若后续上 CA/时间戳，`record_hash` 可作为待签名原文，接入第三方签名服务。

---

## 6. 接口清单（图片接口版）

统一前缀 `/api/esign`，JSON 响应沿用 `ApiResponse`，分页沿用 `PageRequestDto`。**签名图相关端点直接收发二进制图片。**

### 6.1 图片规范

| 项 | 约定 |
|---|---|
| 格式 | PNG（优先，支持透明背景）或 JPEG；**不接受 SVG/WebP/GIF**（XSS 与兼容风险） |
| 尺寸 | 建议 600×240 px，上限 1000×400 px |
| 大小 | 单张 ≤ 200KB |
| 背景 | 透明或纯白，前端裁掉四周空白 |
| 校验 | 后端只校验 magic number、像素上限、字节上限；**不做裁剪、压缩、二值化** |
| 存储 | 物理文件进 `file_info`（目录 `电子签名/签名档案`），业务表只存 `file_id` |

### 6.2 接口

| # | 方法 | 路径 | 请求/响应 | 本期 | 说明 |
|---|---|---|---|---|---|
| 1 | POST | `/api/esign/profile/image` | `multipart/form-data`（字段 `file`）→ JSON | ✅ | 上传/更新**本人**签名图 |
| 2 | GET | `/api/esign/profile/image` | → `image/png` | ✅ | 获取**本人**签名图 |
| 3 | GET | `/api/esign/profile/image/{personnelFileId}` | → `image/png` | ✅ | 按人员取签名图（单据展示/管理端，需权限） |
| 4 | DELETE | `/api/esign/profile/image` | → JSON | ✅ | 停用/删除本人签名图 |
| 5 | GET | `/api/esign/eligibility` | `?bizType=&bizId=&meaning=` → JSON | — | 签名资格预检（接业务后启用） |
| 6 | POST | `/api/esign/sign` | `multipart/form-data` → JSON | ✅ | 通用签名接口（图片 + 含义 + 密码） |
| 7 | GET | `/api/esign/records` | `?bizType=&bizId=&signNo=` → JSON（含 `imageUrl`） | ✅ | 查签名记录 |
| 8 | GET | `/api/esign/records/{id}/image` | → `image/png` | ✅ | 取某条签名事件的**签名快照图** |
| 9 | POST | `/api/esign/records/{id}/revoke` | JSON | — | 撤销签名（写 REVOKE 事件） |
| 10 | GET | `/api/esign/records/{id}/verify` | → JSON | — | 验签 |

> 档案图（1/2）和签名快照图（8）要分开：档案图会随更新变化，快照图永久保留签名当时的样子。
>
> 接入 CA 后增加回调接口 `POST /api/esign/ca/callback`，签名接口返回 `signStatus=PENDING + redirectUrl`，详见 §12。

### 6.3 图片端点响应约定

```http
HTTP/1.1 200 OK
Content-Type: image/png
Content-Disposition: inline; filename="sign-1024.png"
Cache-Control: no-store, no-cache, must-revalidate
ETag: "sha256-<图片摘要>"
X-Content-Type-Options: nosniff
```

- 不用 302 跳转到文件服务，避免暴露存储路径。
- 没有签名图时返回 `404` + JSON 错误体（`code=SIGN_IMAGE_NOT_FOUND`），不要返回空白图。
- JSON 端点只返回 `imageUrl: "/api/esign/records/123/image"`，**不返回 base64**。

### 6.4 前端取图方式（关键）

JWT 在 `Authorization` 头里，`<img src>` 带不上请求头。两种方式：

1. **推荐：fetch + blob**
   ```js
   const res = await fetch('/api/esign/profile/image', {
     headers: { Authorization: `Bearer ${token}` }
   });
   const blob = await res.blob();
   imgEl.src = URL.createObjectURL(blob); // 组件卸载时 revokeObjectURL
   ```
2. 备选：后端签发 5 分钟短期图片 token（`?token=`），仅图片端点接受；token 不落库、不入日志。
   **不要**把 JWT 直接拼在 URL 上（会进访问日志/Referer/浏览器历史）。

### 6.5 提交签名

`POST /api/esign/sign`，`multipart/form-data`：

| 字段 | 必填 | 说明 |
|---|---|---|
| `meaning` | 是 | 签名含义：`CONFIRM`/`APPROVE`/`REVIEW`/`RELEASE`/`ACCEPT`/`WORK` |
| `bizType` | 否 | 业务类型；本期不接业务时传 `GENERIC` 或留空（默认 `GENERIC`） |
| `bizId` | 否 | 业务主键；本期默认 `0` |
| `contentSnapshot` | 条件必填 | 签名内容快照（JSON 字符串）；本期无业务适配器，**必须传**，服务端原样落库并计算 hash |
| `file` | 二选一 | 本次手写/选择的签名图片 |
| `useStored` | 二选一 | `true` 表示直接用本人已存签名图，后端复制档案图 `file_id` 作快照 |
| `password` | **是** | 登录密码二次确认（`esign.require-password: true`） |
| `requestId` | 否 | 幂等号，重复提交返回同一签名 |

```bash
curl -X POST http://localhost:8080/api/esign/sign \
  -H "Authorization: Bearer $TOKEN" \
  -F "meaning=CONFIRM" \
  -F 'contentSnapshot={"docType":"GENERIC","docNo":"TEST-001","summary":"..."}' \
  -F "password=******" \
  -F "file=@sign.png;type=image/png"
```

后端处理：登录态 → `user` 映射 `personnel_file`（在职）→ **校验登录密码**（失败计数、5 次锁定 30 分钟）→ 校验图片 → 计算 `content_hash` → 存图 `file_info` → 插 `sys_esign_record`（`provider_code=LOCAL`、`sign_status=SIGNED`）。

> 本期不校验业务状态、不回写业务表；接入业务后，`content_hash` 改由服务端按业务表白名单生成，流程再增加「业务状态允许签名 + 未重复签 + 回写 `sign_status`」三步。

成功返回：

```json
{
  "code": 200,
  "data": {
    "signNo": "ES-20261127-0001",
    "signerName": "张三",
    "employeeNo": "EMP001",
    "meaning": "CONFIRM",
    "signStatus": "SIGNED",
    "signedAt": "2026-11-27 10:20:31",
    "imageUrl": "/api/esign/records/123/image",
    "contentHash": "9f2c...e1"
  }
}
```

### 6.6 错误码

| HTTP | code | 场景 |
|---|---|---|
| 400 | `SIGN_IMAGE_INVALID` | 非 PNG/JPEG、超尺寸、超 200KB |
| 400 | `SIGN_CONTENT_REQUIRED` | 未接业务适配器时缺少 `contentSnapshot` |
| 400 | `SIGN_PASSWORD_REQUIRED` | `require-password=true` 但未传密码 |
| 401 | `SIGN_PASSWORD_INVALID` | 登录密码错误 |
| 403 | `SIGNER_NO_PERSONNEL` | 当前账号未绑定人员档案 |
| 403 | `SIGNER_INACTIVE` | 人员已离职/档案停用 |
| 403 | `SIGN_NOT_AUTHORIZED` | 无该业务/含义的签名授权（接业务后启用） |
| 409 | `SIGN_ALREADY_EXISTS` | 该单据该含义已有有效签名（接业务后启用） |
| 409 | `BIZ_STATUS_NOT_SIGNABLE` | 业务状态不允许签名（接业务后启用） |
| 423 | `SIGN_AUTH_LOCKED` | 密码连续错误被锁定 |

### 6.7 后端明确不做的事

- 不生成签名图、不做手写笔迹渲染、不存笔迹点序列。
- 不引图像处理库做裁剪/压缩/去背景（前端 Canvas 完成）。
- 本期不做撤销、hash 链验签、签名台账、授权矩阵、CA/时间戳、PDF 盖章（接口与字段预留）。

### 6.8 通用签名（无业务适配器）的约定

- `bizType=GENERIC`、`bizId=0`；`meaning` 由调用方按场景取枚举值。
- `contentSnapshot` 必须传：服务端原样存 `content_snapshot`，规范化为紧凑 JSON 后 SHA-256 得 `content_hash`；验签时用同一份快照重算。
- **幂等按 `requestId`**：通用签名没有「同一单据同一含义只签一次」的语义，不能按 `biz_type + biz_id + meaning` 判重；未传 `requestId` 时每次都是新签名。
- 下一期接业务：`biz_type` 换成真实类型，`content_snapshot` 由服务端从业务表按白名单生成（前端传了也以服务端为准），并启用 `biz_type + biz_id + meaning` 判重与业务回写。
- 「先通用、后适配」不改变前端调用路径，只改变字段语义与校验强度。

---

## 7. 权限设计

| 权限码 | 本期 | 说明 |
|---|---|---|
| `esign:profile:self` | ✅ | 维护本人签名档案（默认所有有人员档案的账号） |
| `esign:record:query` | ✅ | 查询本人的签名记录 |
| `esign:profile:manage` | — | 管理他人签名档案（重置、停用） |
| `esign:grant:manage` | — | 签名授权维护 |
| `esign:record:revoke` | — | 撤销签名 |
| `esign:record:export` | — | 导出签名台账/签名页 |

- 本期签名只校验：登录态 + 人员档案在职 + 登录密码，不校验业务权限与授权表。
- 接业务后改为**业务权限 + `sys_esign_grant` 双校验**，避免「有签名权限就能签所有单据」。
- PDA 端沿用 `warehouse:acceptance:sign:accept` / `sign:review`，在服务层再校验授权表。

---

## 8. 与现有模块的接入（后续期，本期不做）

> 本期只交付「我的签名 + 通用签名接口」，以下接入为下一期内容，接口字段已按此设计预留。

### 8.1 放行审核（首批）

- 放行结论从「待放行」改「已放行」前必须完成 `meaning=RELEASE` 签名。
- `release_review.reviewer`/`review_time` 保留为兼容显示，真实签名以 `sys_esign_record` 为准。
- 拒绝放行也建议签名（`meaning=REVIEW`），保证「谁拒绝了」可追溯。

### 8.2 PDA 验收双签

- 沿用 PDA 设计的 `ACCEPT`/`REVIEW` 两个含义，要求不同 `personnel_file_id`（同账号不同人也不允许）。
- 双签完成后才允许生成入库码/包码；退回上一步写 `REVOKE` 事件。
- 作业签名 `WORK` 与「整单确认」同事务写入。

### 8.3 文档签署

- 签名块作为文档内容中的**内联图片**（PNG）+ 姓名/时间文本；编辑器只需提供「光标处插入图片」能力（contenteditable 用 Range，OnlyOffice/Word 用插入图片接口）。
- 文档按章节拆成区块（`section[data-block-id]`），签署范围二选一：
  - `DOC`：整篇签署，签署后全文只读；
  - `BLOCK`：仅签署当前区块，签署后该区块只读，其余区块仍可编辑。
- 签名记录增加 `sign_scope`、`block_id`、`block_title`，摘要按范围计算：整篇签整篇文本，区块签该区块文本。
- 同一区块支持多个签名位（如审核 + 复核，即"区块双签"）：首签后该区块内容冻结，剩余签名位可继续补签；全部签满后区块标记 `n/n` 完成，签名记录按 `block_id` 归组。
- 验签按记录范围分别重算：区块签名不受其他区块修改影响，整篇签名任一字符变化即失败。
- 签署后锁定：整篇 → `contenteditable=false`；区块 → 仅该区块 `contenteditable=false`，剩余签名位仍可补签（锁定只防改内容，不防补签）。
- 文档保存时同步保存锁定状态与签名块，保证刷新后状态一致；解锁属于管理动作，正式环境需审批并留痕。

### 8.4 记录模板配置

- 模板配置解决「哪里填、哪里签、签几个、谁能签」，与签名服务解耦；签名服务只接收 `bizType/bizId/scope/blockId/meaning`。
- 配置内容：
  - 模板来源：直接拖入 `.docx`，浏览器内解析段落与表格（ZIP + `word/document.xml`），文件不上传；
  - 模板元数据：文件编码、名称、版本、生效日期；
  - 字段：选中「标签元素」再选「值元素」形成键值对（如 批号 → 对应的空单元格）；key 允许重复，提取时合并为数组；
  - 签名位：点击段落或表格单元格标记，角色（检查人/复核人）、签名含义；
  - **锁定项（自由配置）**：左键拖选一片（段落、单元格，表格内按矩形框选），组合成命名锁定区；可建多个、可改名、可删除；
  - 每个签名位可指定锁定目标——自动（最近表格）/ 仅签名元素 / 整篇文档 / 任意自定义锁定区；
  - **配置随 Word 保存**：角色、签名位、锁定项、字段写入 docx 的 `customXml/esignConfig.xml`，并记录 `document.xml` 摘要；再次拖入该文件时自动识别并恢复配置，正文被改过则提示重新确认；
- 运行：按模板生成记录实例，字段值与签名事件分开存储；模板发布新版本后，已签记录仍按旧版本验签。
- 演示页：[`docs/prototype/esign/template.html`](prototype/esign/template.html)（可切换整表/按工序粒度，预览实时变化，并可直接运行签署）。

### 8.5 文件模块

- `BizFileType` 新增 `ESIGN_PROFILE("ESIGN_PROFILE","sys_esign_profile","id","电子签名","电子签名/签名档案", kinds(SIGNATURE_IMAGE,1, SEAL_IMAGE,1))`。
- `init-data/file-types.yml` 增加父类型 `ESIGN: 电子签名`、子类型 `PROFILE: 签名档案`、`SEAL: 签章`。
- 签名图上传走现有 `/api/files/upload-business`，复用鉴权与目录规则。

---

## 9. 前端设计要点

> 可交互原型：[`docs/prototype/esign/index.html`](prototype/esign/index.html)（签名档案 + 通用签名，纯前端 localStorage 模拟）。
> 文档签署演示：[`docs/prototype/esign/document.html`](prototype/esign/document.html)（在线文档编辑器中按「整篇 / 当前区块」签署，签署后立即锁定对应内容，支持补签、解锁、打印、验签）。
> 记录模板配置演示：[`docs/prototype/esign/template.html`](prototype/esign/template.html)（拖入任意 .docx，本地解析后点击段落/单元格标记签名位与锁定范围，发布后直接签署）。

| 页面/组件 | 本期 | 内容 |
|---|---|---|
| 我的签名 | ✅ | 手写板采集或上传图片，前端裁剪压缩为透明 PNG（≤200KB），预览、启用/停用；不设 PIN |
| 签名弹窗（通用组件） | ✅ | 签名人信息、签名含义声明、手写/选择已存签名、**登录密码必填**、提交 |
| 业务详情签名区 | — | 用 fetch + blob 取签名图；展示姓名、工号、时间、含义、签名编号；已撤销显示删除线并附原因 |
| 签名台账 | — | 按人/单据/时间/含义筛选，批量验签，导出 PDF/Excel |
| 授权管理 | — | 人员 × 业务类型 × 含义矩阵，批量授权/收回，到期提醒 |

签名声明文案示例：

> 本人确认已阅读并核对上述记录内容，确认其真实、准确、完整。本人以电子签名方式签署，该签名与手写签名具有同等效力。

---

## 10. 分期与工作量

| 阶段 | 内容 | 预估 |
|---|---|---|
| **P0（本期）** | 建表 + 实体/Mapper + 「我的签名」接口 + 通用签名接口（图片、密码二次确认、contentSnapshot）+ 档案图/快照图取图 | 3~4 天 |
| P1 | 业务接入：放行审核、PDA 验收双签（业务状态校验、判重、回写） | 4~5 天 |
| P2 | 撤销、hash 链、验签、签名台账 | 4~5 天 |
| P3 | 授权矩阵、PDF 签名页、CA/时间戳 | 5~7 天 |
| 前端 | 本期：我的签名页 + 通用签名弹窗 | 3~4 天 |

---

## 11. 已确认与待确认

### 11.1 已确认（2026-11-27）

| 事项 | 结论 |
|---|---|
| 签名归属 | 主体 `personnel_file_id` + 操作者 `user_id`，双字段落库 |
| 传输形态 | 图片（PNG/JPEG）`multipart`，后端只提供接口，前端负责采集与压缩 |
| 本期范围 | 「我的签名 + 通用签名接口」；业务接入、撤销、验签、台账、CA 后置 |
| 密码二次确认 | 开启（`esign.require-password: true`） |
| 签名留痕 | 本期即写 `sys_esign_record`，含 `content_snapshot` 与 `content_hash` |
| CA | 本期不接，`EsignProvider` + `provider_code` 预留入口 |

### 11.2 待确认

1. **图片来源**：前端是「手写板现画」还是「上传已有签名图」，还是两者都要？（后端都支持，影响前端工作量）
2. **通用签名含义枚举**：本期先固定 `CONFIRM`/`APPROVE` 两个，还是让调用方自定义字符串？
3. **签名后修改策略**：接业务后一律锁定（撤销后重签），还是允许改非关键字段？
4. **历史数据**：`release_review.reviewer`、`acceptance_order.acceptor_name` 等旧文本是否需要补签/回填，还是只对新单据生效？

---

## 12. CA 接入预留（Provider 扩展点）

### 12.1 设计原则

- 业务侧只依赖 `EsignProvider` 接口，不感知是本地自编签名还是 CA 数字签名。
- 通过配置切换默认 provider；**历史记录按 `provider_code` 路由验签**，切换不回溯、不重签。
- 前端协议不变：仍提交图片 +（可选）密码；CA 场景返回 `PENDING + redirectUrl`，前端跳转第三方完成签署。

### 12.2 接口抽象

```java
public interface EsignProvider {
    /** 实现编码：LOCAL / CA_ESIGN / CA_CFCA */
    String code();

    /** 是否支持该认证方式 */
    boolean supports(String authMethod);

    /** 执行签名：本地直接完成，CA 可返回待跳转会话 */
    SignResult sign(SignContext context);

    /** 验签：本地重算 hash，CA 调第三方并校验本地 hash 链 */
    VerifyResult verify(EsignRecord record);
}
```

| 实现 | 行为 |
|---|---|
| `LocalEsignProvider` | 校验登录密码 → `signStatus=SIGNED`，`signatureValue` 为空，`tsaTime` 取服务端时间 |
| `CaEsignProvider`（后期） | 提交 `contentSnapshot + contentHash` 给第三方 → 回填 `signatureValue/certSerial/certSubject/tsaTime`；需跳转时返回 `PENDING + redirectUrl + providerSessionId` |

选择逻辑：`EsignProviderRouter` 按 `esign.provider` 取 Bean；写入记录时固化 `provider_code`，验签时按 `record.provider_code` 路由，避免切换后历史签名验不了。

### 12.3 配置

```yaml
esign:
  provider: LOCAL            # LOCAL / CA_ESIGN / CA_CFCA
  require-password: true     # 本地签名是否二次确认登录密码
  ca:
    enabled: false
    endpoint: https://ca.example.com
    app-id: ${ESIGN_CA_APP_ID:}
    app-secret: ${ESIGN_CA_APP_SECRET:}   # 只走环境变量，禁止入库/入代码
    callback-url: https://erp.example.com/api/esign/ca/callback
    verify-url: https://ca.example.com/verify
```

### 12.4 接口层预留

- `POST /api/esign/sign` 统一返回 `signStatus`：
  - 本地：`SIGNED`，附 `imageUrl`；
  - CA：`PENDING`，附 `redirectUrl`、`providerSessionId`。
- `POST /api/esign/ca/callback`：第三方回调，校验回调签名、幂等（按 `providerSessionId`），补写签名值与状态。
- `GET /api/esign/records/{id}/verify`：按 `provider_code` 路由；CA 记录同时校验第三方签名与本地 hash 链。

### 12.5 数据兼容

- 新增字段全部可空，本地记录只写 `provider_code=LOCAL`、`sign_status=SIGNED`，不影响现有查询。
- CA 异步场景先插 `PENDING` 占位记录（防并发重复签）；回调**只允许**更新 `signature_value`、`cert_*`、`tsa_time`、`sign_status`、`verify_*` 这组白名单字段，其余字段仍不可改（应用层白名单 SQL + 生产库权限双重约束）。
- 切换 CA 后旧 LOCAL 记录仍按 LOCAL 验签，不重签、不回填。

### 12.6 合规提示

- 自编模块满足 GMP 对电子签名的基本要求（账号 + 密码 + 姓名 + 时间 + 含义 + 审计追踪），但**不构成《电子签名法》意义上的「可靠电子签名」**；需要法律效力或对外出具时再接 CA。
- 接 CA 前需确认：厂商与证书类型（个人/机构）、时间戳服务、回调网络可达性、密钥托管方式。

---

## 13. 附：推荐命名

| 层 | 类名 |
|---|---|
| Entity | `EsignProfile`、`EsignGrant`、`EsignRecord`、`EsignAuthLog` |
| Mapper | `EsignProfileMapper`、`EsignGrantMapper`、`EsignRecordMapper`、`EsignAuthLogMapper` |
| Service | `EsignService`（签名/撤销/验签）、`EsignProfileService`、`EsignGrantService` |
| Provider | `EsignProvider`、`LocalEsignProvider`、`CaEsignProvider`、`EsignProviderRouter` |
| Controller | `EsignController`（业务侧）、`EsignAdminController`（档案/授权/台账） |
| 常量 | `EsignBizType`（业务注册表，仿 `BizFileType`）、`EsignMeaning`、`EsignAuthMethod` |
