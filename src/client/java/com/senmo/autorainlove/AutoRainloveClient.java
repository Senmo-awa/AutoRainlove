package com.senmo.autorainlove;

import com.mojang.blaze3d.platform.InputConstants;
import com.senmo.autorainlove.command.YuaiCommand;
import com.senmo.autorainlove.config.ConfigManager;
import com.senmo.autorainlove.debug.DebugLogger;
import com.senmo.autorainlove.debug.DevDataCollector;
import com.senmo.autorainlove.logic.AutoRainloveEngine;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 客户端入口。模组只运行在客户端，对服务器完全透明。 */
public final class AutoRainloveClient implements ClientModInitializer {
	public static final String MOD_ID = "autorainlove";
	public static final String DISPLAY_NAME = "残局自动播放雨爱";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static AutoRainloveEngine engine;
	private static DevDataCollector collector;
	private static KeyMapping manualToggleKey;

	@Override
	public void onInitializeClient() {
		ConfigManager.init(FabricLoader.getInstance().getGameDir());
		DebugLogger.init(FabricLoader.getInstance().getGameDir());
		Minecraft mc = Minecraft.getInstance();
		engine = new AutoRainloveEngine(mc);
		if (BuildInfo.isDev()) {
			collector = new DevDataCollector(mc, engine);
		}
		registerKeyBinding();
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> YuaiCommand.register(dispatcher));
		registerEvents();
		LOGGER.info("[雨爱] 残局自动播放雨爱 {} 初始化完成（{}）", BuildInfo.version(), BuildInfo.isDev() ? "开发版，本地调试采集已启用" : "发布版，不采集数据");
	}

	private static void registerKeyBinding() {
		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
		manualToggleKey = KeyBindingHelper.registerKeyBinding(
				new KeyMapping("key.autorainlove.manual_toggle", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, category));
	}

	private static void registerEvents() {
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (manualToggleKey.consumeClick()) {
				String feedback = engine.handleManualKey();
				if (client.player != null) {
					client.player.displayClientMessage(Component.literal(feedback), true);
				}
			}
			engine.tick();
			engine.publishPriority();
			if (collector != null) {
				collector.tick();
			}
		});

		ClientReceiveMessageEvents.CHAT.register((message, signedMessage, sender, params, receptionTimestamp) ->
				handleMessage(message, false, true));
		ClientReceiveMessageEvents.GAME.register((message, overlay) ->
				handleMessage(message, overlay, false));

		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
			if (engine != null) {
				engine.resetRound("客户端关闭");
			}
			DebugLogger.close();
		});
	}

	private static void handleMessage(Component message, boolean overlay, boolean playerChat) {
		if (engine != null && !playerChat) {
			engine.onGameMessage(message.getString(), overlay);
		}
		if (collector != null) {
			collector.logChat(message, overlay, playerChat);
		}
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	public static AutoRainloveEngine engine() {
		return engine;
	}

	public static DevDataCollector collector() {
		return collector;
	}
}
