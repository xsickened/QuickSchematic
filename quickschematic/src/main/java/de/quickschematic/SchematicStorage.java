package de.quickschematic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

import net.fabricmc.loader.api.FabricLoader;

import de.quickschematic.net.Payloads.SchematicInfo;

/**
 * Speicherort: <Spielordner>/schematics/*.qschem
 * Im Einzelspieler ist das dein .minecraft-Ordner, auf einem Server der Serverordner.
 */
public final class SchematicStorage {
	public static final String EXTENSION = ".qschem";
	private static final Map<Path, CachedInfo> INFO_CACHE = new ConcurrentHashMap<>();

	private record CachedInfo(long modified, long size, SchematicInfo info) {
	}

	private SchematicStorage() {
	}

	public static Path dir() {
		Path dir = FabricLoader.getInstance().getGameDir().resolve("schematics");

		try {
			Files.createDirectories(dir);
		} catch (IOException e) {
			QuickSchematic.LOGGER.error("Konnte Schematic-Ordner nicht anlegen", e);
		}

		return dir;
	}

	/** Erlaubt nur harmlose Zeichen, damit niemand aus dem Ordner ausbrechen kann. Gibt null bei ungültigem Namen zurück. */
	public static String sanitize(String name) {
		if (name == null) {
			return null;
		}

		String cleaned = name.trim().replaceAll("[^A-Za-z0-9_\\-äöüÄÖÜß ]", "_");

		if (cleaned.length() > 64) {
			cleaned = cleaned.substring(0, 64);
		}

		cleaned = cleaned.trim();
		return cleaned.isEmpty() || cleaned.startsWith(".") ? null : cleaned;
	}

	public static Path file(String sanitizedName) {
		return dir().resolve(sanitizedName + EXTENSION);
	}

	public static List<SchematicInfo> list() {
		List<SchematicInfo> result = new ArrayList<>();

		try (Stream<Path> files = Files.list(dir())) {
			files.filter(p -> p.getFileName().toString().endsWith(EXTENSION))
					.sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase()))
					.forEach(p -> {
						SchematicInfo info = readInfo(p);

						if (info != null) {
							result.add(info);
						}
					});
		} catch (IOException e) {
			QuickSchematic.LOGGER.error("Konnte Schematics nicht auflisten", e);
		}

		return result;
	}

	private static SchematicInfo readInfo(Path p) {
		try {
			long modified = Files.getLastModifiedTime(p).toMillis();
			long size = Files.size(p);
			CachedInfo cached = INFO_CACHE.get(p);

			if (cached != null && cached.modified == modified && cached.size == size) {
				return cached.info;
			}

			CompoundTag root = NbtIo.readCompressed(p, NbtAccounter.unlimitedHeap());
			int[] dims = Schematic.intArray(root, "Size");

			if (dims == null || dims.length != 3) {
				return null;
			}

			String fileName = p.getFileName().toString();
			String name = fileName.substring(0, fileName.length() - EXTENSION.length());
			SchematicInfo info = new SchematicInfo(name, dims[0], dims[1], dims[2], root.getIntOr("Facing", Placement.NORTH));
			INFO_CACHE.put(p, new CachedInfo(modified, size, info));
			return info;
		} catch (Exception e) {
			QuickSchematic.LOGGER.warn("Überspringe defekte Schematic {}", p, e);
			return null;
		}
	}
}
