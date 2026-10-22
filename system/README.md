# CCC 正式系统工程骨架

> 当前状态：第 6 步身份、组织与权限底座已完成非生产权限能力及 MySQL 持久化适配。可以构建、测试和验证服务端权限判断、数据库事务与审计落库，但尚未接入正式 SSO、文件服务或企业微信，也不具备生产准入条件。

## 技术基线

| 部分 | 当前实现 |
|---|---|
| 前端 | Vue 3、TypeScript、Vite |
| 后端 | Java 21、Spring Boot 3.5 |
| API | `/api/v1`，提供系统状态、当前身份、权限判断和业务编辑授权管理接口 |
| 部署 | 单镜像，同一服务提供前端静态资源和 API |
| 数据库 | MySQL，Spring JDBC、连接池和 Flyway 迁移 |
| 生产保护 | 默认拒绝未明确放行的请求；生产环境禁用测试身份和非生产权限适配器 |

## 本地要求

- JDK 21
- Maven 3.9 或更高版本
- Node.js 24
- npm 11
- MySQL 8.x，仅在验证数据库配置和迁移时需要
- Docker，仅在验证容器镜像时需要

## 后端

```bash
cd system/backend
mvn verify
mvn spring-boot:run
```

本地后端默认监听 `http://localhost:8080`。当前公开接口只有：

- `GET /health/live`
- `GET /health/ready`
- `GET /version`
- `GET /api/v1/system/status`

其他接口默认要求认证。正式 SSO 接入前不存在可绕过身份的业务接口。身份和权限测试账号只存在于自动化测试配置，不会随主程序配置启动。

## MySQL 与数据库迁移

生产配置组已设置为 `prod -> mysql`，因此启动 `prod` 时会同时激活 `mysql`，不会回退到内存仓储。也可以单独激活 `mysql`，用于脱敏集成环境验证。

以下变量必须由猪齿鱼或其他受控运行环境注入，不得写入仓库、镜像或构建日志：

| 环境变量 | 必填 | 说明 |
|---|---|---|
| `APP_DB_URL` | 是 | MySQL JDBC 地址，必须包含目标数据库名 |
| `APP_DB_USERNAME` | 是 | 仅具备本应用所需权限的数据库账号 |
| `APP_DB_PASSWORD` | 是 | 由部署平台密钥机制注入 |
| `APP_DB_POOL_MAX_SIZE` | 否 | 连接池最大连接数，默认 `10` |
| `APP_DB_POOL_MIN_IDLE` | 否 | 连接池最小空闲连接数，默认 `2` |
| `APP_DB_CONNECTION_TIMEOUT_MS` | 否 | 获取连接超时，默认 `10000` 毫秒 |
| `APP_DB_VALIDATION_TIMEOUT_MS` | 否 | 连接校验超时，默认 `5000` 毫秒 |

脱敏本地示例：

```bash
export APP_DB_URL='jdbc:mysql://127.0.0.1:3306/ccc_management?useUnicode=true&characterEncoding=UTF-8&connectionTimeZone=UTC'
export APP_DB_USERNAME='ccc_app'
export APP_DB_PASSWORD='由本地密钥工具注入'
cd system/backend
mvn spring-boot:run -Dspring-boot.run.profiles=mysql
```

应用启动时由 Flyway 自动执行版本化迁移，当前脚本为：

- `src/main/resources/db/migration/V1__create_identity_and_authorization_tables.sql`
- `src/main/resources/db/migration/V2__add_business_editor_revocation.sql`

V2 为授权增加撤回时间和撤回人工号，为业务编辑审批增加撤回原因和撤回依据。Flyway 会创建账号、授权、数据范围、显式拒绝动作、业务编辑审批和审计表，但不会自动创建真实账号或授予五名质量体系人员的权限。真实账号初始化必须由正式 SSO/IT 对接方案和数据迁移方案单独完成。

数据库时间按 UTC 写入：Java 层将 `Instant` 显式转换为 UTC 的 `LocalDateTime` 后写入 `DATETIME(6)`，读取时按 UTC 还原。部署时应保持应用、数据库和监控使用统一时间基准，并确认 MySQL 会话时区不影响迁移及运维脚本。

当前自动测试使用 H2 的 MySQL 兼容模式，只证明 JDBC 映射、约束和事务逻辑可运行，不能替代真实 MySQL 版本的迁移演练、账号授权验证、并发验证、备份恢复和回滚验证。

## 身份与权限

当前非生产适配器提供以下接口：

| 接口 | 用途 | 生产环境 |
|---|---|---|
| `GET /api/v1/me` | 返回认证后的工号、姓名、部门和有效角色 | 当前不注册；接入正式 SSO 后恢复 |
| `GET /api/v1/authorization/decisions` | 服务端权限判断探测，供自动化测试使用 | 不注册 |
| `POST /api/v1/admin/business-editor-appointments` | 系统管理员审核并添加业务编辑，写入角色、范围和有效期 | 不注册 |
| `GET /api/v1/admin/business-editor-appointments` | 系统管理员查询业务编辑授权及其当前状态 | 不注册 |
| `POST /api/v1/admin/business-editor-appointments/{appointmentId}/revoke` | 系统管理员按撤回原因和依据撤回业务编辑授权 | 不注册 |

测试身份通过 `X-Test-Employee-No` 请求头模拟，且仅在 `test` 配置显式启用测试适配器时有效。生产环境不注册配置账号仓储、当前身份服务、授权服务或其控制器，并拒绝启用测试身份或配置任何测试账号。

已实现的权限基线：

- 角色动作与数据范围同时满足才允许；多项范围必须全部满足，默认拒绝，显式拒绝优先。
- 全系统账号管理、业务编辑添加、查询、撤回和配置管理只接受 `ALL` 范围。
- 审计读取和范围内的角色授权按角色与数据范围判断，不再要求全系统范围。
- 业务编辑添加只允许产品类别或部门范围，审批人从当前登录身份取得。
- 添加成功后授权立即生效，并写入操作人、目标工号、范围、审批编号和有效期审计。
- 撤回成功后授权立即失效、版本号递增，并与审批撤回元数据及成功审计在同一事务内提交。
- 授权、审批撤回元数据或审计任一写入失败时整体回滚，不留下撤销到一半的权限状态。
- 重复撤回或不存在的授权分别返回稳定错误码，并保留历史审批记录，不物理删除授权。
- 权限拒绝和业务编辑添加失败均写入审计，记录操作人、动作、范围、结果和失败原因。
- 权限不足、授权不存在、重复撤回和成功撤回均写入对应动作审计。
- 质量体系五名高权限人员使用五个脱敏测试账号组合验证，不包含真实姓名或工号。

当前限制：

- MySQL 适配器的测试覆盖使用 H2 兼容模式；尚未在真实 MySQL 实例上完成迁移、并发和恢复验收。
- 正式 SSO 未接入前，生产环境虽然会初始化 MySQL 仓储，但不注册当前身份、授权判断和业务管理接口，无法完成真实登录与业务操作。
- 正式公司 SSO 尚未接入，生产环境目前没有可用的登录身份来源。
- 账号启停、授权到期后的批量清理和更完整的数据库内授权管理接口尚未实现。
- 提交人与审批人的对象级职责分离需在变更审批接口落地时执行，当前尚无业务审批接口。
- 企业微信通知、敏感导出申请审批和文件下载审计属于后续业务与集成模块，当前只完成权限动作定义。
- 五名高权限人员的真实工号、IT 与信息安全书面认可尚未进入代码或配置。

## 前端

```bash
cd system/frontend
npm ci
npm run test
npm run dev
```

开发服务器默认监听 `http://localhost:5173`，并将 API 请求代理到 `http://localhost:8080`。

## 构建与运行镜像

在仓库根目录执行：

```bash
docker build --tag ccc-management:local system
docker run --rm --publish 8080:8080 \
  --env APP_ENV=integration \
  --env APP_VERSION=local \
  ccc-management:local
```

镜像内前端和 API 同源。Worker 后续复用同一镜像，通过以下环境变量切换：

```text
SPRING_PROFILES_ACTIVE=worker
APP_RUNTIME_ROLE=worker
```

镜像本身不包含数据库凭据。需要启用 MySQL 时，由部署平台额外注入 `SPRING_PROFILES_ACTIVE=prod`（生产）或 `mysql`（脱敏集成验证）以及上表中的数据库变量。

## 自动检查

`.github/workflows/quality.yml` 在提交和拉取请求中执行：

1. 后端单元和接口测试。
2. 前端组件测试、类型检查和生产构建。
3. 前后端产物归档。
4. 单镜像构建验证。

流水线不包含生产部署动作。猪齿鱼项目空间、镜像仓库、环境变量、密钥挂载和回滚方式确认后，再通过独立受控流程接入发布。

## 当前门禁

以下条件未关闭前，本工程只能用于脱敏开发和集成验证：

- 公司 SSO 协议、属性字段、测试环境和退出规则。
- 猪齿鱼项目空间、运行时、镜像仓库和发布权限。
- MySQL 实际版本、账号权限、迁移演练、并发验证、高可用、备份恢复和回滚标准。
- 文件服务、病毒扫描、文档预览和备份方案。
- 企业微信应用凭据、通知模板和重试责任人。
- 五名高权限人员的 IT 与信息安全书面认可。
- 正式数据分级、日志保留期、RPO 和 RTO。
- 正式数据迁移、账号初始化和 OA 网页入口联调。
