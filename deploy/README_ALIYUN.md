# 书易记：阿里云 Windows 部署

应用服务器：47.103.43.66；域名：www.lytsgl.com；HTTPS 入口：443；后台 HTTP 端口：80。
数据库服务器：47.103.146.200:3306；专用数据库：ly_tsgl。

部署包 `dist/shuyiji-aliyun-windows.zip` 包含 Java 可执行 JAR、启动和安装脚本、环境变量模板。本包不含密码或 API 密钥。

## 当前验证状态（2026-10-08）

- `ly_tsgl` 已建立；已由实际后台连接 MySQL 8.4.5，执行 Flyway V1 初始化。
- 使用本地临时端口连接远程数据库验证 `/api/health` 成功，`/api/config` 的 `devAuth` 为 false；临时进程已停止。
- 小程序已使用 `wx.request` 连接 `https://www.lytsgl.com`。
- 后台已部署至 `C:\ly-tsgl-backend`，独立 Java 21 运行时，启动任务 `LY-TSGL-Backend`，端口 80。
- 公网 IP 的 `/api/health` 和 `/api/config` 均返回 HTTP 200，后台已实际连接远程数据库。
- 已创建专用数据库用户 `ly_tsgl_app`，仅允许来源 `47.103.43.66`，权限仅限 `ly_tsgl`。随机密码只保存在服务器运行配置中，`.env` ACL 限制为 SYSTEM 和本机管理员。
- Nginx 1.30.5 已安装在 `C:\ly-tsgl-nginx`，独立开机启动任务 `LY-TSGL-Nginx`，443 反向代理到 `127.0.0.1:80`。证书和私钥仅 SYSTEM/Administrators 可读写。
- 已从公网通过域名验证 HTTPS 证书链（TLS 1.3），`/api/health`、`/api/config` 返回 200，未登录 `/api/me` 返回预期 401。早前 HTTP 入口曾返回阿里云备案拦截，本次 HTTPS 可用不代表备案状态已确认，请仍在阿里云核实备案/接入备案状态。
- 证书包含 `www.lytsgl.com` 和 `lytsgl.com`，到期时间为北京时间 2027-01-06 07:59:59；到期前需更新证书并重载 Nginx。
- `WECHAT_APP_SECRET` 已写入服务器受限访问的 `.env`；密钥不包含在源码或发布包中。真实微信登录仍需有效的客户端登录凭证及可用 HTTPS 域名，待真机验证。

## 安装

1. 在应用服务器安装 Java 17 或更高版本（推荐 Java 21）。
2. 将包解压到独立目录，例如 `C:\ly-tsgl-backend`；不要覆盖水表项目目录。当前服务器已经完成安装，更新时先备份和停止书易记任务，不要重新执行首次安装器。
3. 将 `aliyun.env.example` 复制为 `.env`，填写 MYSQL_PASSWORD、WECHAT_APP_SECRET、TANSHU_API_KEY。教师身份通过已核实的 ADMIN_OPENIDS 配置。不要把该文件提交仓库。
4. 管理员 PowerShell 在该目录执行：

```powershell
.\install-windows.ps1 -JavaPath 'C:\Program Files\Java\jdk-21\bin\java.exe'
```

JavaPath 必须替换为实际 Java 路径；当前已部署运行时为 `C:\ly-tsgl-backend\runtime\bin\java.exe`。安装器创建独立计划任务 `LY-TSGL-Backend`，设置开机启动和失败重启；若同名任务或 80 端口已有服务，会中止以避免覆盖。运行配置从同目录 `.env` 读取。运行日志在 `logs\backend.out.log` 和 `logs\backend.err.log`，部署记录为 `deployment.log`。云安全组还须允许所需 HTTP 流量。

5. 验证 `https://www.lytsgl.com/api/health` 返回 `ok: true`、`service: shuyiji-springboot`，以及 `/api/config` 返回 `devAuth: false`。域名根路径提供后台说明页；实际健康状态以 /api/health 为准。不存在的页面或静态资源返回 404。

## 微信正式接入

小程序 `miniprogram/config.js` 已配置 `apiBase: 'https://www.lytsgl.com'`、`transport: 'https'`，请求模块走普通 `wx.request` 分支。在微信公众平台「开发管理 → 开发设置 → 服务器域名」添加 request 合法域名 `https://www.lytsgl.com`，不附带 `/api` 或端口号；刷新开发者工具的域名配置后重新编译和预览。真机微信登录尚待用户扫码验收。

Nginx 配置源为 `deploy/nginx-https.conf`，安装脚本为 `deploy/install-https-windows.ps1`。现有服务器已安装，不重复执行首次安装器。证书文件位于 `C:\ly-tsgl-nginx\cert`，配置位于 `conf\nginx.conf`，日志位于 `logs`。替换证书后在 Nginx 目录运行 `nginx.exe -t`，成功后运行 `nginx.exe -s reload`。数据库及微信密钥仅保存在服务端 `.env`，不得放入小程序或部署包。

## 远程连接记录

water_BJ 的记录使用 `47.103.146.200:5985` 上的 WinRM Basic 和 445 上的 SMB；它是数据库服务器，不是本次应用服务器。

本次应用服务器 `47.103.43.66` 已成功使用用户名 `Administrator` 通过 SMB 管理共享上传，再用 `schtasks.exe /S` 注册和启动独立任务。WinRM 5985 未连接成功，DCOM 查询超时。不要把密码写入文档或发布脚本。不得直接套用水表项目部署目录、任务名称或替换其正在运行的服务。
