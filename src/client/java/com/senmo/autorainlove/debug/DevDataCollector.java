package com.senmo.autorainlove.debug;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.senmo.autorainlove.BuildInfo;
import com.senmo.autorainlove.audio.CustomAudioPack;
import com.senmo.autorainlove.config.ConfigManager;
import com.senmo.autorainlove.logic.AutoRainloveEngine;
import com.senmo.autorainlove.logic.TeamState;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

/**
 * 仅开发版启用的本地数据采集：记录聊天、Tab、计分板、Team、BossBar、Tab 页眉页脚与每次判定结果。
 * 发布版不会创建这个类，也不会写任何文件。
 */
public final class DevDataCollector {
	private static final Gson PRETTY = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();
	private static final DateTimeFormatter DUMP_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

	private final Minecraft mc;
	private final AutoRainloveEngine engine;
	private boolean active = true;
	private long tickCounter;
	private long lastSnapshotTick = -100000;
	private String lastKey = "";

	public DevDataCollector(Minecraft mc, AutoRainloveEngine engine) {
		this.mc = mc;
		this.engine = engine;
	}

	public boolean isActive() {
		return active;
	}

	public void setActive(boolean active) {
		this.active = active;
	}

	public boolean enabled() {
		// 非适配服务器/非起床战争对局自动关闭时，不采集聊天、Tab、计分板和快照
		return BuildInfo.isDev() && active && ConfigManager.get().devDataCollection && engine.policyEnabled();
	}

	public void logChat(Component message, boolean overlay, boolean playerChat) {
		if (!enabled()) {
			return;
		}
		JsonObject data = new JsonObject();
		data.addProperty("channel", playerChat ? "player" : (overlay ? "actionbar" : "system"));
		data.addProperty("overlay", overlay);
		data.addProperty("text", message.getString());
		data.addProperty("component", message.toString());
		DebugLogger.event("chat", "收到消息", data);
	}

	public void tick() {
		if (!enabled() || mc.level == null || mc.player == null) {
			return;
		}
		tickCounter++;
		String key = currentKey();
		boolean keyChanged = !key.equals(lastKey);
		int interval = ConfigManager.get().devSnapshotIntervalTicks;
		boolean due = tickCounter - lastSnapshotTick >= interval;
		if (due || (keyChanged && tickCounter - lastSnapshotTick >= 20)) {
			lastKey = key;
			lastSnapshotTick = tickCounter;
			snapshot(keyChanged ? "状态变化" : "定时快照");
		}
	}

	private String currentKey() {
		TeamState state = engine.state();
		return state.source + "|" + state.teamId + "|" + state.roster + "|" + state.aliveTeammates + "|" + state.spectatorTeammates
				+ "|" + state.offlineTeammates + "|" + state.unknownTeammates + "|" + state.pendingRespawnTeammates + "|" + state.chatDeadTeammates + "|" + state.selfAlive
				+ "|" + state.tabReliable + "|" + engine.bedDetector().isBedGone() + "|" + engine.rawCondition() + "|" + engine.music().isPlaying()
				+ "|" + engine.chatDeadSnapshot();
	}

	private JsonObject buildSnapshot(String trigger) {
		JsonObject root = new JsonObject();
		root.addProperty("time", LocalDateTime.now().toString());
		root.addProperty("trigger", trigger);
		root.addProperty("version", BuildInfo.version());
		root.addProperty("devBuild", BuildInfo.isDev());

		ClientPacketListener connection = mc.getConnection();
		Scoreboard scoreboard = mc.level.getScoreboard();
		addServer(root, connection);
		addPlayer(root);
		addEngine(root);
		addTab(root, connection, scoreboard);
		addScoreboard(root, scoreboard);
		addBossBars(root);
		addTabHeaderFooter(root);
		return root;
	}

	private void addServer(JsonObject root, ClientPacketListener connection) {
		JsonObject server = new JsonObject();
		ServerData data = mc.getCurrentServer();
		if (data != null) {
			server.addProperty("name", data.name);
			server.addProperty("ip", data.ip);
			server.addProperty("type", data.type() == null ? "" : data.type().name());
			server.addProperty("ping", data.ping);
			server.addProperty("protocol", data.protocol);
		} else {
			server.addProperty("name", "单人/局域网");
		}
		if (connection != null) {
			server.addProperty("brand", String.valueOf(connection.serverBrand()));
			server.addProperty("listedPlayerCount", connection.getListedOnlinePlayers().size());
			server.addProperty("onlinePlayerCount", connection.getOnlinePlayers().size());
		}
		root.add("server", server);
	}

	private void addPlayer(JsonObject root) {
		JsonObject player = new JsonObject();
		player.addProperty("name", mc.player.getScoreboardName());
		player.addProperty("uuid", mc.player.getUUID().toString());
		player.addProperty("x", mc.player.getX());
		player.addProperty("y", mc.player.getY());
		player.addProperty("z", mc.player.getZ());
		player.addProperty("yaw", mc.player.getYRot());
		player.addProperty("pitch", mc.player.getXRot());
		player.addProperty("health", mc.player.getHealth());
		player.addProperty("deadOrDying", mc.player.isDeadOrDying());
		player.addProperty("spectator", mc.player.isSpectator());
		GameType mode = mc.gameMode != null ? mc.gameMode.getPlayerMode() : mc.player.gameMode();
		player.addProperty("gameMode", mode == null ? "未知" : mode.name());
		player.addProperty("dimension", mc.level.dimension().identifier().toString());
		player.addProperty("respawnData", String.valueOf(mc.level.getRespawnData()));
		root.add("player", player);
	}

	private void addEngine(JsonObject root) {
		TeamState state = engine.state();
		JsonObject logic = new JsonObject();
		logic.addProperty("globalEnabled", engine.globalEnabled());
		logic.addProperty("manualMusicEnabled", engine.manualMusicEnabled());
		logic.addProperty("priority", ConfigManager.get().priority);
		logic.addProperty("otherMusicPriority", engine.otherMusicPriority());
		logic.addProperty("targetServer", engine.targetServer());
		logic.addProperty("serverOverrideEnabled", engine.serverOverrideEnabled());
		logic.addProperty("policyEnabled", engine.policyEnabled());
		logic.addProperty("policyReason", engine.policyReason());
		logic.addProperty("musicPlaying", engine.music().isPlaying());
		logic.addProperty("rawCondition", engine.rawCondition());
		logic.addProperty("conditionReason", engine.conditionReason());
		logic.addProperty("teamSource", state.source.name());
		logic.addProperty("teamId", state.teamId);
		logic.addProperty("teamName", state.teamName);
		logic.addProperty("teamPrefix", state.teamPrefix);
		logic.addProperty("roster", String.join(",", state.roster));
		logic.addProperty("aliveTeammates", String.join(",", state.aliveTeammates));
		logic.addProperty("spectatorTeammates", String.join(",", state.spectatorTeammates));
		logic.addProperty("offlineTeammates", String.join(",", state.offlineTeammates));
		logic.addProperty("unknownTeammates", String.join(",", state.unknownTeammates));
		logic.addProperty("pendingRespawnTeammates", String.join(",", state.pendingRespawnTeammates));
		logic.addProperty("chatDeadTeammates", String.join(",", state.chatDeadTeammates));
		logic.addProperty("tabReliable", state.tabReliable);
		logic.addProperty("selfAlive", state.selfAlive);
		logic.addProperty("selfGameMode", state.selfGameMode);
		logic.addProperty("soloTeam", state.soloTeam());
		logic.addProperty("bedGone", engine.bedDetector().isBedGone());
		logic.addProperty("bedEvidence", engine.bedDetector().evidence());
		logic.addProperty("chatDeadSet", String.join(",", engine.chatDeadSnapshot()));
		logic.addProperty("noteBlockVolume", mc.options.getFinalSoundSourceVolume(net.minecraft.sounds.SoundSource.RECORDS));
		logic.addProperty("masterVolume", mc.options.getSoundSourceVolume(net.minecraft.sounds.SoundSource.MASTER));
		logic.addProperty("customAudioFile", ConfigManager.get().customAudioFile);
		logic.addProperty("customAudioApplied", CustomAudioPack.isApplied());
		logic.addProperty("builtinSoundEventLoaded", engine.music().isEventAvailable(com.senmo.autorainlove.audio.MusicController.BUILTIN_EVENT));
		logic.addProperty("customSoundEventLoaded", engine.music().isEventAvailable(CustomAudioPack.CUSTOM_EVENT));
		logic.addProperty("scanIntervalTicks", ConfigManager.get().scanIntervalTicks);
		logic.addProperty("triggerConfirmTicks", ConfigManager.get().triggerConfirmTicks);
		logic.addProperty("requireBedGoneForSoloTeam", ConfigManager.get().requireBedGoneForSoloTeam);
		logic.addProperty("resetOnRespawnPointChange", ConfigManager.get().resetOnRespawnPointChange);
		root.add("logic", logic);
	}

	private void addTab(JsonObject root, ClientPacketListener connection, Scoreboard scoreboard) {
		JsonArray tab = new JsonArray();
		if (connection == null) {
			root.add("tab", tab);
			return;
		}
		Set<UUID> listed = new HashSet<>();
		for (PlayerInfo info : connection.getListedOnlinePlayers()) {
			listed.add(info.getProfile().id());
		}
		for (PlayerInfo info : connection.getOnlinePlayers()) {
			try {
				JsonObject entry = new JsonObject();
				String name = info.getProfile().name();
				entry.addProperty("name", name);
				entry.addProperty("uuid", info.getProfile().id().toString());
				entry.addProperty("listed", listed.contains(info.getProfile().id()));
				entry.addProperty("gameMode", info.getGameMode() == null ? "未知" : info.getGameMode().name());
				entry.addProperty("latency", info.getLatency());
				entry.addProperty("order", info.getTabListOrder());
				Component display = info.getTabListDisplayName();
				entry.addProperty("displayName", display == null ? "" : display.getString());
				PlayerTeam team = scoreboard.getPlayersTeam(name);
				if (team != null) {
					entry.addProperty("team", team.getName());
				}
				tab.add(entry);
			} catch (Exception e) {
				// 单个玩家数据异常不应中断整份快照
			}
		}
		root.add("tab", tab);
	}

	private void addScoreboard(JsonObject root, Scoreboard scoreboard) {
		JsonObject board = new JsonObject();
		JsonArray teams = new JsonArray();
		for (PlayerTeam team : scoreboard.getPlayerTeams()) {
			try {
				JsonObject entry = new JsonObject();
				entry.addProperty("name", team.getName());
				entry.addProperty("displayName", team.getDisplayName().getString());
				entry.addProperty("prefix", team.getPlayerPrefix().getString());
				entry.addProperty("suffix", team.getPlayerSuffix().getString());
				entry.addProperty("color", colorName(team.getColor()));
				entry.addProperty("allowFriendlyFire", team.isAllowFriendlyFire());
				entry.addProperty("seeFriendlyInvisibles", team.canSeeFriendlyInvisibles());
				JsonArray players = new JsonArray();
				for (String player : team.getPlayers()) {
					players.add(player);
				}
				entry.add("players", players);
				teams.add(entry);
			} catch (Exception e) {
				// 忽略单个队伍异常
			}
		}
		board.add("teams", teams);

		Objective sidebar = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
		board.addProperty("sidebarObjective", sidebar == null ? "" : sidebar.getName());
		JsonArray objectives = new JsonArray();
		for (Objective objective : scoreboard.getObjectives()) {
			try {
				JsonObject entry = new JsonObject();
				entry.addProperty("name", objective.getName());
				entry.addProperty("displayName", objective.getDisplayName().getString());
				entry.addProperty("criteria", objective.getCriteria().getName());
				entry.addProperty("renderType", objective.getRenderType().name());
				entry.addProperty("isSidebar", objective == sidebar);
				JsonArray scores = new JsonArray();
				for (PlayerScoreEntry score : scoreboard.listPlayerScores(objective)) {
					JsonObject scoreEntry = new JsonObject();
					scoreEntry.addProperty("owner", score.owner());
					scoreEntry.addProperty("ownerName", score.ownerName().getString());
					scoreEntry.addProperty("value", score.value());
					scoreEntry.addProperty("hidden", score.isHidden());
					scores.add(scoreEntry);
				}
				entry.add("scores", scores);
				objectives.add(entry);
			} catch (Exception e) {
				// 忽略单个计分项异常
			}
		}
		board.add("objectives", objectives);
		JsonArray sidebarLines = new JsonArray();
		if (sidebar != null) {
			for (PlayerScoreEntry score : scoreboard.listPlayerScores(sidebar)) {
				try {
					sidebarLines.add(com.senmo.autorainlove.logic.BedWarsDetector.renderSidebarLine(scoreboard, score));
				} catch (Exception e) {
					// 忽略单行渲染异常
				}
			}
		}
		board.add("sidebarLines", sidebarLines);
		root.add("scoreboard", board);
	}

	private void addBossBars(JsonObject root) {
		JsonArray bars = new JsonArray();
		try {
			Object overlay = getGuiHudPart(mc, "getBossOverlay");
			Object eventsObject = getField(overlay, "events");
			if (eventsObject instanceof Map<?, ?> events) {
				for (Object event : events.values()) {
					JsonObject entry = new JsonObject();
					entry.addProperty("name", String.valueOf(call(event, "getName")));
					entry.addProperty("progress", String.valueOf(call(event, "getProgress")));
					entry.addProperty("color", String.valueOf(call(event, "getColor")));
					entry.addProperty("overlay", String.valueOf(call(event, "getOverlay")));
					entry.addProperty("darkenScreen", String.valueOf(call(event, "isDarkenScreen")));
					entry.addProperty("playMusic", String.valueOf(call(event, "isPlayMusic")));
					entry.addProperty("visible", String.valueOf(call(event, "isVisible")));
					bars.add(entry);
				}
			}
		} catch (Exception e) {
			// BossBar 是可选数据，读取失败不影响其余采集
		}
		root.add("bossBars", bars);
	}

	private void addTabHeaderFooter(JsonObject root) {
		JsonObject tabStyle = new JsonObject();
		try {
			Object tabList = getGuiHudPart(mc, "getTabList");
			Object header = getField(tabList, "header");
			Object footer = getField(tabList, "footer");
			tabStyle.addProperty("header", header instanceof Component component ? component.getString() : "");
			tabStyle.addProperty("footer", footer instanceof Component component ? component.getString() : "");
		} catch (Exception e) {
			tabStyle.addProperty("header", "");
			tabStyle.addProperty("footer", "");
		}
		root.add("tabHeaderFooter", tabStyle);
	}

	/** 26.4 把 BossBar/Tab 移到了 gui.hud，26.1-26.3 仍在 Gui 上；反射兼容两种结构。 */
	private static Object getGuiHudPart(Minecraft mc, String methodName) throws Exception {
		try {
			Field hudField = mc.gui.getClass().getField("hud");
			Object hud = hudField.get(mc.gui);
			return hud.getClass().getMethod(methodName).invoke(hud);
		} catch (NoSuchFieldException e) {
			return mc.gui.getClass().getMethod(methodName).invoke(mc.gui);
		}
	}

	/** 26.1 的 Team.getColor() 返回 ChatFormatting，26.4 返回 Optional&lt;TeamColor&gt;。 */
	private static String colorName(Object value) {
		if (value == null) {
			return "";
		}
		if (value instanceof Enum<?> enumValue) {
			return enumValue.name();
		}
		if (value instanceof java.util.Optional<?> optional) {
			Object inner = optional.orElse(null);
			if (inner instanceof Enum<?> enumValue) {
				return enumValue.name();
			}
			return inner == null ? "" : String.valueOf(inner);
		}
		return String.valueOf(value);
	}

	private static Object getField(Object target, String name) throws Exception {
		Field field = target.getClass().getDeclaredField(name);
		field.setAccessible(true);
		return field.get(target);
	}

	private static Object call(Object target, String methodName) throws Exception {
		Method method = target.getClass().getMethod(methodName);
		method.setAccessible(true);
		return method.invoke(target);
	}

	private void snapshot(String trigger) {
		JsonObject data = buildSnapshot(trigger);
		DebugLogger.event("snapshot", "服务器数据快照（" + trigger + "）", data);
	}

	public Path dumpNow() {
		JsonObject data = buildSnapshot("手动导出");
		Path dir = mc.gameDirectory.toPath().resolve("logs").resolve("autorainlove");
		Path file = dir.resolve("dump-" + LocalDateTime.now().format(DUMP_TIME) + ".json");
		try {
			Files.createDirectories(dir);
			Files.writeString(file, PRETTY.toJson(data), StandardCharsets.UTF_8);
			DebugLogger.event("snapshot_dump", "已手动导出服务器数据快照：" + file);
			return file;
		} catch (Exception e) {
			DebugLogger.error("写快照文件失败", e);
			return null;
		}
	}

	/** 仅用于调试：一次性导出当前快照内容文本。 */
	public String debugSummary() {
		JsonObject data = buildSnapshot("调试摘要");
		JsonElement tab = data.get("tab");
		return "active=" + active + ", version=" + BuildInfo.version() + ", tabEntries=" + (tab == null ? 0 : tab.getAsJsonArray().size());
	}
}
