# CrossDesk 定制版文档导航

[返回仓库首页](../README.md) · [隐私说明](../PRIVACY.md)

本目录面向当前定制仓库（**Windows x64 被控端 + Android arm64 控制端，默认仅 IP 直连**），仅保留与本仓库实际功能、配置和构建流一致的文档。

---

## 快速导航

| 我想做什么 | 对应文档 |
| --- | --- |
| 了解定制改动与快速上手 | [项目首页](../README.md) |
| 安装 Windows 被控端、配置无人值守与开机自启 | [使用指南 · Windows 被控端](USER_GUIDE.md#windows-被控端) |
| 使用 Android 手机直连、锁屏解锁、熄屏与触控操作 | [使用指南 · Android 控制端](USER_GUIDE.md#android-控制端) |
| 了解隐私物理熄屏、断开自动锁屏、空格密码与各项开关 | [使用指南 · 定制特性与开关](USER_GUIDE.md#定制特性与开关说明) |
| 配置局域网 / VPN / IPv6 直连、防火墙、可信设备与备份迁移 | [连接、安全与数据迁移](CONNECTIONS.md) |
| 使用 GitHub Actions 云端构建并签名 Windows / Android 安装包 | [构建与签名指南](BUILD.md) |
| 排查连不上、解锁失败、熄屏异常、覆盖安装冲突等问题 | [常见问题 (FAQ)](FAQ.md) |
| 查看隐私策略与默认零官方联网说明 | [隐私说明](../PRIVACY.md) |

---

## 说明

- 本仓库所有定制裁剪均采用「保留上游代码 + 注释裁剪 + 默认配置调整」的方式维护；如需查看 Android 客户端更细粒度的原生手势与硬件解码说明，也可参考 [apps/android/README.md](../apps/android/README.md)（该文件同时随 Android 构建打包进应用内「关于」页面）。
- 仓库源码基于 [kunkundi/crossdesk](https://github.com/kunkundi/crossdesk)（当前基础版本 `1.7.11`），遵循 [GNU GPL v3](../LICENSE)。
