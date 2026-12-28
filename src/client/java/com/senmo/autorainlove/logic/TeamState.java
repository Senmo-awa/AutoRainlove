package com.senmo.autorainlove.logic;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 一次扫描得到的队伍快照。 */
public final class TeamState {
	public enum Source {
		NONE("未检测到队伍"),
		VANILLA_TEAM("原版 Team"),
		PREFIX("玩家前缀兜底");

		public final String label;

		Source(String label) {
			this.label = label;
		}
	}

	public Source source = Source.NONE;
	public String teamId = "";
	public String teamName = "";
	/** 当前所在的计分板队伍前缀（去掉颜色代码后的可见标签），用于识别侧边栏里的己方行。 */
	public String teamPrefix = "";
	public String selfName = "";
	public final Set<String> roster = new LinkedHashSet<>();
	public final List<String> aliveTeammates = new ArrayList<>();
	public final List<String> spectatorTeammates = new ArrayList<>();
	public final List<String> offlineTeammates = new ArrayList<>();
	public final List<String> unknownTeammates = new ArrayList<>();
	/** 刚被击杀、可能还在等待重生的队友：此期间不能当成“已淘汰”。 */
	public final List<String> pendingRespawnTeammates = new ArrayList<>();
	public final List<String> chatDeadTeammates = new ArrayList<>();
	/** Tab 列表是否包含自己。部分服务器会隐藏 Tab，此时缺失的玩家不能直接当成已阵亡。 */
	public boolean tabReliable;
	public boolean selfAlive;
	public String selfGameMode = "未知";

	public boolean valid() {
		return source != Source.NONE && !teamId.isEmpty();
	}

	public boolean soloTeam() {
		return roster.size() <= 1;
	}

	public String rosterText() {
		return String.join(", ", roster);
	}

	public String aliveText() {
		return aliveTeammates.isEmpty() ? "无" : String.join(", ", aliveTeammates);
	}
}
