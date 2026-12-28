package com.senmo.autorainlove.audio;

import com.google.gson.JsonObject;
import com.senmo.autorainlove.AutoRainloveClient;
import com.senmo.autorainlove.BuildInfo;
import com.senmo.autorainlove.config.ConfigManager;
import com.senmo.autorainlove.debug.DebugLogger;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

/** 负责开始、停止内置或自定义音乐，并记录音量信息。 */
public final class MusicController {
	public static final Identifier BUILTIN_EVENT = AutoRainloveClient.id("rainlove");
	public static final Identifier CUSTOM_EVENT = CustomAudioPack.CUSTOM_EVENT;

	private final Minecraft mc;
	private RainloveSoundInstance current;
	private long startCount;

	public MusicController(Minecraft mc) {
		this.mc = mc;
	}

	public boolean isPlaying() {
		return current != null && mc.getSoundManager().isActive(current);
	}

	/** 尝试开始播放；成功返回 true。调用方负责判断是否应该播放。 */
	public boolean start(String reason) {
		if (mc.getSoundManager() == null) {
			return false;
		}
		if (current != null) {
			stop(reason + "（重新开始）");
		}

		Identifier eventId = chooseEventId();
		SoundEvent soundEvent = SoundEvent.createVariableRangeEvent(eventId);
		RainloveSoundInstance instance = new RainloveSoundInstance(soundEvent);
		SoundEngine.PlayResult result = mc.getSoundManager().play(instance);
		if (result == SoundEngine.PlayResult.NOT_STARTED) {
			JsonObject data = new JsonObject();
			data.addProperty("event", eventId.toString());
			data.addProperty("reason", reason);
			DebugLogger.event("music_failed", "声音未能启动，稍后重试", data);
			return false;
		}

		current = instance;
		startCount++;
		JsonObject data = new JsonObject();
		data.addProperty("event", eventId.toString());
		data.addProperty("custom", CUSTOM_EVENT.equals(eventId));
		data.addProperty("reason", reason);
		data.addProperty("noteBlockVolume", mc.options.getSoundSourceVolume(SoundSource.RECORDS));
		data.addProperty("finalNoteBlockVolume", mc.options.getFinalSoundSourceVolume(SoundSource.RECORDS));
		data.addProperty("masterVolume", mc.options.getSoundSourceVolume(SoundSource.MASTER));
		data.addProperty("startCount", startCount);
		DebugLogger.event("music_start", "开始循环播放《雨爱》", data);
		DebugLogger.info("开始播放音乐（" + reason + "），音符盒音量=" + percent(mc.options.getFinalSoundSourceVolume(SoundSource.RECORDS)));
		return true;
	}

	public boolean stop(String reason) {
		if (current == null) {
			return false;
		}
		RainloveSoundInstance instance = current;
		current = null;
		instance.stopInstance();
		if (mc.getSoundManager() != null) {
			mc.getSoundManager().stop(instance);
		}
		DebugLogger.event("music_stop", "停止播放音乐：" + reason);
		DebugLogger.info("停止播放音乐：" + reason);
		return true;
	}

	private Identifier chooseEventId() {
		String customPath = ConfigManager.get().customAudioFile;
		if (!customPath.isBlank() && CustomAudioPack.isApplied() && mc.getSoundManager().getSoundEvent(CUSTOM_EVENT) != null) {
			return CUSTOM_EVENT;
		}
		if (!customPath.isBlank() && BuildInfo.isDev() && !CustomAudioPack.isApplied()) {
			// 自定义音乐尚未准备好（正在重载资源或文件无效），先退回内置音乐。
			DebugLogger.event("custom_audio_fallback", "自定义音频暂不可用，使用内置音乐");
		}
		return BUILTIN_EVENT;
	}

	public static String percent(float value) {
		return Math.round(value * 100.0F) + "%";
	}

	public boolean isEventAvailable(Identifier eventId) {
		return mc.getSoundManager() != null && mc.getSoundManager().getSoundEvent(eventId) != null;
	}

	/** 用于状态展示。 */
	public String volumeText() {
		if (mc.options == null) {
			return "未知";
		}
		float note = mc.options.getFinalSoundSourceVolume(SoundSource.RECORDS);
		float master = mc.options.getSoundSourceVolume(SoundSource.MASTER);
		return "音符盒音量 " + percent(note) + "（主音量 " + percent(master) + "）";
	}
}
