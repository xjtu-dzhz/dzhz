# 部署网页端

网页端由 `:server` 提供：它托管 `:web` 的页面，并代替浏览器连接学校网站。校园账号的凭据只保存在运行 `:server` 的机器上。

## 运行

在仓库根目录执行：

```bash
./gradlew :web:wasmJsBrowserDistribution
./gradlew :server:run
```

打开启动信息中的地址（默认 `http://127.0.0.1:8123`），在「会话」中填入访问令牌，再登录校园账号。

供其他设备访问时使用 HTTPS：

```bash
./gradlew :server:run --args="--https --host 0.0.0.0 --port 8443"
```

| 参数 | 作用 |
|---|---|
| `--host`、`--port` | 监听地址与端口，默认 `127.0.0.1:8123`；`--port 0` 由系统分配 |
| `--dist` | 页面目录，默认 `web/build/dist/wasmJs/productionExecutable` |
| `--https` | 使用 HTTPS |
| `--cert`、`--cert-alias` | 证书库（PKCS12 或 JKS）与别名，默认 `<数据目录>/tls/serve.p12`、`serve`。省略 `--cert` 且文件不存在时自动生成自签证书 |
| `--developer-options` | 显示开发者选项 |

| 环境变量 | 作用 |
|---|---|
| `XJTU_TOOLBOX_TLS_PASSWORD` | 自备证书库的密码，**严禁**写在命令行中。自签证书的密码随机生成，保存在 `serve.p12.password`（`0600`） |
| `FEEDBACK_BASE_URL` | 反馈后端地址，默认 `https://api.dzhz.top/feedback`；设为空时关闭反馈 |
| `DZHZ_SERVE_ALLOW_PRIVATE_WEBDAV` | 设为 `1` 时允许 WebDAV 同步到内网地址，默认拒绝 |

证书缺失、密码错误、文件不是证书库，或只给 `--cert` 未给 `--https` 时，启动失败（退出码 2），不会改用明文。

## 安全

- 默认只监听本机，对外提供时须显式指定 `--host 0.0.0.0`。**拿到访问令牌的人可以使用你的校园账号**，包括预约和付款码，请勿将令牌贴入提交、截图或聊天。
- 对外提供时**必须**使用 `--https` 或自建反向代理。明文访问时，浏览器会禁用剪贴板等功能，令牌和校园数据也可能被截获。
- 自签证书首次访问时浏览器会警告，请确认地址无误后继续。

## 维护

- **更换访问令牌**：停止服务，只删除数据目录中的 `serve.properties`，再启动。从旧版升级的，先用新版启动一次再更换。
- **严禁删除 `serve_schedule.properties`。** 它保存自建日程的分区密钥，丢失后浏览器无法找回已归入账号的自建日程。
- **更换自签证书**：删除 `tls/serve.p12` 和 `tls/serve.p12.password` 后重启。
- **升级**：先保存未完成的编辑，升级后刷新所有已打开的标签页。旧标签页中的修改不会同步到新版。
- 不要同时在多个标签页编辑日程，后保存的会覆盖先保存的。

接口约定见 [api-contract.md](api-contract.md)。
