# CCC 正式系统工程骨架

> 当前状态：第 5 步工程验证骨架。可以构建、测试和生成单镜像，但尚未接入真实 SSO、MySQL、文件服务或企业微信，也不具备生产准入条件。

## 技术基线

| 部分 | 当前实现 |
|---|---|
| 前端 | Vue 3、TypeScript、Vite |
| 后端 | Java 21、Spring Boot 3.5 |
| API | `/api/v1`，当前仅提供系统状态和健康检查 |
| 部署 | 单镜像，同一服务提供前端静态资源和 API |
| 生产保护 | 默认拒绝未明确放行的请求；生产环境禁止启用测试身份 |

## 本地要求

- JDK 21
- Maven 3.9 或更高版本
- Node.js 24
- npm 11
- Docker，仅在验证容器镜像时需要

## 后端

```bash
cd system/backend
mvn test
mvn spring-boot:run
```

本地后端默认监听 `http://localhost:8080`。当前公开接口只有：

- `GET /health/live`
- `GET /health/ready`
- `GET /version`
- `GET /api/v1/system/status`

其他接口默认要求认证。正式 SSO 接入前不存在可绕过身份的业务接口。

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
- MySQL 版本、账号权限、迁移流程和高可用标准。
- 文件服务、病毒扫描、文档预览和备份方案。
- 企业微信应用凭据、通知模板和重试责任人。
- 五名高权限人员的 IT 与信息安全书面认可。
- 正式数据分级、日志保留期、RPO 和 RTO。
