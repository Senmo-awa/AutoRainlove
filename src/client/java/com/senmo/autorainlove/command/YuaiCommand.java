package com.senmo.autorainlove.command;

import com.mojang.brigadier.CommandDispatcher;
import com.senmo.autorainlove.AutoRainloveClient;
import com.senmo.autorainlove.config.ConfigManager;
import com.senmo.autorainlove.debug.DebugLogger;
import com.senmo.autorainlove.debug.DevDataCollector;
import com.senmo.autorainlove.logic.AutoRainloveEngine;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;

/** 本地客户端指令 /yuai。 */
public final class YuaiCommand {
	private YuaiCommand() {
	}

	public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
		dispatcher.register(ClientCommandManager.literal("yuai")
				.executes(context -> status(context.getSource()))
				.then(ClientCommandManager.literal("on").executes(context -> {
					engine().setGlobalEnabled(true);
					String note = engine().policyNote();
					context.getSource().sendFeedback(Component.literal("【雨爱】全局功能已开启。" + (note.isEmpty() ? "" : note)));
					return 1;
				}))
				.then(ClientCommandManager.literal("off").executes(context -> {
					engine().setGlobalEnabled(false);
					context.getSource().sendFeedback(Component.literal("【雨爱】全局功能已关闭，音乐已停止。"));
					return 1;
				}))
				.then(ClientCommandManager.literal("status").executes(context -> status(context.getSource())))
				.then(ClientCommandManager.literal("reload").executes(context -> {
					engine().reloadConfig();
					context.getSource().sendFeedback(Component.literal("【雨爱】配置与判定规则已重载。"));
					return 1;
				}))
				.then(ClientCommandManager.literal("dump").executes(context -> dump(context.getSource())))
				.then(ClientCommandManager.literal("debug")
						.executes(context -> debugStatus(context.getSource()))
						.then(ClientCommandManager.literal("on").executes(context -> setDebug(context.getSource(), true)))
						.then(ClientCommandManager.literal("off").executes(context -> setDebug(context.getSource(), false)))));
	}

	private static AutoRainloveEngine engine() {
		return AutoRainloveClient.engine();
	}

	private static int status(FabricClientCommandSource source) {
		source.sendFeedback(Component.literal(engine().statusText()));
		return 1;
	}

	private static int dump(FabricClientCommandSource source) {
		DevDataCollector collector = AutoRainloveClient.collector();
		if (collector == null) {
			source.sendError(Component.literal("【雨爱】发布版已禁用调试数据采集，无法导出服务器快照。"));
			return 0;
		}
		// 手动导出用于“打完后回大厅再导出”的排查场景，不受自动关闭策略限制
		Path file = collector.dumpNow();
		if (file == null) {
			source.sendError(Component.literal("【雨爱】导出快照失败，详情见日志。"));
			return 0;
		}
		source.sendFeedback(Component.literal("【雨爱】已导出服务器数据快照：" + file));
		return 1;
	}

	private static int debugStatus(FabricClientCommandSource source) {
		DevDataCollector collector = AutoRainloveClient.collector();
		if (collector == null) {
			source.sendFeedback(Component.literal("【雨爱】发布版已禁用调试数据采集。"));
			return 1;
		}
		boolean collecting = collector.isActive() && ConfigManager.get().devDataCollection && engine().policyEnabled();
		String status;
		if (!engine().policyEnabled()) {
			status = "已暂停（当前环境自动关闭）";
		} else if (!ConfigManager.get().devDataCollection) {
			status = "关闭（配置 devDataCollection=false）";
		} else {
			status = collecting ? "开启" : "关闭（本次会话手动关闭）";
		}
		String text = "【雨爱】开发调试采集：" + status
				+ "；配置项 devDataCollection=" + ConfigManager.get().devDataCollection
				+ "；当前会话日志：" + (DebugLogger.textLogPath() == null ? "未创建" : DebugLogger.textLogPath());
		source.sendFeedback(Component.literal(text));
		return 1;
	}

	private static int setDebug(FabricClientCommandSource source, boolean active) {
		DevDataCollector collector = AutoRainloveClient.collector();
		if (collector == null) {
			source.sendError(Component.literal("【雨爱】发布版已禁用调试数据采集，不能开启。"));
			return 0;
		}
		collector.setActive(active);
		DebugLogger.event("debug_toggle", "调试采集已" + (active ? "开启" : "关闭"));
		String suffix = !ConfigManager.get().devDataCollection && active ? "（注意：配置文件中 devDataCollection 为 false，仍不会采集）" : "";
		if (!engine().policyEnabled() && active) {
			suffix += "（当前环境自动关闭，强制启用或进入适配环境后才开始采集）";
		}
		source.sendFeedback(Component.literal("【雨爱】开发调试采集已" + (active ? "开启" : "关闭") + suffix));
		return 1;
	}
}
