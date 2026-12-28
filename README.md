# 残局自动播放雨爱 · AutoRainlove

> Minecraft **1.21.11 / 26.1–26.4.1** · Fabric · 纯客户端模组  
> **目前仅适配 烈阳之下（SunWorld）的起床战争**。在其他服务器会自动关闭。

---

## 功能

- 当床被破坏且队伍只剩你一个人时，循环播放《雨爱》，直到条件不再满足/本局结束；音量跟随原版音符盒/唱片机音量。
- 自动触发时聊天栏显示可配置的提示文本。
- 可配置自定义 OGG 音乐。
- `/yuai on|off` 全局开关；按键手动开关音乐；非适配服务器可用按键临时强制启用。
- **与 [HitSpeaker / 打到音响了](https://github.com/Senmo-awa/HitSpeaker) 共享音乐优先级**：本模组默认优先级 `1`，对方默认 `0`。

## 安装

1. 安装 Fabric Loader（`>= 0.20.1`）、与你游戏版本对应的 Fabric API；26.x 需要 Java 25+，1.21.11 需要 Java 21+。
2. 按游戏版本选择对应的 jar 放进 `.minecraft/mods/`（见下表）。
3. 启动后生成：
   - `config/autorainlove.jsonc`：主要配置（带中文注释）
   - `config/autorainlove-state.json`：全局开关与手动音乐开关
4. 在“控制 → 按键绑定 → 残局自动播放雨爱”里给“手动开关雨爱音乐 / 非适配服务器强制启用”设置按键。

## 多版本

| 目标版本 | 实际支持 | jar | 编译用 Fabric API |
|---|---|---|---|
| `1.21.11` | 1.21.11 | `autorainlove-2.1.1+mc1.21.11.jar` | 0.141.7+1.21.11（Java 21+） |
| `26.1` | 26.1 / 26.1.1 / 26.1.2 | `autorainlove-2.1.1+mc26.1.jar` | 0.145.4+26.1.1（编译基准 26.1.1） |
| `26.2` | 26.2 | `autorainlove-2.1.1+mc26.2.jar` | 0.161.2+26.2 |
| `26.3` | 26.3 | `autorainlove-2.1.1+mc26.3.jar` | 0.170.0+26.3 |
| `26.4` | 26.4 / 26.4.1 | `autorainlove-2.1.1+mc26.4.jar` | 0.169.4+26.4（编译基准 26.4.0） |

每个 jar 的 `fabric.mod.json` 使用对应的 `~1.21.11` / `~26.1` / `~26.2` / `~26.3` / `~26.4` 依赖范围。Fabric API 请安装与你的游戏版本匹配的版本。1.21.11 的源码在 [`mc-1.21.11`](https://github.com/Senmo-awa/AutoRainlove/tree/mc-1.21.11) 分支。

## 指令

| 指令 | 作用 |
|---|---|
| `/yuai` 或 `/yuai status` | 查看适配状态、开关、队伍、床、优先级、音量、日志位置 |
| `/yuai on` | 开启全局功能（不会绕过服务器适配限制） |
| `/yuai off` | 关闭全局功能并停止音乐 |
| `/yuai reload` | 重载配置、正则、适配规则与自定义音频 |
| `/yuai dump` | 导出当前快照（仅开发版） |
| `/yuai debug` / `debug on|off` | 查看/切换开发调试采集（仅开发版） |

### 开关与按键

- **全局开关**：总闸，加载后持久化保存。
- **手动按键**：
  - 目标服务器：切换音乐手动开关。
  - 非适配服务器：临时强制启用/关闭；换服或重连后自动失效，不写入配置文件。
  - 目标服务器大厅/非起床战争环境：只切换音乐开关，不会绕过地图适配。

## 音乐优先级

与 [打到音响了 / HitSpeaker](https://github.com/Senmo-awa/HitSpeaker) 通过 Fabric Loader 的 ObjectShare 共享当前播放优先级（未安装对方时无影响）。

- AutoRainlove 默认 `priority = 1`，HitSpeaker 默认 `priority = 0`。
- 另一模组正在以**同级或更高优先级**播放时，本模组不会触发。
- 更高优先级的音乐可以接管正在播放的低优先级音乐；低优先级会让位。
- 在 `config/autorainlove.jsonc` 中修改 `priority` 后 `/yuai reload` 生效。

## 配置

文件：`config/autorainlove.jsonc`（JSONC，支持 `//` 注释）。

- 旧配置会按 `configVersion` 自动迁移，当前版本为 6；会补充 `priority` 字段。
- 主要项：`priority`、`triggerMessage`、`customAudioFile`、服务器适配、床/阵亡消息正则、自定义音频等。
- `triggerMessage` 默认：`检测到队友全部阵亡，自动开始播放雨爱`；可改成任意文本，`""` 关闭提示。
- 自定义音乐只支持 OGG Vorbis；首次/更换文件会自动重载一次资源包，无效文件回退内置曲。

## 构建

环境：JDK 25，Gradle Wrapper 9.9.4。

```powershell
# 26.4.x（默认，编译基准 26.4.0）
.\gradlew.bat build -PdevBuild=false

# 其他 26.x 版本线
.\gradlew.bat build -PdevBuild=false -Pminecraft_version=26.1.1 -Pfabric_api_version=0.145.4+26.1.1 -Pmc_target=26.1
.\gradlew.bat build -PdevBuild=false -Pminecraft_version=26.2 -Pfabric_api_version=0.161.2+26.2 -Pmc_target=26.2
.\gradlew.bat build -PdevBuild=false -Pminecraft_version=26.3 -Pfabric_api_version=0.170.0+26.3 -Pmc_target=26.3
```

去掉 `-PdevBuild=false` 即构建对应版本线的开发版。产物：`build/libs/autorainlove-2.1.1+mc<版本>[-dev].jar`。

1.21.11 版本使用分支中的构建系统：

```powershell
git switch mc-1.21.11
.\gradlew.bat build -PdevBuild=false   # 产物 autorainlove-2.1.1+mc1.21.11.jar
```

## 其他
- 非目标服务器手动强制启用时为通用兜底规则，准确度取决于该服务器显示的数据。
- 内置《雨爱》音频仅用于本项目演示，版权不适用 MIT 许可。

## 许可

代码以 [MIT](LICENSE) 协议开源。内置音频文件不在 MIT 许可范围内。
