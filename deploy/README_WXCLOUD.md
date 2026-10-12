# 微信云托管部署说明

## 部署目标

- AppID：`wxe2662392b1565dab`
- 环境：`prod-d8goeghf8c5c0e40d`
- 服务：`springboot-mhgt`
- 容器端口：`80`
- 健康检查：`/api/health`
- MySQL 逻辑库：`shuyiji`

## 数据库是否需要手动创建

需要先在微信云托管控制台开通 MySQL。新版连接串启用了 `createDatabaseIfNotExist=true`，使用具有建库权限的 `root` 账号时会自动创建 `shuyiji`。

- 已存在 `shuyiji`：直接部署。
- 不存在 `shuyiji`：首次启动会自动创建；如果账号没有建库权限，再在数据库控制台执行一次 `deploy/create-database.sql`。
- 业务表无需手动创建或导入。服务首次成功启动后，Flyway 会自动执行 `src/main/resources/db/migration/V1__library.sql`。
- `container.config.json` 中也包含建库声明，但更新已有服务时不应依赖它自动修改数据库。

## 上传部署包

先在本机运行 `./package-source.ps1`，脚本会运行 Maven 测试并把构建好的 `shuyiji.jar` 放入部署包。上传 `shuyiji-springboot-cloud.zip`；压缩包根目录包含 `Dockerfile`、`shuyiji.jar` 和 `container.config.json`，构建目录选择压缩包根目录。云端 Docker 构建只复制 JAR，不再访问 Maven Central。

## 从 GitHub 代码仓库部署

代码仓库为独立的云托管后台项目，根目录直接包含 `Dockerfile` 和 `shuyiji.jar`。修改 Java 代码后先运行 `./prepare-repository.ps1`，脚本会执行测试与打包，并更新仓库根目录的 JAR；提交源码及 JAR 后再从仓库部署。Dockerfile 直接复制此 JAR，构建阶段不下载 Maven 依赖。

在现有 `springboot-mhgt` 服务中新建版本，代码来源选择 GitHub 代码仓库，授权访问该仓库，分支选择 `main`，目标目录选仓库根目录，Dockerfile 名称为 `Dockerfile`。保持服务端口 `80`、健康检查 `/api/health` 和现有数据库环境变量。部署成功后把新版本流量设置为 100%。首次连接私有仓库需要在云托管控制台授权 GitHub 仓库访问。

在服务设置中确认端口为 `80`，健康检查路径为 `/api/health`，并配置以下环境变量：

```text
SPRING_PROFILES_ACTIVE=cloud
PORT=80
DEV_AUTH=false
DEFAULT_ROLE=student
MYSQL_ADDRESS=云托管 MySQL 内网地址:3306
MYSQL_DATABASE=shuyiji
MYSQL_USERNAME=数据库账号
MYSQL_PASSWORD=数据库密码
WECHAT_APP_ID=wxe2662392b1565dab
WECHAT_APP_SECRET=可留空；仅自建服务器回退登录需要
ADMIN_OPENIDS=
TANSHU_API_KEY=
```

`MYSQL_ADDRESS`、`MYSQL_DATABASE` 和 `MYSQL_USERNAME` 已有项目默认值。`MYSQL_PASSWORD` 必须在云托管控制台填写，否则应用会在打开 80 端口前因数据库认证失败而退出。云托管小程序登录直接使用平台注入的 `X-WX-OPENID` 和 `X-WX-APPID`；`WECHAT_APP_SECRET` 仅用于自建服务器通过 code2Session 登录的回退路径。密码和 AppSecret 不要写入压缩包。

部署完成后访问 `/api/health`，应返回：

```json
{"ok":true,"service":"shuyiji-springboot"}
```

## 小程序连接方式

`miniprogram/config.js` 已切换为云托管：

```js
transport: 'cloud'
cloudEnv: 'prod-d8goeghf8c5c0e40d'
cloudService: 'springboot-mhgt'
```

API 请求通过 `wx.cloud.callContainer` 发出，不再访问 `www.lytsgl.com`。需在云托管服务设置中允许当前小程序调用该服务。数据库内封面也通过云调用读取并转为内嵌图片，不需要配置云托管公网域名为 downloadFile 合法域名；只有手工填写第三方 HTTPS 封面时才需要配置对应域名。
