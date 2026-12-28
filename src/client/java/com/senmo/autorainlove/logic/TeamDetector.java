package com.senmo.autorainlove.logic;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.senmo.autorainlove.config.AutoRainloveConfig;
import com.senmo.autorainlove.config.ConfigManager;
import com.senmo.autorainlove.debug.DebugLogger;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

/**
 * 队伍检测。优先用原版 Scoreboard Team（插件队伍通常也会走这个数据），否则按 Tab 名字前缀兜底。
 * 本轮已见过的成员会累计在 roster 中，这样队友退出/阵亡后仍能知道原本的队伍人数。
 */
public final class TeamDetector {
	private final Set<String> roster = new LinkedHashSet<>();
	private String rosterTeamId = "";
	private TeamState.Source rosterSource = TeamState.Source.NONE;
	private List<Pattern> ignoredPrefixPatterns = List.of();

	public TeamDetector() {
		reloadPatterns();
	}

	public void reloadPatterns() {
		AutoRainloveConfig cfg = ConfigManager.get();
		List<Pattern> compiled = new ArrayList<>();
		for (String raw : cfg.ignoredPrefixPatterns) {
			try {
				compiled.add(Pattern.compile(raw));
			} catch (PatternSyntaxException e) {
				DebugLogger.warn("ignoredPrefixPatterns 中存在无效正则：" + raw);
			}
		}
		ignoredPrefixPatterns = compiled;
	}

	public void clear() {
		roster.clear();
		rosterTeamId = "";
		rosterSource = TeamState.Source.NONE;
	}

	public boolean hasRoster() {
		return !roster.isEmpty();
	}

	public TeamState scan(Minecraft mc, Set<String> chatDeadNames) {
		TeamState state = new TeamState();
		if (mc.level == null || mc.player == null || mc.getConnection() == null) {
			state.selfAlive = false;
			return state;
		}

		ClientPacketListener connection = mc.getConnection();
		Scoreboard scoreboard = mc.level.getScoreboard();
		String selfName = mc.player.getScoreboardName();
		state.selfName = selfName;
		state.selfAlive = !mc.player.isSpectator() && !mc.player.isDeadOrDying();
		GameType selfMode = mc.gameMode != null ? mc.gameMode.getPlayerMode() : mc.player.gameMode();
		state.selfGameMode = selfMode == null ? "未知" : selfMode.name();

		AutoRainloveConfig cfg = ConfigManager.get();
		// 自己不在在线玩家列表 / Tab 中被隐藏时，缺失的队友不能直接当作已离开
		boolean tabReliable = isSelfListed(connection, selfName);
		state.tabReliable = tabReliable;
		TeamState.Source source = TeamState.Source.NONE;
		String teamId = "";
		String teamName = "";
		String teamPrefix = "";
		Set<String> currentMembers = new LinkedHashSet<>();

		if (cfg.vanillaTeamEnabled) {
			PlayerTeam team = scoreboard.getPlayersTeam(selfName);
			if (team != null) {
				// 有些服务器（如 BedWars1058）会为每个玩家单独建一个计分板 Team，只拿它做前缀/排序，
				// 真正同队玩家共享同一个团队前缀（如 [绿队]）。因此优先按“共享前缀”合并同队。
				String label = teamPrefixLabel(team);
				if (label != null) {
					source = TeamState.Source.VANILLA_TEAM;
					teamId = "scoreboard:" + label;
					teamName = label;
					teamPrefix = label;
					for (PlayerTeam candidate : scoreboard.getPlayerTeams()) {
						if (label.equals(teamPrefixLabel(candidate))) {
							currentMembers.addAll(candidate.getPlayers());
						}
					}
					currentMembers.addAll(team.getPlayers());
					currentMembers.add(selfName);
				} else {
					source = TeamState.Source.VANILLA_TEAM;
					teamId = "vanilla:" + team.getName();
					teamName = team.getDisplayName().getString();
					currentMembers.addAll(team.getPlayers());
					currentMembers.add(selfName);
				}
			}
		}

		// Tab 被隐藏时前缀兜底既不可靠，也无法知道原队伍人数，直接跳过
		if (source == TeamState.Source.NONE && cfg.prefixTeamEnabled && tabReliable) {
			List<PrefixPlayer> prefixPlayers = collectPrefixPlayers(mc);
			String selfPrefix = null;
			for (PrefixPlayer prefixPlayer : prefixPlayers) {
				if (prefixPlayer.name.equalsIgnoreCase(selfName) && prefixPlayer.prefix != null) {
					selfPrefix = prefixPlayer.prefix;
					break;
				}
			}
			if (selfPrefix != null) {
				source = TeamState.Source.PREFIX;
				teamId = "prefix:" + selfPrefix;
				teamName = selfPrefix;
				teamPrefix = selfPrefix;
				for (PrefixPlayer prefixPlayer : prefixPlayers) {
					if (selfPrefix.equals(prefixPlayer.prefix)) {
						currentMembers.add(prefixPlayer.name);
					}
				}
				currentMembers.add(selfName);
			}
		}

		if (source != TeamState.Source.NONE) {
			if (!teamId.equals(rosterTeamId) || source != rosterSource) {
				String oldId = rosterTeamId;
				roster.clear();
				rosterTeamId = teamId;
				rosterSource = source;
				JsonObject data = new JsonObject();
				data.addProperty("oldTeam", oldId);
				data.addProperty("newTeam", teamId);
				data.addProperty("source", source.name());
				DebugLogger.event("team_changed", "队伍切换：" + oldId + " -> " + teamId + "（" + source.label + "）", data);
			}
			int before = roster.size();
			roster.addAll(currentMembers);
			roster.add(selfName);
			if (roster.size() != before) {
				JsonObject data = new JsonObject();
				data.addProperty("team", teamId);
				data.addProperty("added", roster.size() - before);
				data.addProperty("roster", String.join(",", roster));
				DebugLogger.event("team_roster", "队伍名单更新：" + roster, data);
			}
			state.source = source;
			state.teamId = teamId;
			state.teamName = teamName;
			state.teamPrefix = teamPrefix;
		}

		state.roster.addAll(roster);

		for (String member : roster) {
			if (member.equalsIgnoreCase(selfName)) {
				continue;
			}
			PlayerInfo info = findPlayerInfo(connection, member);
			if (info == null) {
				if (chatDeadNames.contains(member)) {
					state.chatDeadTeammates.add(member);
				} else if (tabReliable) {
					state.offlineTeammates.add(member);
				} else {
					state.unknownTeammates.add(member);
				}
			} else if (info.getGameMode() == GameType.SPECTATOR) {
				if (chatDeadNames.contains(member)) {
					state.chatDeadTeammates.add(member);
				} else {
					state.spectatorTeammates.add(member);
				}
			} else {
				// 玩家在 Tab 中重新显示为存活/其他非旁观模式时，以服务器的实时状态为准
				state.aliveTeammates.add(member);
			}
		}
		return state;
	}

	private List<PrefixPlayer> collectPrefixPlayers(Minecraft mc) {
		List<PrefixPlayer> result = new ArrayList<>();
		ClientPacketListener connection = mc.getConnection();
		if (connection == null) {
			return result;
		}
		for (PlayerInfo info : connection.getOnlinePlayers()) {
			String name = info.getProfile().name();
			String display = displayText(info);
			String prefix = extractTeamPrefix(display);
			result.add(new PrefixPlayer(name, prefix));
		}
		return result;
	}

	private static boolean isSelfListed(ClientPacketListener connection, String selfName) {
		for (PlayerInfo info : connection.getOnlinePlayers()) {
			if (info.getProfile().name().equalsIgnoreCase(selfName)) {
				return true;
			}
		}
		return false;
	}

	private String displayText(PlayerInfo info) {
		Component display = info.getTabListDisplayName();
		if (display != null) {
			return display.getString();
		}
		return info.getProfile().name();
	}

	/** 取计分板 Team 的玩家前缀作为队伍标签；空白、只有称号标签时返回 null。 */
	private String teamPrefixLabel(PlayerTeam team) {
		String cleaned = stripFormatting(team.getPlayerPrefix().getString()).trim();
		if (cleaned.isEmpty()) {
			return null;
		}
		String tag = extractTeamPrefix(cleaned);
		String label = tag != null ? tag : cleaned;
		return isIgnoredPrefix(label) ? null : label;
	}

	private static String stripFormatting(String text) {
		return text.replaceAll("(?i)§[0-9a-fk-or]", "");
	}

	/** 取玩家名开头的方括号标签，去掉称号标签后，最后一个标签作为队伍前缀。 */
	String extractTeamPrefix(String display) {
		if (display == null) {
			return null;
		}
		List<String> tags = new ArrayList<>();
		int i = 0;
		while (i < display.length()) {
			while (i < display.length() && Character.isWhitespace(display.charAt(i))) {
				i++;
			}
			if (i >= display.length()) {
				break;
			}
			char open = display.charAt(i);
			char close = switch (open) {
				case '[' -> ']';
				case '【' -> '】';
				case '<' -> '>';
				case '「' -> '」';
				default -> 0;
			};
			if (close == 0) {
				break;
			}
			int end = display.indexOf(close, i + 1);
			if (end < 0) {
				break;
			}
			tags.add(display.substring(i, end + 1));
			i = end + 1;
		}
		String prefix = null;
		for (String tag : tags) {
			if (!isIgnoredPrefix(tag)) {
				prefix = tag;
			}
		}
		return prefix;
	}

	private boolean isIgnoredPrefix(String tag) {
		for (Pattern pattern : ignoredPrefixPatterns) {
			if (pattern.matcher(tag).matches()) {
				return true;
			}
		}
		return false;
	}

	private PlayerInfo findPlayerInfo(ClientPacketListener connection, String name) {
		PlayerInfo info = connection.getPlayerInfo(name);
		if (info != null) {
			return info;
		}
		for (PlayerInfo candidate : connection.getOnlinePlayers()) {
			if (candidate.getProfile().name().equalsIgnoreCase(name)) {
				return candidate;
			}
		}
		return null;
	}

	private record PrefixPlayer(String name, String prefix) {
	}
}
