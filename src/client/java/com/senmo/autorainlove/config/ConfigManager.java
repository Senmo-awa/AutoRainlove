package com.senmo.autorainlove.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 配置与状态管理。配置文件保留注释、只读不写；开关状态单独存放，避免覆盖用户注释。 */
public final class ConfigManager {
	private static final Logger LOGGER = LoggerFactory.getLogger("autorainlove");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final int CURRENT_CONFIG_VERSION = 6;

	/** 1.0.0-dev 初版生成的床识别规则：会把“保护你的床并破坏敌人的床”误判为床被破坏。 */
	private static final List<String> V1_BED_CHAT = List.of(
			"(?i)你的(?:床|床铺).{0,8}(?:被|已|已经)?(?:破坏|摧毁|炸毁|没了|消失)",
			"(?i)(?:你|您)(?:的)?床(?:铺)?.{0,6}(?:被|已经?)(?:破坏|摧毁|炸毁|没了|消失)",
			"(?i)(?:你方|我方|己方)(?:的)?床.{0,6}(?:被|已经?)?(?:破坏|摧毁|炸毁|没了|消失)",
			"(?i)(?:你|您)(?:已)?失去(?:了)?(?:你|您)?(?:的)?床",
			"(?i)(?:你|您)将?不再(?:能)?复活",
			"(?i)you will no longer respawn",
			"(?i)your bed (?:was |has been |is )?(?:destroyed|broken|gone)",
			"(?i)your bed.*(?:destroyed|broken|gone)"
	);
	private static final List<String> V1_BED_SIDEBAR = List.of(
			"(?i)(?:床|床铺|bed)\\s*[:：]\\s*(?:✗|✘|❌|×|✖|0|false|无|没有|已破坏|被破坏|已被破坏|破坏|已摧毁|被摧毁|已被摧毁|炸毁|已炸毁|被炸毁|没了|destroyed|broken|gone)\\s*$"
	);
	/** 1.1.0 的侧边栏规则：会把颜色代码 §7 里的 7 当成“床没了”的人数数字。 */
	private static final List<String> V3_BED_SIDEBAR = List.of(
			"(?i)(?:床|床铺|bed)\\s*[:：]\\s*(?:✗|✘|❌|×|✖|0|false|无|没有|已破坏|被破坏|已被破坏|破坏|已摧毁|被摧毁|已被摧毁|炸毁|已炸毁|被炸毁|没了|destroyed|broken|gone)\\s*$",
			"(?i)(?:队|team)\\s*[:：].{0,8}(?:✗|✘|❌|×|✖|\\d+|false|无|没有|已破坏|被破坏|已被破坏|破坏|已摧毁|被摧毁|已被摧毁|炸毁|已炸毁|被炸毁|没了|destroyed|broken|gone)",
			"(?i)^\\s*(?:✗|✘|❌|×|✖|已破坏|被破坏|已被破坏|已摧毁|被摧毁|已被摧毁|床已破坏|床被破坏|床已摧毁|床被摧毁)\\s*$"
	);
	private static final List<String> V1_DEATH = List.of(
			"(?i)(?:final[ _-]?kill|final[ _-]?death|最终击杀|最终死亡|淘汰|阵亡|死亡|被.{0,16}(?:杀死|击杀|击败|干掉|淘汰|打死了)|掉入虚空|掉进虚空|died|was killed|was slain|was shot|was blown up|fell into the void|fell from a high place|hit the ground|drowned|burned to death|withered away|starved to death|was impaled|was pricked|was fireballed|eliminated)"
	);

	private static Path configFile;
	private static Path stateFile;
	private static AutoRainloveConfig config = new AutoRainloveConfig();
	private static State state = new State();

	private ConfigManager() {
	}

	public static void init(Path gameDir) {
		Path dir = gameDir.resolve("config");
		configFile = dir.resolve("autorainlove.jsonc");
		stateFile = dir.resolve("autorainlove-state.json");
		try {
			Files.createDirectories(dir);
			if (!Files.exists(configFile)) {
				writeDefaultTemplate();
			}
		} catch (IOException e) {
			LOGGER.warn("[雨爱] 创建配置目录失败", e);
		}
		reload();
		loadState();
	}

	public static boolean reload() {
		if (configFile == null || !Files.exists(configFile)) {
			config = new AutoRainloveConfig();
			config.normalize();
			return false;
		}
		try {
			String raw = Files.readString(configFile, StandardCharsets.UTF_8);
			String json = Jsonc.stripComments(raw);
			JsonObject root = JsonParser.parseString(json).getAsJsonObject();
			int fileVersion = 0;
			if (root.has("configVersion") && root.get("configVersion").isJsonPrimitive()) {
				fileVersion = root.get("configVersion").getAsInt();
			}
			AutoRainloveConfig parsed = GSON.fromJson(root, AutoRainloveConfig.class);
			if (parsed == null) {
				throw new IllegalStateException("配置文件内容为空");
			}
			parsed.normalize();
			boolean migrated = migrateBedPatterns(parsed, fileVersion);
			if (fileVersion < CURRENT_CONFIG_VERSION
					&& (!root.has("targetServerHosts") || !root.has("targetServerBrands") || !root.has("bedwarsDimensionPatterns")
							|| !root.has("triggerMessage") || !root.has("priority"))) {
				// 旧配置缺新字段：补上默认值并重写一次
				migrated = true;
			}
			parsed.configVersion = CURRENT_CONFIG_VERSION;
			if (migrated) {
				// 旧版默认规则未被用户改过：按新模板重写，保留其他配置值并补上新注释
				try {
					Files.writeString(configFile, renderTemplate(parsed), StandardCharsets.UTF_8);
					LOGGER.info("[雨爱] 已自动迁移旧版起床战争识别规则，配置版本 -> {}", CURRENT_CONFIG_VERSION);
				} catch (IOException writeError) {
					LOGGER.warn("[雨爱] 新规则已生效，但写回配置文件失败：{}", writeError.getMessage());
				}
			}
			config = parsed;
			LOGGER.info("[雨爱] 已加载配置 {}", configFile);
			return true;
		} catch (Exception e) {
			LOGGER.warn("[雨爱] 配置文件解析失败，本次使用默认值：{}", e.getMessage());
			config = new AutoRainloveConfig();
			config.normalize();
			return false;
		}
	}

	public static AutoRainloveConfig get() {
		return config;
	}

	public static State state() {
		return state;
	}

	public static Path configFile() {
		return configFile;
	}

	public static Path stateFile() {
		return stateFile;
	}

	public static synchronized void saveState() {
		if (stateFile == null) {
			return;
		}
		try {
			Files.createDirectories(stateFile.getParent());
			Path tmp = stateFile.resolveSibling(stateFile.getFileName() + ".tmp");
			Files.writeString(tmp, GSON.toJson(state), StandardCharsets.UTF_8);
			try {
				Files.move(tmp, stateFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (IOException atomicUnsupported) {
				Files.move(tmp, stateFile, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException e) {
			LOGGER.warn("[雨爱] 保存状态失败", e);
		}
	}

	private static void loadState() {
		state = new State();
		if (stateFile == null || !Files.exists(stateFile)) {
			return;
		}
		try {
			State loaded = GSON.fromJson(Files.readString(stateFile, StandardCharsets.UTF_8), State.class);
			if (loaded != null) {
				state = loaded;
			}
		} catch (Exception e) {
			LOGGER.warn("[雨爱] 状态文件解析失败，使用默认开关：{}", e.getMessage());
			state = new State();
		}
	}

	private static void writeDefaultTemplate() throws IOException {
		Files.writeString(configFile, renderTemplate(new AutoRainloveConfig()), StandardCharsets.UTF_8);
	}

	/** 旧版默认床规则自动升级；用户改过规则时不覆盖。 */
	private static boolean migrateBedPatterns(AutoRainloveConfig parsed, int fileVersion) {
		if (fileVersion >= CURRENT_CONFIG_VERSION) {
			return false;
		}
		AutoRainloveConfig defaults = new AutoRainloveConfig();
		boolean changed = false;
		if (parsed.bedGoneChatPatterns.equals(V1_BED_CHAT)) {
			parsed.bedGoneChatPatterns = new ArrayList<>(defaults.bedGoneChatPatterns);
			changed = true;
		}
		if (parsed.bedGoneSidebarPatterns.equals(V1_BED_SIDEBAR) || parsed.bedGoneSidebarPatterns.equals(V3_BED_SIDEBAR)) {
			parsed.bedGoneSidebarPatterns = new ArrayList<>(defaults.bedGoneSidebarPatterns);
			changed = true;
		}
		if (parsed.teammateDeathPatterns.equals(V1_DEATH)) {
			parsed.teammateDeathPatterns = new ArrayList<>(defaults.teammateDeathPatterns);
			changed = true;
		}
		if (parsed.resetOnRespawnPointChange) {
			// 旧默认值为 true；该服务器会持续更新出生点数据，导致局内反复重置
			parsed.resetOnRespawnPointChange = false;
			changed = true;
		}
		return changed;
	}

	/** 配置模板带中文注释；正则列表用 Gson 转义，避免手写转义错误。 */
	private static String renderTemplate(AutoRainloveConfig d) {
		String template = """
				{
				  // 配置结构版本（由模组维护，用于自动升级旧版默认规则）
				  "configVersion": $CONFIG_VERSION,
				  // ===== 判定节奏（单位 tick，20 tick = 1 秒）=====
				  // 扫描队伍与侧边栏的间隔
				  "scanIntervalTicks": $SCAN,
				  // 音乐优先级：数值越大越高；默认：残局自动播放雨爱=1，打到音响了=0
				  // 当另一个模组的音乐正在播放时，优先级不高于对方的音乐不会触发；更高优先级会接管
				  "priority": $PRIORITY,
				  // 条件持续满足多久后开始播放，用于防止服务器数据抖动
				  "triggerConfirmTicks": $CONFIRM,
				  // 队伍数据完全消失多久后，视为已退出对局并重置本轮状态
				  "teamLostResetTicks": $TEAM_LOST,

				  // ===== 队伍与残局判定 =====
				  // 1v1 / 单人队伍时：只有检测到己方床被破坏才开始播放
				  "requireBedGoneForSoloTeam": $REQ_BED,
				  // 使用原版计分板 Team 数据（大多数插件队伍也会通过它同步；
				  // 如果服务器为每个玩家单独建 Team、但共享同一个队伍前缀，会按共享前缀合并同队）
				  "vanillaTeamEnabled": $VANILLA,
				  // 找不到原版 Team 时，按 Tab 列表里的玩家前缀兜底
				  "prefixTeamEnabled": $PREFIX,
				  // 复活点/出生点数据变化时是否重置本轮（目标服务器会持续上报变化中的出生点，默认关闭；
				  // 且目标服务器始终忽略该项，只有非目标服务器手动强制启用时才可能生效）
				  "resetOnRespawnPointChange": $RESPAWN,

				  // ===== 适配服务器（非适配服务器自动关闭，按手动键可临时强制启用）=====
				  // 主机名：完整相等或以 .目标域名 结尾（mcbi.top 也会匹配 *.mcbi.top）；不写端口
				  "targetServerHosts": $TARGET_HOSTS,
				  // 服务端 brand（F3 调试里的服务器品牌，例如 SunWorld）；主机名走别名时作为第二重识别
				  "targetServerBrands": $TARGET_BRANDS,
				  // 目标服务器上的起床战争对局维度名（BedWars1058 会使用 bw_temp_ 临时世界）
				  "bedwarsDimensionPatterns": $BW_DIMS,

				  // 【兜底】按前缀判定队伍时，先忽略这些“称号标签”，剩下的最后一个方括号标签才当作队伍前缀。
				  // 默认已忽略 VIP、管理、称号、主播等常见标签；如果服务器还有别的称号，把它的完整标签正则加进来。
				  // 示例：服务器名字是 [赛季S1][红队]玩家，而“赛季S1”不是队伍，就加一条 "^\\\\[赛季S1\\\\]$"。
				  // 这里只做兜底，正常服务器的原版 Team 或标准队伍前缀不需要改。
				  "ignoredPrefixPatterns": $IGNORED,

				  // ===== 起床战争特征 =====
				  // 系统消息里“己方床被破坏”的匹配正则（只匹配服务器消息，不匹配玩家聊天）
				  "bedGoneChatPatterns": $BED_CHAT,
				  // 侧边栏里“己方床被破坏”的匹配正则；会自动区分己方队伍行和其他队伍行
				  "bedGoneSidebarPatterns": $BED_SIDEBAR,
				  // 床已被破坏后，用于识别队友阵亡的系统消息正则（需要同时出现队友名字）
				  "teammateDeathPatterns": $DEATH,

				  // ===== 音乐 =====
				  // 自定义音乐：填一个 .ogg（OGG Vorbis）文件的绝对路径；留空则使用内置《雨爱》。
				  // 首次设置或更换文件后，游戏会自动重载一次资源包；无效文件会自动退回内置音乐。
				  // 注意：只支持 OGG Vorbis，MP3/AAC 请先自行转码。JSON 中反斜杠需要写成两个，例如 "D:\\\\Music\\\\雨爱.ogg"。
				  "customAudioFile": $CUSTOM,
				  // 自动触发播放时在聊天栏显示的文本；可以改成任意内容，留空则不提示
				  "triggerMessage": $TRIGGER_MESSAGE,

				  // ===== 开发版调试（发布版始终忽略并禁用采集）=====
				  // 是否记录完整服务器数据与聊天到本地日志
				  "devDataCollection": $DEV_COLLECT,
				  // 开发版服务器快照间隔（tick）
				  "devSnapshotIntervalTicks": $DEV_SNAPSHOT
				}
				""";
		return template
				.replace("$CONFIG_VERSION", String.valueOf(CURRENT_CONFIG_VERSION))
				.replace("$SCAN", String.valueOf(d.scanIntervalTicks))
				.replace("$PRIORITY", String.valueOf(d.priority))
				.replace("$CONFIRM", String.valueOf(d.triggerConfirmTicks))
				.replace("$TEAM_LOST", String.valueOf(d.teamLostResetTicks))
				.replace("$REQ_BED", String.valueOf(d.requireBedGoneForSoloTeam))
				.replace("$VANILLA", String.valueOf(d.vanillaTeamEnabled))
				.replace("$PREFIX", String.valueOf(d.prefixTeamEnabled))
				.replace("$RESPAWN", String.valueOf(d.resetOnRespawnPointChange))
				.replace("$TARGET_HOSTS", GSON.toJson(d.targetServerHosts))
				.replace("$TARGET_BRANDS", GSON.toJson(d.targetServerBrands))
				.replace("$BW_DIMS", GSON.toJson(d.bedwarsDimensionPatterns))
				.replace("$IGNORED", GSON.toJson(d.ignoredPrefixPatterns))
				.replace("$BED_CHAT", GSON.toJson(d.bedGoneChatPatterns))
				.replace("$BED_SIDEBAR", GSON.toJson(d.bedGoneSidebarPatterns))
				.replace("$DEATH", GSON.toJson(d.teammateDeathPatterns))
				.replace("$CUSTOM", GSON.toJson(d.customAudioFile))
				.replace("$TRIGGER_MESSAGE", GSON.toJson(d.triggerMessage))
				.replace("$DEV_COLLECT", String.valueOf(d.devDataCollection))
				.replace("$DEV_SNAPSHOT", String.valueOf(d.devSnapshotIntervalTicks));
	}

	public static final class State {
		public boolean globalEnabled = true;
		public boolean manualMusicEnabled = true;
	}
}
