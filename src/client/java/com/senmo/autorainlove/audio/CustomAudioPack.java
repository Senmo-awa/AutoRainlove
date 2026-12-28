package com.senmo.autorainlove.audio;

import com.google.gson.JsonObject;
import com.senmo.autorainlove.config.ConfigManager;
import com.senmo.autorainlove.debug.DebugLogger;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.pack.PackFormat;
import net.minecraft.server.packs.repository.PackRepository;

/**
 * 自定义音频支持：把配置里指定的 OGG 复制到一个自动启用的资源包（固定命名空间），
 * 再让原版声音引擎正常加载。这样仍然走原版音符盒音量与循环逻辑，不另起音频通道。
 */
public final class CustomAudioPack {
	public static final String CUSTOM_NAMESPACE = "autorainlovecustom";
	public static final Identifier CUSTOM_EVENT = Identifier.fromNamespaceAndPath(CUSTOM_NAMESPACE, "rainlove");
	private static final String PACK_FOLDER = "autorainlove_custom";
	private static final String PACK_ID = "file/" + PACK_FOLDER;
	private static final String MARKER_FILE = ".autorainlove-source";
	private static final String SOUNDS_JSON = """
			{
			  "rainlove": {
			    "subtitle": "subtitles.autorainlove.rainlove",
			    "sounds": [
			      {
			        "name": "autorainlovecustom:rainlove",
			        "stream": false
			      }
			    ]
			  }
			}
			""";

	private static boolean applied;

	private CustomAudioPack() {
	}

	public static boolean isApplied() {
		return applied;
	}

	public static String packId() {
		return PACK_ID;
	}

	private static void setApplied(Minecraft mc, String reason) {
		boolean now = mc.getResourcePackRepository().getSelectedIds().contains(PACK_ID);
		if (now != applied) {
			applied = now;
			DebugLogger.event(now ? "custom_audio_enabled" : "custom_audio_disabled", reason);
		}
		applied = now;
	}

	/**
	 * 让资源包选择与配置同步。只有新增/更换音频或首次启用时会触发一次资源包重载。
	 */
	public static synchronized void sync(Minecraft mc) {
		if (mc == null || mc.getResourcePackRepository() == null) {
			return;
		}
		String configured = ConfigManager.get().customAudioFile;
		Path source = resolveSource(configured);
		Path packDir = mc.gameDirectory.toPath().resolve("resourcepacks").resolve(PACK_FOLDER);
		PackRepository repository = mc.getResourcePackRepository();

		if (source == null) {
			if (repository.getSelectedIds().contains(PACK_ID)) {
				repository.removePack(PACK_ID);
			}
			if (mc.options.resourcePacks.remove(PACK_ID)) {
				mc.options.save();
			}
			setApplied(mc, "已取消自定义音频资源包");
			return;
		}

		boolean regenerated;
		try {
			regenerated = ensurePackFiles(packDir, source);
		} catch (IOException e) {
			DebugLogger.warn("生成自定义音频资源包失败：" + e.getMessage());
			setApplied(mc, "自定义音频资源包生成失败");
			return;
		}

		repository.reload();
		if (!repository.isAvailable(PACK_ID)) {
			DebugLogger.warn("自定义音频资源包未被游戏识别，暂时使用内置音乐");
			setApplied(mc, "自定义音频资源包未被识别");
			return;
		}

		boolean newlySelected = false;
		if (!repository.getSelectedIds().contains(PACK_ID)) {
			newlySelected = repository.addPack(PACK_ID);
		}
		if (!mc.options.resourcePacks.contains(PACK_ID)) {
			mc.options.resourcePacks.add(PACK_ID);
			mc.options.save();
		}
		applied = true;

		if (newlySelected || regenerated) {
			DebugLogger.info("自定义音频已准备：" + source + "，正在重载资源包");
			mc.reloadResourcePacks();
			JsonObject data = new JsonObject();
			data.addProperty("source", source.toString());
			data.addProperty("packId", PACK_ID);
			data.addProperty("regenerated", regenerated);
			data.addProperty("newlySelected", newlySelected);
			DebugLogger.event("custom_audio_reload", "自定义音频资源包已更新", data);
		}
	}

	private static Path resolveSource(String configured) {
		if (configured == null || configured.isBlank()) {
			return null;
		}
		try {
			Path path = Paths.get(configured);
			if (!Files.isRegularFile(path)) {
				DebugLogger.warn("customAudioFile 不存在或不是文件：" + configured + "；将使用内置音乐");
				return null;
			}
			if (!configured.toLowerCase(java.util.Locale.ROOT).endsWith(".ogg")) {
				DebugLogger.warn("customAudioFile 只支持 OGG Vorbis 文件（扩展名需为 .ogg）：" + configured);
				return null;
			}
			try (InputStream in = Files.newInputStream(path)) {
				byte[] header = in.readNBytes(4);
				if (header.length < 4 || header[0] != 'O' || header[1] != 'g' || header[2] != 'g' || header[3] != 'S') {
					DebugLogger.warn("customAudioFile 不是有效的 OGG 文件：" + configured);
					return null;
				}
			}
			return path.toAbsolutePath().normalize();
		} catch (Exception e) {
			DebugLogger.warn("customAudioFile 路径无效：" + configured + "；" + e.getMessage());
			return null;
		}
	}

	private static boolean ensurePackFiles(Path packDir, Path source) throws IOException {
		PackFormat format = SharedConstants.getCurrentVersion().packVersion(PackType.CLIENT_RESOURCES);
		String marker = source + "|" + Files.size(source) + "|" + Files.getLastModifiedTime(source).toMillis() + "|" + format.major() + "|meta2";
		Path markerFile = packDir.resolve(MARKER_FILE);
		Path target = packDir.resolve("assets").resolve(CUSTOM_NAMESPACE).resolve("sounds").resolve("rainlove.ogg");
		Path soundsFile = packDir.resolve("assets").resolve(CUSTOM_NAMESPACE).resolve("sounds.json");
		Path metaFile = packDir.resolve("pack.mcmeta");
		if (Files.isRegularFile(markerFile) && Files.isRegularFile(target) && Files.isRegularFile(soundsFile) && Files.isRegularFile(metaFile)) {
			String oldMarker = Files.readString(markerFile, StandardCharsets.UTF_8).trim();
			if (marker.equals(oldMarker)) {
				return false;
			}
		}

		Files.createDirectories(target.getParent());
		Files.writeString(soundsFile, SOUNDS_JSON, StandardCharsets.UTF_8);
		Files.writeString(metaFile, """
				{
				  "pack": {
				    "pack_format": %d,
				    "min_format": %d,
				    "max_format": %d,
				    "description": "残局自动播放雨爱：自定义音乐"
				  }
				}
				""".formatted(format.major(), format.major(), format.major()), StandardCharsets.UTF_8);

		Path temp = target.resolveSibling("rainlove.ogg.tmp");
		Files.copy(source, temp, StandardCopyOption.REPLACE_EXISTING);
		try {
			Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (IOException atomicUnsupported) {
			Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
		}
		Files.writeString(markerFile, marker, StandardCharsets.UTF_8);
		return true;
	}
}
