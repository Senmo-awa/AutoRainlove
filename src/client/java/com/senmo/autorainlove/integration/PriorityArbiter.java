package com.senmo.autorainlove.integration;

import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ObjectShare;

/**
 * 两个音乐模组之间的优先级协调：通过 Fabric Loader 的 ObjectShare 共享“当前正在播放的音乐优先级”。
 * -1 表示当前没有播放。两个模组互不硬依赖，只按约定的 key 读取 AtomicInteger。
 */
public final class PriorityArbiter {
	public static final String AUTORAINLOVE_KEY = "autorainlove:active_priority";
	public static final String HITSPEAKER_KEY = "hitspeaker:active_priority";

	private final String ownKey;
	private final String otherKey;
	private AtomicInteger ownActive = new AtomicInteger(-1);

	public PriorityArbiter(String ownKey, String otherKey) {
		this.ownKey = ownKey;
		this.otherKey = otherKey;
		ObjectShare share = FabricLoader.getInstance().getObjectShare();
		Object previous = share.putIfAbsent(ownKey, ownActive);
		if (previous instanceof AtomicInteger existing) {
			ownActive = existing;
		}
	}

	public int otherActivePriority() {
		Object value = FabricLoader.getInstance().getObjectShare().get(otherKey);
		return value instanceof AtomicInteger active ? active.get() : -1;
	}

	public void publish(int priority, boolean active) {
		ownActive.set(active ? Math.max(0, priority) : -1);
	}

	public String ownKey() {
		return ownKey;
	}
}
