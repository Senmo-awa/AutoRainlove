package com.senmo.autorainlove.audio;

import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

/**
 * 全局循环播放的《雨爱》。使用 RECORDS（音符盒/唱片机）音源，音量完全交给原版声音引擎随音符盒滑条调整。
 */
public final class RainloveSoundInstance extends AbstractTickableSoundInstance {
	public RainloveSoundInstance(SoundEvent soundEvent) {
		super(soundEvent, SoundSource.RECORDS, SoundInstance.createUnseededRandom());
		this.looping = true;
		this.relative = true;
		this.attenuation = SoundInstance.Attenuation.NONE;
		this.volume = 1.0F;
		this.pitch = 1.0F;
		this.x = 0.0D;
		this.y = 0.0D;
		this.z = 0.0D;
	}

	@Override
	public void tick() {
		// 循环与音量由原版 SoundEngine 每 tick 处理。
	}

	public void stopInstance() {
		this.stop();
	}
}
