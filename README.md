# 残局自动播放雨爱 · AutoRainlove

> Minecraft **1.21.11 / 26.1–26.4.1** · Fabric · 纯客户端模组  
> **目前仅适配 `mcbi.top`（SunWorld）的起床战争（BedWars1058）**。在其他服务器会自动关闭。

- 中文显示名：**残局自动播放雨爱**
- modid：`autorainlove`
- 当前版本：`2.1.0`（1.21.11 + 26.x 多版本；jar 文件名带 `+mc1.21.11` / `+mc26.1` 等后缀）
- 仅客户端生效，不向服务器发送数据包或聊天。

---

## 功能

- **服务器适配**：只在 `mcbi.top`（含子域名）或服务端 brand 为 `SunWorld` 的服务器上工作；其他服务器自动关闭。
- **地图适配**：只在 `bw_temp_*` 起床战争世界工作；大厅和其他游戏自动待机。
- **BedWars1058 队伍识别**：处理“每个玩家单独一个计分板 Team、同队共享 `[红队]` 前缀”的结构，按共享前缀合并真实队伍。
- **模组内残局判定**：共享队伍前缀 + 己方床已破坏 + 所有队友被系统消息确认终结死亡 + 自己存活。
- **不等待服务端状态变化**：只看系统消息，不等待 Tab 变成旁观/消失、不等待重生倒计时、不再额外等 1.5 秒防抖。
- 循环播放《雨爱》，直到条件不再满足/本局结束；音量跟随原版音符盒/唱片机音量。
- 自动触发时聊天栏显示可配置的提示文本。
- 可配置自定义 OGG 音乐。
- `/yuai on|off` 全局开关；按键手动开关音乐；非适配服务器可用按键临时强制启用。
- 开发版提供完整本地调试日志和数据采集；发布版不采集。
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
| `1.21.11` | 1.21.11 | `autorainlove-2.1.0+mc1.21.11.jar` | 0.141.7+1.21.11（Java 21+） |
| `26.1` | 26.1 / 26.1.1 / 26.1.2 | `autorainlove-2.1.0+mc26.1.jar` | 0.145.4+26.1.1（编译基准 26.1.1） |
| `26.2` | 26.2 | `autorainlove-2.1.0+mc26.2.jar` | 0.161.2+26.2 |
| `26.3` | 26.3 | `autorainlove-2.1.0+mc26.3.jar` | 0.170.0+26.3 |
| `26.4` | 26.4 / 26.4.1 | `autorainlove-2.1.0+mc26.4.jar` | 0.169.4+26.4（编译基准 26.4.0） |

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

## 服务器适配

默认配置：

```jsonc
"targetServerHosts": ["mcbi.top"],
"targetServerBrands": ["SunWorld"],
"bedwarsDimensionPatterns": ["(?i)^minecraft:bw_temp_.*$"]
```

- 主机名完整相等或为子域名视为目标服务器；brand 相等作为别名入口的第二重识别。
- 目标服务器但不在 `bw_temp_*` 世界：自动待机（不播放、不自动采集）。
- 非目标服务器：自动关闭整个玩法；手动键临时强制启用后按通用兜底规则工作。
- `/yuai status` 会显示 `host=... , brand=...` 和当前策略。

## 残局判定（目标服务器）

必须同时满足：

1. 服务器适配策略已启用，且位于起床战争世界。
2. 计分板 Team 前缀已合并出真实队伍（如 `scoreboard:[红队]`）。
3. 自己存活。
4. 系统消息确认己方床被破坏：`床被破坏 > 你的床被……破坏了！`。目标服务器**不使用侧边栏**判断床。
5. 系统消息确认所有队友终结死亡。床还活着时的队友死亡只记为“等待重生”，不算终结死亡；如果床在这段倒计时内被破坏，队友仍可能复活，因此不会触发。真正出现最终击杀消息后才算数。
6. 目标服务器不额外等待防抖：最终击杀消息到达后的下一次扫描/下一个客户端 tick 即播放。
7. 目标服务器忽略“出生点数据变化”重置（服务器会频繁更新该数据，不能作为局末判定）。

停止/重置：出现不满足条件、自己阵亡、离开起床战争世界、切服/断线、自动策略关闭等。床已破坏后自己阵亡视为本局结束。

## 配置

文件：`config/autorainlove.jsonc`（JSONC，支持 `//` 注释）。

- 旧配置会按 `configVersion` 自动迁移，当前版本为 6；会补充 `priority` 字段。
- 主要项：`priority`、`triggerMessage`、`customAudioFile`、服务器适配、床/阵亡消息正则、自定义音频等。
- `triggerMessage` 默认：`检测到队友全部阵亡，自动开始播放雨爱`；可改成任意文本，`""` 关闭提示。
- 自定义音乐只支持 OGG Vorbis；首次/更换文件会自动重载一次资源包，无效文件回退内置曲。

## 开发版调试与数据采集

开发版写入 `logs/autorainlove/session-*.log/.jsonl`，`/yuai dump` 可导出 `dump-*.json`。适配环境或手动强制启用时采集服务器、Tab、计分板、Team、BossBar、聊天和判定过程；自动关闭状态不自动采集（手动 dump 除外）。

发布版（`-PdevBuild=false`）不启用采集、不创建调试日志。开发日志可能包含服务器地址、玩家名单和聊天，请勿公开上传。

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

去掉 `-PdevBuild=false` 即构建对应版本线的开发版。产物：`build/libs/autorainlove-2.1.0+mc<版本>[-dev].jar`。

1.21.11 版本使用分支中的构建系统：

```powershell
git switch mc-1.21.11
.\gradlew.bat build -PdevBuild=false   # 产物 autorainlove-2.1.0+mc1.21.11.jar
```

## 已知限制

- 当前多版本覆盖 Fabric 的 Minecraft 1.21.11 与 26.1–26.4.1 稳定版；只适配 `mcbi.top` 的 BedWars1058。
- 目标服务器判定依赖系统消息；若服务器改文案，需要改配置正则。
- 1v1 没有队友，床被破坏且自己存活即满足条件。
- 非目标服务器手动强制启用时为通用兜底规则，准确度取决于该服务器显示的数据。
- 内置《雨爱》音频仅用于本项目演示，版权不适用 MIT 许可。

## 许可

代码以 [MIT](LICENSE) 协议开源。内置音频文件不在 MIT 许可范围内。
