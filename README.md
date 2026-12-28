# 残局自动播放雨爱 · Minecraft 1.21.11 分支

> 这是 **AutoRainlove 2.1.0** 的 Minecraft **1.21.11** 源码分支；26.x 多版本源码在 [`main`](https://github.com/Senmo-awa/AutoRainlove/tree/main)。

- modid：`autorainlove`
- 目标：Minecraft 1.21.11 · Fabric Loader `>=0.20.1` · Fabric API `0.141.7+1.21.11` · Java 21+
- 仅客户端、仅适配 `mcbi.top`（SunWorld）的起床战争（BedWars1058）；其他服务器自动关闭。
- 功能与 main 的 26.x 版本一致：残局判定、`/yuai` 指令、手动按键、自定义 OGG、触发提示文本、开发版日志/采集、`priority` 配置（默认 1，与 HitSpeaker 的 0 联动）。
- 发布包：`autorainlove-2.1.0+mc1.21.11.jar`
  - [GitHub Release v2.1.0](https://github.com/Senmo-awa/AutoRainlove/releases/tag/v2.1.0)
- 详细功能、配置和指令说明见 [main 分支 README](https://github.com/Senmo-awa/AutoRainlove/blob/main/README.md)。

## 安装

1. 安装 Fabric Loader、Fabric API `0.141.7+1.21.11` 和 Java 21+。
2. 把 `autorainlove-2.1.0+mc1.21.11.jar` 放进 `.minecraft/mods/`。
3. 启动后生成 `config/autorainlove.jsonc`（配置版本 6）与 `config/autorainlove-state.json`。

## 构建

环境：JDK 21+（Loom 用 JDK 25 也可），Gradle Wrapper 9.9.4。

```powershell
.\gradlew.bat build                  # 开发版
.\gradlew.bat build -PdevBuild=false # 发布版
```

产物：`build/libs/autorainlove-2.1.0+mc1.21.11-dev.jar` / `autorainlove-2.1.0+mc1.21.11.jar`。

## 说明

- 1.21.11 与 26.x 使用不同的构建系统（本分支使用 remap Loom + 官方映射），源码功能相同。
- 发布版不启用调试采集；开发版写入 `logs/autorainlove/`。
- 内置《雨爱》音频仅用于演示，版权不适用 MIT 许可；代码以 MIT 开源。
