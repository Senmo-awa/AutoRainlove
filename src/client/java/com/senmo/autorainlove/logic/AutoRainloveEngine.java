package com.senmo.autorainlove.logic;

import com.google.gson.JsonObject;
import com.senmo.autorainlove.BuildInfo;
import com.senmo.autorainlove.audio.CustomAudioPack;
import com.senmo.autorainlove.audio.MusicController;
import com.senmo.autorainlove.config.AutoRainloveConfig;
import com.senmo.autorainlove.config.ConfigManager;
import com.senmo.autorainlove.debug.DebugLogger;
import com.senmo.autorainlove.integration.PriorityArbiter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelData;

/**
 * 核心状态机：读取客户端可见数据 → 判定残局 → 控制音乐。
 * 只读客户端状态，不向服务器发送任何数据包、不自动发聊天。
 */
public final class AutoRainloveEngine {
	private final Minecraft mc;
	private final TeamDetector teamDetector;
	private final BedWarsDetector bedDetector;
	private final MusicController music;
	private final PriorityArbiter priorityArbiter = new PriorityArbiter(PriorityArbiter.AUTORAINLOVE_KEY, PriorityArbiter.HITSPEAKER_KEY);
	private static final long RESPAWN_PENDING_TICKS = 200L;

	private final Set<String> chatDead = new LinkedHashSet<>();
	/** 队友在床还活着时被击杀，正等待重生；记录时间用于防止把“暂时消失”当淘汰。 */
	private final Map<String, Long> pendingRespawns = new LinkedHashMap<>();
	private List<Pattern> deathPatterns = List.of();
	private List<Pattern> bedwarsDimensionPatterns = List.of();

	// 服务器适配策略
	private boolean targetServer;
	private boolean bedWarsGame;
	private boolean serverOverrideEnabled;
	private boolean policyEnabled;
	private String policyReason = "尚未连接服务器";
	private String serverIdentity = "";
	private Boolean lastPolicyEnabled;

	private ClientPacketListener lastConnection;
	private net.minecraft.client.multiplayer.ClientLevel lastLevel;
	private ResourceKey<Level> lastDimension;
	private LevelData.RespawnData lastRespawnData;
	private boolean inWorld;
	private boolean wasSelfDead;
	private boolean customAudioSynced;

	private TeamState state = new TeamState();
	private boolean rawCondition;
	private String conditionReason = "尚未扫描";
	private String conditionKey = "";

	private long tickCounter;
	private long lastScanTick;
	private long retryAtTick;
	private boolean scanRequested = true;
	private int confirmTicks;
	private long noTeamSinceTick = -1;
	private long lastErrorTick = Long.MIN_VALUE;

	public AutoRainloveEngine(Minecraft mc) {
		this.mc = mc;
		this.teamDetector = new TeamDetector();
		this.bedDetector = new BedWarsDetector();
		this.music = new MusicController(mc);
		compileDeathPatterns();
		compileTargetPatterns();
	}

	private void compileTargetPatterns() {
		List<Pattern> compiled = new ArrayList<>();
		for (String raw : ConfigManager.get().bedwarsDimensionPatterns) {
			try {
				compiled.add(Pattern.compile(raw));
			} catch (PatternSyntaxException e) {
				DebugLogger.warn("bedwarsDimensionPatterns 中存在无效正则：" + raw);
			}
		}
		bedwarsDimensionPatterns = compiled;
	}

	private void compileDeathPatterns() {
		List<Pattern> compiled = new ArrayList<>();
		for (String raw : ConfigManager.get().teammateDeathPatterns) {
			try {
				compiled.add(Pattern.compile(raw));
			} catch (PatternSyntaxException e) {
				DebugLogger.warn("teammateDeathPatterns 中存在无效正则：" + raw);
			}
		}
		deathPatterns = compiled;
	}

	/** 每个客户端 tick 末尾调用。 */
	public void tick() {
		try {
			tickInternal();
		} catch (Throwable t) {
			if (tickCounter - lastErrorTick > 200) {
				lastErrorTick = tickCounter;
				DebugLogger.error("主循环异常，已跳过本 tick", t);
			}
			if (music.isPlaying()) {
				music.stop("主循环异常");
			}
		}
	}

	private void tickInternal() {
		if (!customAudioSynced) {
			customAudioSynced = true;
			CustomAudioPack.sync(mc);
		}

		tickCounter++;
		handleConnection();

		if (mc.level == null || mc.player == null) {
			if (inWorld) {
				resetRound("离开世界");
				inWorld = false;
			}
			lastLevel = null;
			lastDimension = null;
			lastRespawnData = null;
			if (music.isPlaying()) {
				music.stop("不在世界中");
			}
			return;
		}

		ResourceKey<Level> dimension = mc.level.dimension();
		if (!inWorld) {
			inWorld = true;
			lastLevel = mc.level;
			lastDimension = dimension;
			lastRespawnData = mc.level.getRespawnData();
			wasSelfDead = mc.player.isDeadOrDying();
			scanRequested = true;
			JsonObject data = new JsonObject();
			data.addProperty("dimension", dimension.identifier().toString());
			data.addProperty("respawnData", String.valueOf(lastRespawnData));
			DebugLogger.event("world_enter", "进入世界", data);
		} else {
			boolean levelChanged = mc.level != lastLevel;
			boolean dimensionChanged = !dimension.equals(lastDimension);
			if (levelChanged || dimensionChanged) {
				lastLevel = mc.level;
				lastDimension = dimension;
				lastRespawnData = mc.level.getRespawnData();
				wasSelfDead = mc.player.isDeadOrDying();
				resetRound(levelChanged ? "世界切换" : "维度切换");
				return;
			}
		}

		updatePolicy();
		if (!policyEnabled) {
			boolean wasEnabled = Boolean.TRUE.equals(lastPolicyEnabled);
			lastPolicyEnabled = false;
			confirmTicks = 0;
			if (wasEnabled) {
				resetRound("自动关闭：" + policyReason);
			}
			if (music.isPlaying()) {
				music.stop("自动关闭：" + policyReason);
			}
			return;
		}
		if (!Boolean.TRUE.equals(lastPolicyEnabled)) {
			lastPolicyEnabled = true;
			resetRound("进入适配环境：" + policyReason);
			return;
		}

		// 目标服务器会每秒钟左右上报一次变化中的出生点数据，不能拿来当“复活点变化=本局结束”；
		// 目标服务器上忽略此项。只有非目标服务器手动强制启用且配置打开时才使用。
		LevelData.RespawnData now = mc.level.getRespawnData();
		if (!targetServer && ConfigManager.get().resetOnRespawnPointChange) {
			if (lastRespawnData != null && !lastRespawnData.equals(now)) {
				lastRespawnData = now;
				resetRound("复活点变化");
				return;
			}
		}
		lastRespawnData = now;

		boolean deadNow = mc.player.isDeadOrDying();
		if (deadNow && !wasSelfDead && bedDetector.isBedGone()) {
			wasSelfDead = true;
			resetRound("自己阵亡且己方床已被破坏");
			return;
		}
		wasSelfDead = deadNow;

		AutoRainloveConfig cfg = ConfigManager.get();
		if (scanRequested || tickCounter - lastScanTick >= cfg.scanIntervalTicks) {
			lastScanTick = tickCounter;
			scanRequested = false;
			scanAndEvaluate(cfg);
		}
		tickMusicDecision(cfg);
	}

	private void handleConnection() {
		ClientPacketListener connection = mc.getConnection();
		if (connection == lastConnection) {
			return;
		}
		if (lastConnection != null) {
			JsonObject data = serverData();
			DebugLogger.event("server_leave", "断开服务器连接", data);
			resetRound("断开连接或切换服务器");
			lastLevel = null;
			lastDimension = null;
			lastRespawnData = null;
			inWorld = false;
			wasSelfDead = false;
		}
		// 手动强制启用只在当前服务器/会话内有效，换服后重新自动判定
		serverOverrideEnabled = false;
		lastPolicyEnabled = null;
		policyEnabled = false;
		targetServer = false;
		bedWarsGame = false;
		policyReason = "正在判定服务器";
		serverIdentity = "";
		lastConnection = connection;
		if (connection != null) {
			DebugLogger.event("server_join", "连接到服务器", serverData());
			scanRequested = true;
		}
	}

	private void updatePolicy() {
		AutoRainloveConfig cfg = ConfigManager.get();
		ServerData server = mc.getCurrentServer();
		String host = server == null ? "" : normalizeHost(server.ip);
		String brand = mc.getConnection() == null ? "" : String.valueOf(mc.getConnection().serverBrand());
		if (brand == null || "null".equals(brand)) {
			brand = "";
		}
		brand = brand.trim();

		boolean hostMatch = matchesTargetHost(host, cfg.targetServerHosts);
		boolean brandMatch = matchesTargetBrand(brand, cfg.targetServerBrands);
		boolean target = hostMatch || brandMatch;
		boolean bedwars = target && isBedwarsDimension();
		boolean enabled = target ? bedwars : serverOverrideEnabled;

		String reason;
		if (target) {
			reason = bedwars ? "适配服务器 · 起床战争" : "目标服务器，但当前不是起床战争对局，自动待机";
		} else if (serverOverrideEnabled) {
			reason = "非适配服务器，已手动强制启用";
		} else {
			reason = "非适配服务器，已自动关闭";
		}

		if (enabled != policyEnabled || !reason.equals(policyReason)) {
			JsonObject data = new JsonObject();
			data.addProperty("targetServer", target);
			data.addProperty("hostMatch", hostMatch);
			data.addProperty("brandMatch", brandMatch);
			data.addProperty("bedWarsGame", bedwars);
			data.addProperty("override", serverOverrideEnabled);
			data.addProperty("enabled", enabled);
			data.addProperty("reason", reason);
			DebugLogger.event("server_policy", reason, data);
			if (enabled != policyEnabled) {
				DebugLogger.info("服务器适配状态：" + reason);
			}
		}

		targetServer = target;
		bedWarsGame = bedwars;
		policyEnabled = enabled;
		policyReason = reason;
		serverIdentity = "host=" + host + ", brand=" + brand;
	}

	private boolean isBedwarsDimension() {
		if (mc.level == null) {
			return false;
		}
		String dimension = mc.level.dimension().identifier().toString();
		for (Pattern pattern : bedwarsDimensionPatterns) {
			if (pattern.matcher(dimension).find()) {
				return true;
			}
		}
		return false;
	}

	private static String normalizeHost(String raw) {
		if (raw == null) {
			return "";
		}
		String host = raw.trim().toLowerCase(Locale.ROOT);
		if (host.startsWith("[")) {
			int end = host.indexOf(']');
			return end > 0 ? host.substring(1, end) : host;
		}
		int colon = host.indexOf(':');
		if (colon >= 0 && colon == host.lastIndexOf(':')) {
			host = host.substring(0, colon);
		}
		return host;
	}

	private static boolean matchesTargetHost(String host, List<String> targets) {
		if (host.isEmpty()) {
			return false;
		}
		for (String raw : targets) {
			String target = normalizeHost(raw);
			if (target.isEmpty()) {
				continue;
			}
			if (target.startsWith("*.")) {
				target = target.substring(2);
				if (host.endsWith("." + target)) {
					return true;
				}
			} else if (host.equals(target) || host.endsWith("." + target)) {
				return true;
			}
		}
		return false;
	}

	private static boolean matchesTargetBrand(String brand, List<String> targets) {
		if (brand.isEmpty()) {
			return false;
		}
		for (String target : targets) {
			if (target != null && brand.equalsIgnoreCase(target.trim())) {
				return true;
			}
		}
		return false;
	}

	private JsonObject serverData() {
		JsonObject data = new JsonObject();
		ServerData server = mc.getCurrentServer();
		if (server != null) {
			data.addProperty("name", server.name);
			data.addProperty("ip", server.ip);
			data.addProperty("type", server.type() == null ? "" : server.type().name());
		} else {
			data.addProperty("name", "单人/局域网");
			data.addProperty("ip", "");
		}
		if (mc.getConnection() != null) {
			data.addProperty("brand", String.valueOf(mc.getConnection().serverBrand()));
		}
		return data;
	}

	private void scanAndEvaluate(AutoRainloveConfig cfg) {
		TeamState newState = teamDetector.scan(mc, chatDead);
		state = newState;
		// 目标服务器（BedWars1058）只认系统消息里的“你的床被……破坏了！”，侧边栏只采集不参与判定，
		// 避免侧边栏样式/颜色代码变化造成误锁存。其他服务器手动强制启用时仍用侧边栏兜底。
		if (!targetServer) {
			bedDetector.scanSidebar(mc.level, state.teamPrefix);
		}
		// 非目标服务器允许用 Tab 实时存活状态纠正聊天标记；
		// 目标服务器反过来：只看系统消息确认的终结死亡，不被 Tab 延迟影响。
		if (!targetServer) {
			chatDead.removeAll(state.aliveTeammates);
		}
		reconcilePendingRespawns(state);
		if (targetServer) {
			applyTargetFinalDeaths(state);
		}

		if (!state.valid()) {
			if (noTeamSinceTick < 0) {
				noTeamSinceTick = tickCounter;
			}
			if (tickCounter - noTeamSinceTick >= cfg.teamLostResetTicks && hasRoundData()) {
				resetRound("自己退出对局（队伍数据消失）");
			}
		} else {
			noTeamSinceTick = -1;
		}
		evaluateCondition(cfg);
	}

	private boolean hasRoundData() {
		return teamDetector.hasRoster() || bedDetector.isBedGone() || !chatDead.isEmpty() || !pendingRespawns.isEmpty() || music.isPlaying();
	}

	/**
	 * 处理“暂时消失但可能还在等待重生”的队友：
	 * 床还活着时被击杀会记录 pending；在重生窗口内即使 Tab 里看不到，也不能当成已淘汰。
	 */
	private void reconcilePendingRespawns(TeamState st) {
		for (String alive : st.aliveTeammates) {
			pendingRespawns.remove(alive);
		}
		for (String spectator : st.spectatorTeammates) {
			pendingRespawns.remove(spectator);
		}
		for (String dead : st.chatDeadTeammates) {
			pendingRespawns.remove(dead);
		}
		Iterator<Map.Entry<String, Long>> iterator = pendingRespawns.entrySet().iterator();
		while (iterator.hasNext()) {
			Map.Entry<String, Long> entry = iterator.next();
			if (tickCounter - entry.getValue() > RESPAWN_PENDING_TICKS) {
				iterator.remove();
			}
		}
		movePending(st.offlineTeammates, st.pendingRespawnTeammates);
		movePending(st.unknownTeammates, st.pendingRespawnTeammates);
	}

	private void movePending(List<String> source, List<String> target) {
		Iterator<String> iterator = source.iterator();
		while (iterator.hasNext()) {
			String name = iterator.next();
			if (pendingRespawns.containsKey(name)) {
				iterator.remove();
				target.add(name);
			}
		}
	}

	/** 计分板兜底：读取自己队伍的存活人数（例如 “蓝 蓝队：2 你” → 2）。读不到返回 -1。 */
	private int readOwnTeamAliveCount(TeamState st) {
		if (mc.level == null) {
			return -1;
		}
		Scoreboard scoreboard = mc.level.getScoreboard();
		Objective sidebar = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
		if (sidebar == null) {
			return -1;
		}
		String rawName = st.teamName == null || st.teamName.isEmpty() ? st.teamPrefix : st.teamName;
		String label = sidebarPlain(rawName);
		if (label.isEmpty()) {
			return -1;
		}
		Pattern countPattern = Pattern.compile(Pattern.quote(label) + "\\s*[：:]\\s*(\\d{1,2})(?:\\D|$)");
		for (PlayerScoreEntry entry : scoreboard.listPlayerScores(sidebar)) {
			String line = sidebarPlain(BedWarsDetector.renderSidebarLine(scoreboard, entry));
			Matcher matcher = countPattern.matcher(line);
			if (matcher.find()) {
				return Integer.parseInt(matcher.group(1));
			}
		}
		return -1;
	}

	private static String sidebarPlain(String text) {
		if (text == null) {
			return "";
		}
		String clean = text.replaceAll("(?i)§[0-9a-fk-or]", "").trim();
		if (clean.length() > 2 && ((clean.startsWith("[") && clean.endsWith("]")) || (clean.startsWith("【") && clean.endsWith("】")))) {
			clean = clean.substring(1, clean.length() - 1).trim();
		}
		return clean;
	}

	/** 目标服务器：系统消息确认终结死亡后，即使 Tab 状态尚未更新，也立即按淘汰处理。 */
	private void applyTargetFinalDeaths(TeamState st) {
		for (String member : chatDead) {
			if (member.equalsIgnoreCase(st.selfName)) {
				continue;
			}
			st.aliveTeammates.remove(member);
			st.spectatorTeammates.remove(member);
			st.offlineTeammates.remove(member);
			st.unknownTeammates.remove(member);
			st.pendingRespawnTeammates.remove(member);
			if (!st.chatDeadTeammates.contains(member)) {
				st.chatDeadTeammates.add(member);
			}
		}
	}

	private void evaluateCondition(AutoRainloveConfig cfg) {
		boolean soloTeam = state.soloTeam();
		boolean groupedTeam = state.teamId.startsWith("scoreboard:");
		boolean bedGone = bedDetector.isBedGone();
		// 目标服务器：以系统消息确认队友终结死亡；计分板队伍存活人数作为缺失消息时的兜底。
		// 不使用 Tab：这个服务器的 Tab 更新有延迟，且死亡等待重生时也会短暂消失。
		boolean targetAllTeammatesFinalDead = true;
		List<String> missingFinalDeaths = new ArrayList<>();
		if (targetServer) {
			for (String member : state.roster) {
				if (member.equalsIgnoreCase(state.selfName)) {
					continue;
				}
				if (!chatDead.contains(member)) {
					targetAllTeammatesFinalDead = false;
					missingFinalDeaths.add(member);
				}
			}
		}
		int ownTeamAliveCount = targetServer && groupedTeam && bedGone && state.selfAlive ? readOwnTeamAliveCount(state) : -1;
		boolean targetScoreboardSolo = ownTeamAliveCount == 1;
		boolean targetAllTeammatesOut = targetAllTeammatesFinalDead || targetScoreboardSolo;

		// 以下变量仅用于非目标服务器的通用兜底规则
		boolean teammatesUnknown = !soloTeam && !state.tabReliable && !state.unknownTeammates.isEmpty();
		boolean respawnPending = !state.pendingRespawnTeammates.isEmpty();
		boolean bedRequirementMet = !soloTeam || !cfg.requireBedGoneForSoloTeam || bedGone;

		if (targetServer) {
			// BedWars1058 蓝图：共享队伍前缀 + 己方床已破坏 + 队友全部终结死亡 + 自己存活。
			// 条件只由客户端已收到的系统消息决定，不等待 Tab 更新或重生倒计时。
			rawCondition = state.valid() && state.selfAlive && groupedTeam && bedGone && targetAllTeammatesOut;
		} else {
			rawCondition = state.valid() && state.selfAlive && state.aliveTeammates.isEmpty() && !teammatesUnknown
					&& !respawnPending && bedRequirementMet;
		}

		String reason;
		if (!state.valid()) {
			reason = "未检测到队伍";
		} else if (!state.selfAlive) {
			reason = "自己已阵亡或处于旁观模式";
		} else if (targetServer) {
			if (!groupedTeam) {
				reason = "等待识别起床战争队伍前缀";
			} else if (!bedGone) {
				reason = "目标服务器：需先检测到己方床被破坏";
			} else if (!targetAllTeammatesOut) {
				reason = "等待队友终结死亡：" + String.join(", ", missingFinalDeaths);
			} else if (soloTeam) {
				reason = "1v1/单人队伍且己方床已破坏";
			} else if (targetScoreboardSolo) {
				reason = "己方床已破坏且计分板确认队友全部出局（队伍存活 1）";
			} else {
				reason = "己方床已破坏且队友均已终结死亡";
			}
		} else if (!state.aliveTeammates.isEmpty()) {
			reason = "仍有存活队友：" + state.aliveText();
		} else if (teammatesUnknown) {
			reason = "Tab 列表不可用，无法确认队友状态";
		} else if (respawnPending) {
			reason = "队友可能正在等待重生：" + String.join(", ", state.pendingRespawnTeammates);
		} else if (soloTeam && cfg.requireBedGoneForSoloTeam && !bedGone) {
			reason = "1v1/单人队伍，需先检测到己方床被破坏";
		} else if (soloTeam && bedGone) {
			reason = "1v1/单人队伍且己方床已破坏";
		} else if (state.roster.size() > 1) {
			reason = "队友均已阵亡/旁观/离线";
		} else {
			reason = "队伍仅剩自己";
		}
		conditionReason = reason;

		String key = rawCondition + "|" + reason + "|" + state.source.name() + "|" + state.teamId;
		if (!key.equals(conditionKey)) {
			conditionKey = key;
			JsonObject data = new JsonObject();
			data.addProperty("satisfied", rawCondition);
			data.addProperty("reason", reason);
			data.addProperty("teamSource", state.source.name());
			data.addProperty("teamId", state.teamId);
			data.addProperty("selfAlive", state.selfAlive);
			data.addProperty("soloTeam", soloTeam);
			data.addProperty("bedGone", bedGone);
			data.addProperty("aliveTeammates", String.join(",", state.aliveTeammates));
			data.addProperty("spectatorTeammates", String.join(",", state.spectatorTeammates));
			data.addProperty("offlineTeammates", String.join(",", state.offlineTeammates));
			data.addProperty("unknownTeammates", String.join(",", state.unknownTeammates));
			data.addProperty("pendingRespawnTeammates", String.join(",", state.pendingRespawnTeammates));
			data.addProperty("chatDeadTeammates", String.join(",", state.chatDeadTeammates));
			data.addProperty("finalDeadFromChat", String.join(",", chatDead));
			data.addProperty("targetAllTeammatesFinalDead", targetAllTeammatesFinalDead);
			data.addProperty("ownTeamAliveCount", ownTeamAliveCount);
			data.addProperty("targetScoreboardSolo", targetScoreboardSolo);
			data.addProperty("missingFinalDeaths", String.join(",", missingFinalDeaths));
			data.addProperty("tabReliable", state.tabReliable);
			data.addProperty("targetServer", targetServer);
			data.addProperty("bedwarsGame", bedWarsGame);
			data.addProperty("groupedTeam", groupedTeam);
			DebugLogger.event("condition", (rawCondition ? "残局条件满足：" : "残局条件不满足：") + reason, data);
			if (rawCondition) {
				DebugLogger.info("残局条件满足：" + reason + "（队伍来源：" + state.source.label + "，名单：" + state.roster + "）");
			}
		}
	}

	private void tickMusicDecision(AutoRainloveConfig cfg) {
		int ownPriority = cfg.priority;
		int otherPriority = priorityArbiter.otherActivePriority();
		// 另一个音乐模组正在以更高优先级播放时，本模组让位
		if (music.isPlaying() && otherPriority > ownPriority) {
			confirmTicks = 0;
			retryAtTick = 0;
			music.stop("更高优先级音乐正在播放（对方优先级 " + otherPriority + "）");
			publishPriority();
			return;
		}
		// 另一模组正在以同级或更高优先级播放时，本模组不触发
		if (!music.isPlaying() && otherPriority >= ownPriority && otherPriority >= 0) {
			confirmTicks = 0;
			retryAtTick = 0;
			return;
		}

		boolean allowed = ConfigManager.state().globalEnabled && ConfigManager.state().manualMusicEnabled;
		// 目标服务器不再额外等待：最终击杀消息到达后的下一次扫描即开始播放。
		// 非目标服务器仍按配置的 triggerConfirmTicks 防抖。
		int requiredConfirm = targetServer ? 0 : cfg.triggerConfirmTicks;
		if (!allowed || !rawCondition) {
			confirmTicks = 0;
			retryAtTick = 0;
			if (music.isPlaying()) {
				music.stop(!allowed ? "全局或手动音乐开关已关闭" : "残局条件不再满足：" + conditionReason);
			}
			return;
		}

		if (music.isPlaying()) {
			confirmTicks = requiredConfirm;
			return;
		}
		// 音符盒音量为 0 时原版 SoundEngine 不会启动非 MUSIC 音源，等玩家把滑条调高再自动开始
		if (mc.options.getFinalSoundSourceVolume(net.minecraft.sounds.SoundSource.RECORDS) <= 0.0001F) {
			confirmTicks = requiredConfirm;
			return;
		}
		if (tickCounter < retryAtTick) {
			return;
		}
		confirmTicks++;
		if (confirmTicks < requiredConfirm) {
			return;
		}
		if (music.start(conditionReason)) {
			publishPriority();
			sendTriggerMessage();
		} else {
			retryAtTick = tickCounter + 10;
		}
	}

	/** 把本模组当前是否在播放、以及优先级写入共享状态，供另一个音乐模组判断。 */
	public void publishPriority() {
		priorityArbiter.publish(ConfigManager.get().priority, music.isPlaying());
	}

	public int otherMusicPriority() {
		return priorityArbiter.otherActivePriority();
	}

	private void sendTriggerMessage() {
		String message = ConfigManager.get().triggerMessage;
		if (mc.player == null || message == null || message.isEmpty()) {
			return;
		}
		// 聊天栏提示，方便主人直接看到触发原因；文本可完全由配置控制
		mc.player.displayClientMessage(Component.literal(message), false);
		DebugLogger.event("trigger_message", "已显示触发提示文本");
	}

	/** 服务器系统消息（含 actionbar）。返回无需返回值，扫描会尽快安排。 */
	public void onGameMessage(String text, boolean overlay) {
		if (!policyEnabled || text == null || text.isEmpty()) {
			return;
		}
		boolean bedNewlyGone = bedDetector.onGameMessage(text);
		if (bedNewlyGone) {
			scanRequested = true;
		}
		// 床还活着时，队友死亡只记录“等待重生”，不能当成最终阵亡；
		// 床已破坏后的死亡消息才作为最终阵亡加速判断。
		if (!overlay && noteTeammateDeath(text, bedDetector.isBedGone())) {
			scanRequested = true;
		}
	}

	private boolean noteTeammateDeath(String text, boolean finalPhase) {
		if (deathPatterns.isEmpty() || state.roster.isEmpty()) {
			return false;
		}
		boolean matched = false;
		for (Pattern pattern : deathPatterns) {
			if (!pattern.matcher(text).find()) {
				continue;
			}
			for (String member : state.roster) {
				if (member.equalsIgnoreCase(state.selfName) || chatDead.contains(member)) {
					continue;
				}
				if (!isDeathVictim(text, member)) {
					continue;
				}
				JsonObject data = new JsonObject();
				data.addProperty("member", member);
				data.addProperty("line", text);
				if (finalPhase) {
					chatDead.add(member);
					pendingRespawns.remove(member);
					DebugLogger.event("teammate_death_chat", "从系统消息识别到队友最终阵亡：" + member, data);
				} else {
					// 床还在时的死亡会在几秒后重生，先标记为等待重生，避免误触发
					Long previous = pendingRespawns.put(member, tickCounter);
					if (previous == null) {
						DebugLogger.event("teammate_death_pending", "队友阵亡，可能等待重生：" + member, data);
					}
				}
				matched = true;
			}
			break;
		}
		return matched;
	}

	/**
	 * 判断系统消息里的“死者”是不是指定队友。
	 * 只认消息开头的玩家名，避免把“A被队友B击杀”里的击杀者 B 误当成阵亡者。
	 */
	private static boolean isDeathVictim(String text, String member) {
		String clean = text.replaceAll("(?i)§[0-9a-fk-or]", "").trim();
		if (clean.length() <= member.length() || !clean.regionMatches(true, 0, member, 0, member.length())) {
			return false;
		}
		char next = clean.charAt(member.length());
		return !(Character.isLetterOrDigit(next) || next == '_');
	}

	public void resetRound(String reason) {
		boolean hadState = teamDetector.hasRoster() || bedDetector.isBedGone() || !chatDead.isEmpty() || !pendingRespawns.isEmpty() || state.valid() || music.isPlaying();
		music.stop(reason);
		teamDetector.clear();
		bedDetector.reset();
		chatDead.clear();
		pendingRespawns.clear();
		confirmTicks = 0;
		noTeamSinceTick = -1;
		retryAtTick = 0;
		rawCondition = false;
		conditionReason = "本轮已重置：" + reason;
		conditionKey = "";
		state = new TeamState();
		scanRequested = true;
		lastScanTick = tickCounter - ConfigManager.get().scanIntervalTicks;
		JsonObject data = new JsonObject();
		data.addProperty("reason", reason);
		DebugLogger.event("round_reset", "本轮重置：" + reason, data);
		if (hadState) {
			DebugLogger.info("本轮重置：" + reason);
		}
	}

	// ===== 指令/按键控制 =====

	public void setGlobalEnabled(boolean enabled) {
		ConfigManager.state().globalEnabled = enabled;
		ConfigManager.saveState();
		JsonObject data = new JsonObject();
		data.addProperty("enabled", enabled);
		DebugLogger.event("global_toggle", "全局功能已" + (enabled ? "开启" : "关闭"), data);
		if (!enabled) {
			confirmTicks = 0;
			music.stop("全局功能已关闭");
		} else {
			scanRequested = true;
		}
	}

	/**
	 * 手动按键：
	 * - 在目标服务器上：只切换音乐开关，不会绕过“起床战争环境”自动策略。
	 * - 在非目标服务器上：切换本次服务器会话的强制启用；启用时同时打开音乐开关。
	 */
	public String handleManualKey() {
		if (targetServer) {
			boolean enabled = toggleManualMusic();
			String suffix = !policyEnabled ? "（当前不在起床战争对局，自动待机）" : (!globalEnabled() ? "（全局功能已关闭）" : "");
			return "【雨爱】音乐手动开关：" + (enabled ? "开启" : "关闭") + suffix;
		}

		serverOverrideEnabled = !serverOverrideEnabled;
		if (serverOverrideEnabled) {
			// 手动打开时确保音乐没有被之前的静音设置挡住
			if (!ConfigManager.state().manualMusicEnabled) {
				ConfigManager.state().manualMusicEnabled = true;
				ConfigManager.saveState();
			}
		} else {
			confirmTicks = 0;
			music.stop("关闭非适配服务器手动启用");
		}
		JsonObject data = new JsonObject();
		data.addProperty("enabled", serverOverrideEnabled);
		DebugLogger.event("server_override", "非适配服务器手动启用：" + (serverOverrideEnabled ? "开启" : "关闭"), data);
		DebugLogger.info("非适配服务器手动启用：" + (serverOverrideEnabled ? "开启" : "关闭"));
		String suffix = !globalEnabled() ? "（全局功能已关闭）" : "";
		return serverOverrideEnabled
				? "【雨爱】非适配服务器：已手动强制启用" + suffix
				: "【雨爱】非适配服务器：已关闭手动启用，恢复自动关闭";
	}

	private boolean toggleManualMusic() {
		boolean enabled = !ConfigManager.state().manualMusicEnabled;
		ConfigManager.state().manualMusicEnabled = enabled;
		ConfigManager.saveState();
		JsonObject data = new JsonObject();
		data.addProperty("enabled", enabled);
		DebugLogger.event("manual_toggle", "手动音乐开关：" + (enabled ? "开启" : "关闭"), data);
		if (!enabled) {
			confirmTicks = 0;
			music.stop("手动关闭音乐");
		} else {
			// 条件已经成立时，打开手动开关可以直接进入播放
			confirmTicks = ConfigManager.get().triggerConfirmTicks;
			scanRequested = true;
		}
		return enabled;
	}

	public void reloadConfig() {
		ConfigManager.reload();
		teamDetector.reloadPatterns();
		bedDetector.reloadPatterns();
		compileDeathPatterns();
		compileTargetPatterns();
		CustomAudioPack.sync(mc);
		if (music.isPlaying()) {
			music.stop("配置已重载，重新判定");
		}
		confirmTicks = 0;
		scanRequested = true;
		lastPolicyEnabled = null;
		DebugLogger.info("配置与判定规则已重载");
		DebugLogger.event("config_reload", "配置与判定规则已重载");
	}

	// ===== 只读状态 =====

	public TeamState state() {
		return state;
	}

	public BedWarsDetector bedDetector() {
		return bedDetector;
	}

	public MusicController music() {
		return music;
	}

	public boolean rawCondition() {
		return rawCondition;
	}

	public String conditionReason() {
		return conditionReason;
	}

	public boolean globalEnabled() {
		return ConfigManager.state().globalEnabled;
	}

	public boolean manualMusicEnabled() {
		return ConfigManager.state().manualMusicEnabled;
	}

	public boolean policyEnabled() {
		return policyEnabled;
	}

	public String policyReason() {
		return policyReason;
	}

	public boolean targetServer() {
		return targetServer;
	}

	public boolean serverOverrideEnabled() {
		return serverOverrideEnabled;
	}

	/** 给指令反馈用的策略说明；策略正常时返回空串。 */
	public String policyNote() {
		if (policyEnabled) {
			return "";
		}
		if (targetServer) {
			return "当前自动待机：" + policyReason + "。";
		}
		return "当前非适配服务器，已自动关闭；按手动键可临时强制启用。";
	}

	public Set<String> chatDeadSnapshot() {
		return Set.copyOf(chatDead);
	}

	public boolean inWorld() {
		return inWorld;
	}

	public String statusText() {
		StringBuilder sb = new StringBuilder();
		sb.append("【残局自动播放雨爱】版本 ").append(BuildInfo.version()).append(BuildInfo.isDev() ? "（开发版）" : "（发布版）").append('\n');
		sb.append("全局功能：").append(globalEnabled() ? "开启" : "关闭");
		sb.append("；手动音乐开关：").append(manualMusicEnabled() ? "开启" : "关闭");
		sb.append("；当前音乐：").append(music.isPlaying() ? "播放中" : "未播放").append('\n');
		sb.append("音乐优先级：").append(ConfigManager.get().priority).append("；另一音乐模组活动优先级：")
				.append(priorityArbiter.otherActivePriority() < 0 ? "无" : priorityArbiter.otherActivePriority()).append((char) 10);
		sb.append("服务器适配：").append(policyReason);
		sb.append("；目标服务器：").append(targetServer ? "是" : "否");
		if (!targetServer) {
			sb.append("；手动强制启用：").append(serverOverrideEnabled ? "开启" : "关闭");
		}
		sb.append('\n');
		if (!serverIdentity.isEmpty()) {
			sb.append("服务器识别：").append(serverIdentity).append('\n');
		}
		sb.append("运行状态：").append(policyEnabled ? "自动工作" : "自动关闭/待机").append('\n');
		sb.append("残局条件：").append(rawCondition ? "满足" : "不满足").append("（").append(conditionReason).append("）\n");
		sb.append("队伍来源：").append(state.source.label);
		if (!state.teamId.isEmpty()) {
			sb.append("；队伍标识：").append(state.teamId);
		}
		if (!state.teamPrefix.isEmpty()) {
			sb.append("；队伍前缀：").append(state.teamPrefix);
		}
		sb.append('\n');
		sb.append("队伍名单：").append(state.roster.isEmpty() ? "无" : state.rosterText()).append('\n');
		sb.append("存活队友：").append(state.aliveText()).append("；旁观：").append(state.spectatorTeammates.isEmpty() ? "无" : String.join(", ", state.spectatorTeammates));
		sb.append("；等待重生：").append(state.pendingRespawnTeammates.isEmpty() ? "无" : String.join(", ", state.pendingRespawnTeammates));
		sb.append("；聊天阵亡：").append(state.chatDeadTeammates.isEmpty() ? "无" : String.join(", ", state.chatDeadTeammates));
		sb.append("；离线/消失：").append(state.offlineTeammates.isEmpty() ? "无" : String.join(", ", state.offlineTeammates));
		sb.append("；未知：").append(state.unknownTeammates.isEmpty() ? "无" : String.join(", ", state.unknownTeammates));
		sb.append("；Tab 可用：").append(state.tabReliable ? "是" : "否").append('\n');
		sb.append("己方床：").append(bedDetector.isBedGone() ? "已破坏（" + bedDetector.evidence() + "）" : "未检测到破坏").append('\n');
		sb.append("自身状态：").append(state.selfAlive ? "存活" : "阵亡/旁观").append("（").append(state.selfGameMode).append("）\n");
		sb.append("音量：").append(music.volumeText()).append('\n');
		sb.append("音乐资源：内置").append(music.isEventAvailable(MusicController.BUILTIN_EVENT) ? "已就绪" : "未就绪");
		sb.append("；自定义").append(music.isEventAvailable(CustomAudioPack.CUSTOM_EVENT) ? "已就绪" : "未就绪").append('\n');
		String custom = ConfigManager.get().customAudioFile;
		sb.append("自定义音频：").append(custom.isBlank() ? "未设置（内置）" : (CustomAudioPack.isApplied() ? "已启用：" : "已配置但未生效：") + custom).append('\n');
		if (BuildInfo.isDev()) {
			sb.append("调试采集：").append(policyEnabled ? "开启" : "已暂停（自动关闭）");
			sb.append("；日志目录：").append(DebugLogger.textLogPath() == null ? "未创建" : DebugLogger.textLogPath().getParent());
		} else {
			sb.append("调试采集：发布版已禁用");
		}
		return sb.toString();
	}
}
