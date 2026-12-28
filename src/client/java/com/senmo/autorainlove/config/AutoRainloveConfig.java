package com.senmo.autorainlove.config;

import java.util.ArrayList;
import java.util.List;

/** 配置文件内容。文件带注释，由 {@link ConfigManager} 负责读写。 */
public final class AutoRainloveConfig {
	/** 配置结构版本，用于自动迁移旧版默认规则。 */
	public int configVersion = 6;
	public int scanIntervalTicks = 10;
	/** 音乐优先级：数值越大越高；默认 1（打到音响了默认 0）。 */
	public int priority = 1;
	public int triggerConfirmTicks = 30;
	public int teamLostResetTicks = 100;

	public boolean requireBedGoneForSoloTeam = true;
	public boolean vanillaTeamEnabled = true;
	public boolean prefixTeamEnabled = true;
	// 目标服务器会频繁上报变化中的出生点数据，默认不据此重置；仅非目标服务器强制启用时可手动打开
	public boolean resetOnRespawnPointChange = false;

	/**
	 * 适配服务器策略：不在这些服务器上时自动关闭整个玩法；非目标服务器上可用手动键临时强制启用。
	 * 主机名匹配采用“完整相等或以 .目标域名 结尾”，所以 mcbi.top 也覆盖其子域名。
	 */
	public List<String> targetServerHosts = new ArrayList<>(List.of("mcbi.top"));
	public List<String> targetServerBrands = new ArrayList<>(List.of("SunWorld"));
	/** 目标服务器上的起床战争对局世界名/维度名（BedWars1058 临时世界，如 minecraft:bw_temp_...）。 */
	public List<String> bedwarsDimensionPatterns = new ArrayList<>(List.of("(?i)^minecraft:bw_temp_.*$"));

	/** 称号标签（整个标签，例如 [VIP]）匹配后会被忽略，不参与前缀队伍判断。 */
	public List<String> ignoredPrefixPatterns = new ArrayList<>(List.of(
			"(?i)^\\[(?:VIP|SVIP|MVP\\+{0,2}|管理|管理员|服主|腐竹|称号|会员|月卡|季卡|年卡|永久会员|萌新|大佬|主播|主播认证|Builder|Admin|Moderator|Mod|Owner|Helper|Staff|Donator|Trial)\\]$"
	));

	public List<String> bedGoneChatPatterns = new ArrayList<>(List.of(
			// 必须出现“被/已/没了”等破坏语义，不能只凭“你的床……破坏”命中教程文本
			"(?i)你的(?:床|床铺)(?:已经|已)?被(?:敌人|对手|其他队伍|其他队|别人|.*?)?(?:破坏|摧毁|炸毁|打掉|拆掉|挖掉)",
			"(?i)你的(?:床|床铺)(?:已经|已)?(?:没了|不见了|消失了|不在了)",
			"(?i)(?:你|您)(?:的)?床(?:铺)?(?:已经|已)?被(?:敌人|对手|其他队伍|其他队|别人|.*?)?(?:破坏|摧毁|炸毁|打掉|拆掉|挖掉)",
			"(?i)(?:你方|我方|己方)(?:的)?床(?:已经|已)?被(?:.*?)?(?:破坏|摧毁|炸毁|打掉|拆掉|挖掉|没了|消失)",
			"(?i)(?:你方|我方|己方)(?:的)?床(?:已经|已)?(?:没了|不见了|消失了)",
			"(?i)(?:你|您)(?:已)?失去(?:了)?(?:你|您)?(?:的)?床",
			"(?i)(?:你|您)将?不再(?:能)?复活",
			"(?i)you will no longer respawn",
			"(?i)your bed (?:was |has been |is |is now |got )?(?:destroyed|broken|gone)"
	));

	public List<String> bedGoneSidebarPatterns = new ArrayList<>(List.of(
			"(?i)(?:床|床铺|bed)\\s*[:：]\\s*(?:✗|✘|❌|×|✖|0|false|无|没有|已破坏|被破坏|已被破坏|破坏|已摧毁|被摧毁|已被摧毁|炸毁|已炸毁|被炸毁|没了|destroyed|broken|gone)\\s*$",
			// BedWars1058 侧边栏：床还在显示 ✓，床没了显示存活人数（数字紧跟在冒号后，例如 红队：1 你）
			// 不能用“冒号后 8 个字符内出现数字”，否则颜色代码 §7 里的 7 会把 ✓ 误判成床没了
			"(?i)(?:队|team)\\s*[:：]\\s*(?:\\d+|✗|✘|❌|×|✖|false|无|没有|已破坏|被破坏|已被破坏|破坏|已摧毁|被摧毁|已被摧毁|炸毁|已炸毁|被炸毁|没了|destroyed|broken|gone)(?:\\s|$)",
			"(?i)(?:队|team)\\s*[:：]\\s*床\\s*(?:已经|已)?(?:破坏|摧毁|炸毁|没了|destroyed|broken|gone)",
			"(?i)^\\s*(?:✗|✘|❌|×|✖|已破坏|被破坏|已被破坏|已摧毁|被摧毁|已被摧毁|床已破坏|床被破坏|床已摧毁|床被摧毁)\\s*$"
	));

	public List<String> teammateDeathPatterns = new ArrayList<>(List.of(
			"(?i)(?:final[ _-]?kill|final[ _-]?death|最终击杀|最终死亡|淘汰|阵亡|死亡|被.{0,24}(?:杀死|击杀|击败|干掉|淘汰|打死了|粉碎|刺穿|丢进(?:了)?虚空|扔进(?:了)?虚空|推下虚空|打下虚空)|掉进(?:了)?虚空|掉入虚空|died|was killed|was slain|was shot|was blown up|fell into the void|fell from a high place|hit the ground|drowned|burned to death|withered away|starved to death|was impaled|was pricked|was fireballed|eliminated)"
	));

	public String customAudioFile = "";

	/** 自动触发播放时在聊天栏显示的文本；留空则不提示。 */
	public String triggerMessage = "检测到队友全部阵亡，自动开始播放雨爱";

	public boolean devDataCollection = true;
	public int devSnapshotIntervalTicks = 100;

	public void normalize() {
		scanIntervalTicks = clamp(scanIntervalTicks, 1, 200);
		priority = clamp(priority, 0, 1000);
		triggerConfirmTicks = clamp(triggerConfirmTicks, 0, 1200);
		teamLostResetTicks = clamp(teamLostResetTicks, 20, 1200);
		devSnapshotIntervalTicks = clamp(devSnapshotIntervalTicks, 20, 1200);
		ignoredPrefixPatterns = nonNull(ignoredPrefixPatterns);
		bedGoneChatPatterns = nonNull(bedGoneChatPatterns);
		bedGoneSidebarPatterns = nonNull(bedGoneSidebarPatterns);
		teammateDeathPatterns = nonNull(teammateDeathPatterns);
		targetServerHosts = nonNull(targetServerHosts);
		targetServerBrands = nonNull(targetServerBrands);
		bedwarsDimensionPatterns = nonNull(bedwarsDimensionPatterns);
		customAudioFile = customAudioFile == null ? "" : customAudioFile.trim();
		triggerMessage = triggerMessage == null ? "" : triggerMessage;
	}

	private static List<String> nonNull(List<String> list) {
		return list == null ? new ArrayList<>() : new ArrayList<>(list);
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}
}
