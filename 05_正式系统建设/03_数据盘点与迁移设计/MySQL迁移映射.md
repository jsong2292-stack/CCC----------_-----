# MySQL 迁移映射设计

> 版本：1.0
> 数据库：MySQL（公司已确认，版本和高可用参数待 IT 确认）
> 状态：逻辑模型草案，可进入第 4 步架构评审；P0 业务决策未完成前不执行正式迁移
> 输入基线：`data.json` SHA-256 `a99249e9ccd4945690072b4cfbc8f0268988f00b4a227e1fad45a98c0f12ccb2`

## 一、设计原则

1. **源数据可追溯**：目标表保留 `source_key`、`source_batch_id` 或 `source_row_no`，不把原型 ID 当内部主键。
2. **权限在服务端**：角色、数据范围、业务编辑授权、导出审批不保存在浏览器或单文件 JSON 中。
3. **业务主键与物理键分离**：证书用证书编号作为业务唯一键；文件原件用 SHA-256；数据库内部使用自增主键。
4. **不硬删除**：证书、文件、授权、审批和审计采用状态或失效时间，禁止用删除掩盖历史。
5. **统计可重算**：产品证书数、有效数和首页 KPI 从主记录和查验快照重算，不直接信任原型手填值。
6. **敏感内容最小化**：真实文件进入公司批准的文件服务，MySQL 只保存元数据、关联和审计摘要。
7. **分批次可回滚**：一次迁移有 `migration_batch`，失败只回退该批次，源文件保持只读。
8. **未确认不假设**：SSO 字段、MySQL 版本、存储、备份、保留期和密级参数仍由公司 IT/安全确认。

## 二、通用技术约定

| 项目 | 约定 |
|---|---|
| 引擎 | InnoDB |
| 字符集 | `utf8mb4`；排序规则由 IT 根据 MySQL 版本统一确定 |
| 主键 | `BIGINT UNSIGNED AUTO_INCREMENT` |
| 源键 | `VARCHAR(128)` 或业务字段，配合唯一索引 |
| 业务日期 | MySQL `DATE` |
| 系统时间 | `DATETIME(6)`，服务端统一保存 UTC；页面按 Asia/Shanghai 显示 |
| 布尔 | `TINYINT(1)`，仅允许 0/1；应用层读写布尔 |
| 金额/大小 | 字节数用 `BIGINT UNSIGNED`；KB 声明值用 `DECIMAL(18,3)` |
| 长文本 | `TEXT` 或 `LONGTEXT`，只用于目录正文、全文和审计差异 |
| JSON | 只用于原始扩展字段和审计前后值；权限、状态、证书号不得埋在 JSON 中 |
| 外键 | 生产表默认建立；迁移暂存表可先不建，入正式表前必须校验 |
| 删除 | 不物理删除业务记录；使用状态、失效时间或归档批次 |

SQL 中不锁定具体 MySQL 小版本；`JSON`、`CHECK`、窗口函数等能力是否使用，由第 4 步依据 IT 提供的版本确认。

## 三、目标表分组

### 3.1 身份、权限与数据范围

| 表 | 作用 | 关键字段/约束 |
|---|---|---|
| `app_user` | 正式用户 | `employee_no` 唯一；`sso_subject` 唯一；姓名、部门、状态；本人账号 |
| `department` | 组织 | `source_key`、上级部门、名称、状态 |
| `role` | 功能角色 | `code` 唯一，如 `SYSTEM_ADMIN`、`BUSINESS_EDITOR`、`REVIEW_PUBLISHER`、`AUDITOR`、`READER` |
| `permission` | 原子权限 | `code` 唯一，如 `certificate.update`、`file.download`、`export.approve` |
| `role_permission` | 角色权限 | `(role_id, permission_id)` 唯一 |
| `user_role` | 用户角色 | 含 `valid_from`、`valid_to`、`granted_by`、`status` |
| `data_scope` | 数据范围 | `scope_type`：部门、产品类别、项目、具名集合 |
| `data_scope_rule` | 范围规则 | 产品类别 ID、部门 ID、项目 ID或具名记录集合 |
| `user_data_scope` | 用户范围授权 | 含用途、授权人、有效期和状态 |
| `business_editor_grant` | “添加业务编辑”审批 | 申请人、被授权工号、范围、用途、有效期、审核人、状态 |

正式系统不设置共享管理员账号。黄工、徐工、张工、邓工、梁工在上线前由 IT/信息安全确认后，分别绑定本人工号并授予已确认的高权限组合。

### 3.2 产品与责任

| 表 | 作用 | 关键约束 |
|---|---|---|
| `product_category` | 8 个产品类别 | `source_key` 唯一；`name` 唯一；`status`；`sort_order` |
| `data_responsibility_label` | “产品类别 + 负责人”标签 | `product_category_id + label` 唯一 |
| `data_responsibility_assignment` | 标签绑定正式用户 | 同一标签同一时间仅一个有效责任人，除非业务明确允许共同负责 |
| `dataset_release` | 每次正式数据发布/导入批次 | 版本、数据日期、创建人、状态、源哈希 |

`model_count`、`cert_count_declared`、`standard_count` 可以保留在 `product_category`，但标记为“原型声明值”；正式展示优先使用实时聚合或已发布统计快照。

### 3.3 证书与查验

| 表 | 作用 | 关键约束 |
|---|---|---|
| `certificate` | 证书主记录 | `certificate_no` 唯一；日期、产品、生产企业、机构、状态、来源批次 |
| `certificate_source_member` | 证书属于哪些来源台账 | `(certificate_id, source_batch_id)` 唯一 |
| `certificate_validation_report` | 一次线上查验快照 | 机构、站点、查验日期、总数、有效数、无效数、结论 |
| `certificate_validation_item` | 报告中的逐证书结果 | `(report_id, certificate_id)` 唯一；保留原始 `result` 文本 |

`certificate.certificate_no` 入库前统一为去空白、去连字符、转大写后的值；原始证书号另存 `certificate_no_raw`，用于追溯。

证书“未过期”不等于“有效”。正式状态至少包括 `ACTIVE`、`EXPIRED`、`SUSPENDED`、`REVOKED`、`UNKNOWN`，只有已确认的外部查验或人工审核才能改变状态。

现有 49 条总台账先进入迁移批次 A；7 条补充证书在 DQ-01 决定前进入独立批次 B，不能自动合并。

### 3.4 文件与业务引用

| 表 | 作用 | 关键约束 |
|---|---|---|
| `file_object` | 去重后的物理原件 | `sha256` 唯一；存储键、MIME、字节数、扫描状态、加密状态 |
| `logical_file` | 用户看到的文件登记 | `source_key` 唯一；名称、文档号、日期、原始上传人文本 |
| `file_version` | 逻辑文件版本 | `(logical_file_id, version_no)` 唯一；指向 `file_object` |
| `file_tag` | 标签字典 | `tag_code`、`display_name` 唯一 |
| `logical_file_tag` | 文件标签关联 | `(logical_file_id, tag_id)` 唯一 |
| `legacy_folder` | 原型历史目录 | `source_key` 唯一 |
| `logical_file_folder` | 文件所属及别名目录 | `(logical_file_id, folder_id, relation_type)` 唯一 |
| `file_business_link` | 文件到产品/证书/标准/进度等业务对象 | 对象类型、对象 ID、引用类型；同引用唯一 |

`file_business_link` 不做数据库多态外键，应用层必须用白名单校验 `entity_type`，并对每类目标提供完整性扫描。高敏感业务也可改为产品、证书等显式连接表。

`tooLarge=true` 且无 payload 的 22 条记录转为 `logical_file.availability_status='METADATA_ONLY'`，不创建 `file_object`，不生成空版本。

### 3.5 目录与业务内容

| 表 | 作用 | 关键约束 |
|---|---|---|
| `catalog_category` | CCC 目录分类 | `code` 唯一；名称、声明数量、排序 |
| `catalog_item` | 90 条目录正文 | `catalog_category_id + page_no + item_no` 唯一 |
| `faq_entry` | FAQ | `source_key`；问题、答案、发布状态、版本 |
| `certification_flow_step` | 认证流程 | 稳定步骤 ID 和排序 |
| `certification_progress` | 认证申请进度 | 申请编号唯一；产品类别、部门、申请人、阶段、进度、ETA |
| `progress_attachment` | 进度附件引用 | 通过 `file_business_link` 或显式连接表关联 |
| `regulatory_info` | 监管目录变化和通知公告 | `content_type + source + published_date + title` 建业务唯一性候选 |
| `document_page_text` | PDF 全文页 | `file_version_id + page_no` 唯一 |
| `search_stat_daily` | 正式搜索统计 | 日期、对象、用户/匿名标识、次数；上线后产生 |
| `legacy_search_count` | 原型历史搜索次数 | 仅当 DQ-06 确认迁移时启用 |
| `legacy_update_notice` | 原型更新记录 | 仅作为历史通知，不进入不可篡改审计 |

### 3.6 审批、通知、审计和迁移

| 表 | 作用 | 关键约束 |
|---|---|---|
| `export_request` | 敏感导出申请 | 申请人、范围、目的、接收对象、期望时间、状态、过期时间 |
| `export_request_item` | 申请包含的字段/文件范围 | 受控对象类型和标识，保存范围快照 |
| `approval_record` | 审批动作 | 申请 ID、审批人、动作、意见、时间；不可覆盖历史 |
| `notification_outbox` | 企业微信等异步通知 | 事件、接收对象、模板、状态、重试次数、幂等键 |
| `audit_event` | 追加式审计 | 工号、动作、对象、结果、时间、请求 ID、前后值摘要 |
| `migration_batch` | 迁移批次 | 输入哈希、脚本版本、环境、状态、开始/结束时间 |
| `migration_item_result` | 迁移逐项结果 | 源对象类型/ID、目标 ID、结果、错误码、错误摘要 |

审计表禁止应用账号执行 `UPDATE`、`DELETE`。生产权限和归档策略由 IT/审计确认。

## 四、关键表字段

### 4.1 `product_category`

| 字段 | 类型 | 非空 | 说明 |
|---|---|---:|---|
| `id` | BIGINT UNSIGNED | 是 | 主键 |
| `source_key` | VARCHAR(128) | 是 | 原型 `id`，唯一 |
| `name` | VARCHAR(100) | 是 | 正式类别名称，唯一 |
| `description` | TEXT | 否 | 原型 `desc` |
| `model_count_declared` | INT UNSIGNED | 否 | 原型声明值 |
| `cert_count_declared` | INT UNSIGNED | 否 | 原型声明值 |
| `standard_count_declared` | INT UNSIGNED | 否 | 原型声明值 |
| `icon_file_id` | BIGINT UNSIGNED | 否 | 图片资源引用 |
| `sort_order` | INT | 是 | 正式排序 |
| `status` | VARCHAR(32) | 是 | `ACTIVE/INACTIVE` |
| `created_at`, `updated_at` | DATETIME(6) | 是 | 系统时间 |

### 4.2 `certificate`

| 字段 | 类型 | 非空 | 说明 |
|---|---|---:|---|
| `id` | BIGINT UNSIGNED | 是 | 主键 |
| `certificate_no` | VARCHAR(64) ASCII | 是 | 规范化证书号，唯一 |
| `certificate_no_raw` | VARCHAR(128) | 否 | 原始文本 |
| `product_category_id` | BIGINT UNSIGNED | 否 | 确认后的类别；无法映射时为空并进异常表 |
| `product_name_raw` | VARCHAR(255) | 是 | 台账原始产品名称 |
| `producer_name` | VARCHAR(255) | 否 | 委托人/生产者 |
| `manufacturer_name` | VARCHAR(255) | 否 | 生产厂/生产企业 |
| `supplier_name` | VARCHAR(255) | 否 | 补充台账可能提供 |
| `issuer_name` | VARCHAR(255) | 否 | 发证机构 |
| `issue_date` | DATE | 否 | 发证日期 |
| `expiry_date` | DATE | 否 | 有效期 |
| `status` | VARCHAR(32) | 是 | `ACTIVE/EXPIRED/SUSPENDED/REVOKED/UNKNOWN` |
| `status_source` | VARCHAR(64) | 否 | 人工、在线查验或台账 |
| `status_checked_at` | DATETIME(6) | 否 | 状态依据时间 |
| `source_row_no` | INT UNSIGNED | 否 | 源表行号 |
| `source_row_hash` | CHAR(64) ASCII | 否 | 原始行规范化摘要 |
| `source_batch_id` | BIGINT UNSIGNED | 是 | 迁移/发布批次 |
| `created_at`, `updated_at` | DATETIME(6) | 是 | 系统时间 |

约束：`certificate_no` 唯一；`expiry_date >= issue_date` 由应用校验；无法确定的状态只能为 `UNKNOWN`，不能默认为 `ACTIVE`。

### 4.3 `logical_file`

| 字段 | 类型 | 非空 | 说明 |
|---|---|---:|---|
| `id` | BIGINT UNSIGNED | 是 | 主键 |
| `source_key` | VARCHAR(128) | 是 | 原型文件 ID，唯一 |
| `title` | VARCHAR(500) | 是 | 展示名称 |
| `document_no` | VARCHAR(160) | 否 | 原型 `no`；“—”导入时转为空 |
| `certificate_no_raw` | VARCHAR(128) | 否 | 原型 `certNo` |
| `declared_extension` | VARCHAR(32) | 否 | 原型扩展名 |
| `declared_size_kb` | DECIMAL(18,3) | 否 | 原型声明大小 |
| `business_date` | DATE | 否 | 原型日期 |
| `uploader_text` | VARCHAR(255) | 否 | 历史上传人文本 |
| `uploader_user_id` | BIGINT UNSIGNED | 否 | 能匹配工号时关联 |
| `category_text` | VARCHAR(160) | 否 | 原型产品类别文本 |
| `legacy_sub_path` | TEXT | 否 | 原型 `sub` 原文 |
| `is_pinned` | TINYINT(1) | 是 | 默认 0 |
| `availability_status` | VARCHAR(32) | 是 | `AVAILABLE/QUARANTINED/METADATA_ONLY` |
| `current_version_id` | BIGINT UNSIGNED | 否 | 当前版本 |
| `status` | VARCHAR(32) | 是 | `ACTIVE/ARCHIVED` |
| `created_at`, `updated_at` | DATETIME(6) | 是 | 系统时间 |

### 4.4 `file_object`

| 字段 | 类型 | 非空 | 说明 |
|---|---|---:|---|
| `id` | BIGINT UNSIGNED | 是 | 主键 |
| `sha256` | CHAR(64) ASCII | 是 | 唯一 |
| `storage_backend` | VARCHAR(64) | 是 | 获批存储类型 |
| `storage_key` | VARCHAR(512) | 是 | 不含真实文件名的对象键 |
| `byte_size` | BIGINT UNSIGNED | 是 | 实际字节数 |
| `declared_mime` | VARCHAR(255) | 否 | Data URL 或上传声明 |
| `detected_mime` | VARCHAR(255) | 否 | 服务端探测，不信任扩展名 |
| `extension` | VARCHAR(32) | 否 | 规范化扩展名 |
| `scan_status` | VARCHAR(32) | 是 | `PENDING/CLEAN/INFECTED/ERROR/NOT_CONFIGURED` |
| `encryption_status` | VARCHAR(32) | 是 | 由存储/KMS 方案决定 |
| `created_at` | DATETIME(6) | 是 | 入库时间 |

`storage_key` 不建议包含证书号、供应商名或原文件名，避免通过存储路径泄露业务信息。

### 4.5 `business_editor_grant`

| 字段 | 类型 | 说明 |
|---|---|---|
| `id` | BIGINT UNSIGNED | 主键 |
| `applicant_user_id` | BIGINT UNSIGNED | 发起申请的人 |
| `grantee_user_id` | BIGINT UNSIGNED | 被增加的业务编辑 |
| `scope_snapshot` | JSON | 提交时的产品、部门、项目或记录集合 |
| `purpose` | VARCHAR(1000) | 业务用途 |
| `valid_from`, `valid_to` | DATETIME(6) | 有效期 |
| `approver_user_id` | BIGINT UNSIGNED | 系统管理员 |
| `approved_at` | DATETIME(6) | 审核时间 |
| `status` | VARCHAR(32) | `DRAFT/PENDING/APPROVED/REJECTED/REVOKED/EXPIRED` |

审批通过后才能创建 `user_role` 和 `user_data_scope`；三者必须同一事务产生并写审计。

### 4.6 `export_request`

至少包含：

- 申请人、申请时间、用途、接收对象、期望完成时间。
- 数据范围快照、字段清单、文件清单、风险确认。
- 审批人、审批时间、审批意见、批准范围、有效期。
- 导出执行人、执行时间、生成文件哈希、一次性下载状态和过期时间。
- 企业微信通知结果和重试次数。

导出执行前重新计算申请人当前权限与批准范围的交集；超过申请有效期或权限已撤销时拒绝。

## 五、源字段到目标表映射

| 源路径 | 目标表/字段 | 迁移规则 |
|---|---|---|
| `baseId`, `version`, `updatedAt`, `dataUpdatedAt` | `dataset_release` | 形成发布版本；不覆盖历史版本 |
| `products[].id` | `product_category.source_key` | 必填、唯一 |
| `products[].name` | `product_category.name` | 去空白、建立唯一名称 |
| `products[].desc` | `product_category.description` | 原文保留 |
| `products[].modelCount` | `model_count_declared` | 数字，不直接当实时统计 |
| `products[].certCount` | `cert_count_declared` | 与主记录聚合分开 |
| `products[].stdCount` | `standard_count_declared` | 数字 |
| `products[].iconKey` | `icon_file_id` | 通过资源键映射 |
| `certTotalRows[0]` | `dataset_release`/批次备注 | 标题不作为业务行 |
| `certTotalRows[1]` | 字段映射模板 | 建立列序映射 |
| `certTotalRows[2:]` | `certificate` | 49 行逐行导入批次 A |
| `certLedger.items[]` | `certificate` + `certificate_source_member` | 15 行先核对；其中 7 行进入独立决策批次 |
| `certLedger.reports[]` | `certificate_validation_report` | 3 份报告 |
| `certLedger.reports[].items[]` | `certificate_validation_item` | 37 条明细；引用对应证书 |
| `files[].id` | `logical_file.source_key` | 必填、唯一 |
| `files[].name` | `logical_file.title` | 原文保留 |
| `files[].no` | `logical_file.document_no` | “—”转空 |
| `files[].certNo` | `logical_file.certificate_no_raw` | 保留原文 |
| `files[].date` | `logical_file.business_date` | 转 DATE |
| `files[].uploader` | `uploader_text` | 不能伪造工号 |
| `files[].category` | `category_text` | 辅助映射产品 |
| `files[].folder` | `logical_file_folder` 或产品链接 | 按 ID 前缀和主数据校验 |
| `files[].folderAlias[]` | `logical_file_folder` | `relation_type=ALIAS` |
| `files[].sub` | `legacy_sub_path` | 原文，不直接作权限 |
| `files[].tags[]` | `file_tag` + `logical_file_tag` | 去重，保留首次顺序 |
| `files[].pinned` | `logical_file.is_pinned` | 布尔 |
| `files[].tooLarge` | `availability_status` | true 且无原件时为 `METADATA_ONLY` |
| `files[].data` | 文件服务 + `file_object` | 解码后上传；数据库只存哈希和元数据 |
| `folders[]` | `legacy_folder` | 4 条历史目录 |
| `catalogCats[]` | `catalog_category` | 17 条，建立稳定类别 ID |
| `catalog[]` | `catalog_item` | 90 条，映射 `c=-1` 为说明页 |
| `faqItems[]` | `faq_entry` | 7 条 |
| `flowSteps[]` | `certification_flow_step` | 6 条 |
| `newProgress[]` | `certification_progress` | 2 条；拆解部门文本后再绑用户 |
| `progress[]` | `certification_progress` | 2 条摘要；与申请编码的关联待确认 |
| `cncaCatalogChanges[]` | `regulatory_info` | `content_type=CATALOG_CHANGE` |
| `cncaNotifs[]` | `regulatory_info` | `content_type=NOTIFICATION` |
| `docText` | `document_page_text` | 11 个文件、267 页 |
| `searchCounts` | `legacy_search_count` | 仅 DQ-06 同意时迁移 |
| `updateLog[]` | `legacy_update_notice` | 不作为正式审计 |
| `certStats` | `dataset_release` 统计快照 | 旧统计仅归档，不覆盖主记录 |
| `kpi`, `certCheck`, `expiringCerts` | 运行时聚合或快照 | 正式页面从主表重算；差异作为验收项 |
| `icons`, `products[].img` | 文件服务 + 资源引用 | 8 张 PNG，不进 MySQL BLOB |
| `hotSearchSeed` | 配置项 | 只迁移明确批准的搜索词 |

## 六、迁移顺序

1. 创建迁移批次，登记输入 SHA-256、脚本版本和目标环境。
2. 导入产品类别、历史目录、标签字典和机构/部门等基础数据。
3. 导入 49 条总台账证书，生成证书主键和来源行证据。
4. 根据 DQ-01 决策处理 7 条补充证书；未决策时停在暂存表或独立批次。
5. 导入 3 份查验报告和 37 条报告明细，建立快照。
6. 解码 74 个内嵌原件，计算哈希并上传公司批准的文件服务。
7. 创建 96 条逻辑文件；74 条关联文件版本，22 条标记仅元数据。
8. 建立文件标签、产品/证书/标准/进度业务引用和共享引用。
9. 导入目录、FAQ、流程、进度、监管信息、全文页。
10. 根据 DQ-06 决定是否导入历史搜索次数和更新记录。
11. 初始化 8 个责任标签；正式人员绑定待工号确认。
12. 执行全量对账、抽样核验和业务签字，再切换读取新库。

## 七、必须成立的完整性规则

1. 产品类别 8 条，`source_key` 和规范化名称均唯一。
2. 证书主表批次 A 为 49 个唯一证书号；若 DQ-01 选 A，则合计 56 条。
3. 任一证书状态为有效时必须有状态依据和时间；日期未过期不能自动推断为有效。
4. 96 条逻辑文件全部存在，74 条可下载登记均有有效 `file_version`，22 条仅元数据不得有版本。
5. 74 条内嵌登记对应 70 个唯一 `file_object.sha256`；业务引用数量仍为 74 条。
6. 文件实际字节数和 SHA-256 与盘点证据一致。
7. 全文页每个 `(file_version_id, page_no)` 唯一，且文件引用存在。
8. 权限、导出审批、下载和变更均写审计；普通业务账号无修改审计表权限。
9. 所有 P0 决策有书面证据，并在 `migration_item_result` 中可查。

## 八、待第 4 步确认的数据库参数

- MySQL 具体版本、排序规则、字符集校验和 SQL 模式。
- 猪齿鱼项目空间、环境隔离、连接池和数据库账号权限。
- 高可用、只读副本、备份、恢复和容量指标。
- 文件服务/对象存储类型及是否支持版本、对象锁、加密和病毒扫描。
- 审计保留期、导出文件保留期和附件归档策略。
- 敏感字段是否要求列级加密、脱敏视图或独立密钥。

这些问题未确认时，可以继续开发可替换的数据访问层和迁移契约，但不能宣称生产架构已定稿。
