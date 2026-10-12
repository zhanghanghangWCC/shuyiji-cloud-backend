# 书易记 · 微信云托管后台

基于 [WeixinCloud/wxcloudrun-springboot](https://github.com/WeixinCloud/wxcloudrun-springboot) 模板改造，保留 MIT LICENSE 和 README.upstream.md。来源提交：243cbea92339efb02822c3ab7d63a549b2dca6ae。使用 Spring Boot 3.5.16、Java 17+、MySQL、Flyway；Docker 使用 Java 21。

支持微信登录绑定、教师创建班级、学生凭邀请码加入班级、ISBN 查询/手工补录、按班级管理库存、教师办理借出及分次归还。教师身份由平台生成的 6 位申请码验证，既有 ADMIN_OPENIDS 白名单仍可使用。短事务使用数据库锁处理库存写入，适合班级图书管理；请求流水号避免重复记账。封面下载后保存到数据库 covers 表，避免容器重建丢失。

## 本地运行

安装 Java 17 或以上，在本目录运行：

```powershell
.\mvnw.cmd -B -ntp clean package
.\run-local.ps1
```

监听 http://127.0.0.1:8080，健康检查 /api/health；教师申请码由独立园所管理平台的“用户账号”页生成。local 模式使用 data/shuyiji.mv.db（H2），不会连接云 MySQL。演示登录 POST /api/auth/dev，JSON 为 {"account":"teacher"} 或 student/student2；初始班级邀请码 123456。

小程序本地联调：../miniprogram/config.js 中 transport 改为 http，apiBase 改为 http://127.0.0.1:8080，开发者工具本地调试关闭合法域名校验。真机 localhost 不指向电脑。原项目 npm start 的浏览器预览仍使用 Node/SQLite，数据与 Java 后台独立，不自动迁移。

## 发布到现有微信云托管服务

推荐从独立 GitHub 仓库部署。每次改动后台源码后运行 `./prepare-repository.ps1`，提交源码和根目录的 `shuyiji.jar`，再在微信云托管现有服务中选择 GitHub 仓库的 `main` 分支创建新版本。Dockerfile 只复制预构建 JAR，避免在线构建时 Maven Central 限流。详细设置见 `deploy/README_WXCLOUD.md`。

- AppID：wxe2662392b1565dab
- 环境：prod-d8goeghf8c5c0e40d
- 服务：springboot-mhgt
- 域名：https://springboot-mhgt-324726-9-1501844412.sh.run.tcloudbase.com
- MySQL 内网地址：10.32.107.200:3306；数据库名：shuyiji

1. 在云托管控制台开通 MySQL。连接串启用了 `createDatabaseIfNotExist=true`，root 账号首次启动时会自动创建 `shuyiji`；若使用无建库权限账号，则先执行一次 `deploy/create-database.sql`。应用启动时 Flyway 自动创建和升级业务表，不要手动导入 `V1__library.sql`。服务使用的数据库账号需有 `shuyiji` 库建表和读写权限。
2. 运行 `./package-source.ps1` 在本机测试、构建并生成部署压缩包。上传后，解压根目录包含 Dockerfile 和预构建的 shuyiji.jar，以根目录为构建目录；云端无需从 Maven Central 下载依赖。服务监听端口设置为 **80**，健康检查 /api/health。该端口与现有云托管服务的存活探针一致。旧 /api/count 已替换；已有服务设置不会因 container.config.json 自动更新。
3. 参照 deploy/cloud.env.example 配置环境变量：MYSQL_ADDRESS、MYSQL_DATABASE、MYSQL_USERNAME、MYSQL_PASSWORD、WECHAT_APP_ID、WECHAT_APP_SECRET、TANSHU_API_KEY。正式环境 SPRING_PROFILES_ACTIVE=cloud、DEV_AUTH=false、PORT=80。密码和密钥只在控制台配置。本机 .env 不包含在部署包或镜像中，云端需单独填写。
4. 开启服务对该小程序的云调用权限。小程序配置为 `transport: 'cloud'`，通过 `wx.cloud.callContainer` 调用环境 `prod-d8goeghf8c5c0e40d` 中的 `springboot-mhgt` 服务，不再依赖 `www.lytsgl.com` 的 request 合法域名。云托管登录优先使用平台注入并校验 AppID 的 `X-WX-OPENID`，不需要 AppSecret；AppSecret 只用于自建服务器 code2Session 回退。
5. `DEFAULT_ROLE` 默认为 `student`。平台管理员在园所管理平台“用户账号”页生成或刷新教师申请码。刷新后旧码失效；教师绑定微信后输入申请码。`ADMIN_OPENIDS` 可保留既有白名单。
6. 数据库内封面通过受登录保护的 `/api/covers/{filename}` 云调用转为内嵌图片，不依赖 downloadFile 合法域名。只有手工填写第三方 HTTPS 封面地址时，才需要把对应第三方域名加入 downloadFile 合法域名。
7. 发布后 /api/health 应返回 {"ok":true,"service":"shuyiji-springboot"}；/api/config 的 devAuth 必须为 false。真机验证微信登录、建班/选班、扫码入库、借出和归还后再发布小程序。

本机一般无法访问云内网。本地测试通过不代表云 MySQL 连通。当前交付为可构建源码和部署包，尚未在控制台发布，也未验证真实微信登录；需配置 AppSecret 后完成云端验收。

## 接口与验证

除健康检查、配置、登录和平台申请码接口外，/api/* 需要 Authorization: Bearer 登录令牌。平台接口使用 `X-Platform-Key` 请求头。入库、借还、建班、刷新邀请码需要 Idempotency-Key；重试同一操作沿用同一值。学生不能调用教师接口。ISBN 标识版本，归还时仍须选择对应借阅记录。

主要接口：POST /api/auth/wechat、GET /api/me、GET/POST /api/classes、POST /api/me/class、GET /api/books/lookup/{isbn}、POST /api/inventory、GET/POST /api/loans、POST /api/loans/{id}/return、GET /api/stats、GET /api/events。

运行 .\mvnw.cmd test 验证身份、权限、班级隔离、库存、分次归还、幂等、并发防超借和封面。测试使用 H2 MySQL 兼容模式，不替代真实 MySQL 验收。MySQL 备份包含 covers 表；不能使用旧 Node SQLite 备份脚本。
