package com.senmo.autorainlove.logic;

import com.google.gson.JsonObject;
import com.senmo.autorainlove.config.AutoRainloveConfig;
import com.senmo.autorainlove.config.ConfigManager;
import com.senmo.autorainlove.debug.DebugLogger;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

/** 从服务器系统消息和侧边栏里寻找“己方床被破坏”的迹象。找到后本轮锁存。 */
public final class BedWarsDetector {
	private static final String[] ENEMY_WORDS = {"敌方", "对方", "其他队", "敌人", "敌队", "enemy", "other team", "others"};
	private static final String[] OTHER_TEAM_WORDS = {"红队", "蓝队", "绿队", "黄队", "青队", "紫队", "粉队", "橙队", "白队", "灰队", "黑队", "team"};

	private boolean bedGone;
	private String evidence = "";
	private List<Pattern> chatPatterns = List.of();
	private List<Pattern> sidebarPatterns = List.of();

	public BedWarsDetector() {
		reloadPatterns();
	}

	public void reloadPatterns() {
		AutoRainloveConfig cfg = ConfigManager.get();
		chatPatterns = compile(cfg.bedGoneChatPatterns, "bedGoneChatPatterns");
		sidebarPatterns = compile(cfg.bedGoneSidebarPatterns, "bedGoneSidebarPatterns");
	}

	private static List<Pattern> compile(List<String> rawList, String field) {
		List<Pattern> result = new ArrayList<>();
		for (String raw : rawList) {
			try {
				result.add(Pattern.compile(raw));
			} catch (PatternSyntaxException e) {
				DebugLogger.warn(field + " 中存在无效正则：" + raw);
			}
		}
		return result;
	}

	public boolean isBedGone() {
		return bedGone;
	}

	public String evidence() {
		return evidence;
	}

	public void reset() {
		if (bedGone) {
			DebugLogger.event("bed_reset", "床状态重置，准备下一轮");
		}
		bedGone = false;
		evidence = "";
	}

	/** 处理服务器系统消息（包括聊天栏与 actionbar），返回是否刚刚识别到床被破坏。 */
	public boolean onGameMessage(String text) {
		if (bedGone || text == null || text.isEmpty()) {
			return false;
		}
		for (Pattern pattern : chatPatterns) {
			if (pattern.matcher(text).find()) {
				markGone("系统消息", text, pattern.pattern());
				return true;
			}
		}
		return false;
	}

	/**
	 * 扫描侧边栏当前行，识别己方床状态。计分板侧边栏常把真正显示的文字放在 Team 前缀里，
	 * 所以这里需要按 Team 格式化后的整行来判断。ownTeamPrefix 是己方队伍前缀（如 [绿队]）。
	 */
	public boolean scanSidebar(ClientLevel level, String ownTeamPrefix) {
		if (bedGone || level == null || sidebarPatterns.isEmpty()) {
			return false;
		}
		Scoreboard scoreboard = level.getScoreboard();
		Objective sidebar = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
		if (sidebar == null) {
			return false;
		}
		String ownLabel = simpleLabel(ownTeamPrefix);
		for (PlayerScoreEntry entry : scoreboard.listPlayerScores(sidebar)) {
			// §颜色代码里的数字（例如 §7）不能参与判断，否则 “✓ 你§7” 会被数字规则误判
			String line = stripFormatting(renderSidebarLine(scoreboard, entry));
			boolean ownLine = (ownLabel != null && line.contains(ownLabel)) || line.contains("你");
			if (!ownLine) {
				// 其他队伍的床状态不能当成自己的；带“你”的行已经在上面作为己方行处理
				if (isEnemyLine(line) || containsOtherTeamWord(line)) {
					continue;
				}
			}
			for (Pattern pattern : sidebarPatterns) {
				if (pattern.matcher(line).find()) {
					markGone("侧边栏", line, pattern.pattern());
					return true;
				}
			}
		}
		return false;
	}

	/** 把侧边栏分数项还原成玩家实际看到的一行（Team 前缀 + 显示名 + 后缀）。 */
	public static String renderSidebarLine(Scoreboard scoreboard, PlayerScoreEntry entry) {
		PlayerTeam team = scoreboard.getPlayersTeam(entry.owner());
		if (team != null) {
			return team.getFormattedName(entry.ownerName()).getString();
		}
		return entry.ownerName().getString();
	}

	private static String stripFormatting(String text) {
		return text.replaceAll("(?i)§[0-9a-fk-or]", "");
	}

	private static String simpleLabel(String teamPrefix) {
		if (teamPrefix == null) {
			return null;
		}
		String label = stripFormatting(teamPrefix).trim();
		if (label.startsWith("[") && label.endsWith("]")) {
			label = label.substring(1, label.length() - 1).trim();
		} else if (label.startsWith("【") && label.endsWith("】")) {
			label = label.substring(1, label.length() - 1).trim();
		}
		return label.isEmpty() ? null : label;
	}

	private static boolean isEnemyLine(String line) {
		String lower = line.toLowerCase(Locale.ROOT);
		for (String word : ENEMY_WORDS) {
			if (lower.contains(word)) {
				return true;
			}
		}
		return false;
	}

	private static boolean containsOtherTeamWord(String line) {
		String lower = line.toLowerCase(Locale.ROOT);
		for (String word : OTHER_TEAM_WORDS) {
			if (lower.contains(word)) {
				return true;
			}
		}
		return false;
	}

	private void markGone(String source, String line, String pattern) {
		bedGone = true;
		evidence = source + "：" + line;
		JsonObject data = new JsonObject();
		data.addProperty("source", source);
		data.addProperty("line", line);
		data.addProperty("pattern", pattern);
		DebugLogger.event("bed_gone", "识别到己方床被破坏（" + source + "）：" + line, data);
		DebugLogger.info("检测到己方床已被破坏：" + line);
	}
}
