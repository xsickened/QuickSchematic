package de.quickschematic.client.model;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import net.minecraft.client.Minecraft;

import net.fabricmc.loader.api.FabricLoader;

import de.quickschematic.QuickSchematic;
import de.quickschematic.client.ColorMatcher;
import de.quickschematic.client.GiantBuilder;
import de.quickschematic.client.GradientTool;
import de.quickschematic.net.Payloads;

/**
 * Verwaltung des 3D-Modell-Imports: Ordner, Einstellungen, Laden und Voxelisieren im Hintergrund.
 */
public final class ModelImport {
	// ------------------------------------------------------------------ Einstellungen

	public static Path selected;
	/** Zielhöhe in Blöcken. */
	public static int height = 32;
	/** Z-Achse zeigt nach oben (CAD, STL, 3D-Druck). */
	public static boolean zUp;
	/** Inneres füllen. */
	public static boolean solid;
	/** -1 = Standardpalette (alle Vollblöcke), sonst Index in {@link GradientTool#GROUPS}. */
	public static int palette = -1;

	public static final int MIN_HEIGHT = 2;
	public static final int MAX_HEIGHT = Payloads.MAX_VOXEL_EDGE;

	// ------------------------------------------------------------------ Hintergrund-Arbeit

	private static final ExecutorService EXEC = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "QuickSchematic-3D-Modell");
		t.setDaemon(true);
		return t;
	});

	/** Zuletzt geladene Modelle (Datei + Änderungszeit → Netz), max. 3. */
	private static final Map<String, CompletableFuture<Mesh3D>> MESHES = new LinkedHashMap<>(4, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, CompletableFuture<Mesh3D>> eldest) {
			return size() > 3;
		}
	};

	private static final AtomicInteger GENERATION = new AtomicInteger();
	private static String buildKey;
	private static CompletableFuture<GiantBuilder.Model> build;

	/** Fertiges Modell für Vorschau und Platzieren (oder null). */
	public static GiantBuilder.Model current;
	/** Statuszeile: null = fertig, sonst "Berechne …" oder Fehlermeldung. */
	public static String status;
	public static boolean statusIsError;

	private ModelImport() {
	}

	public static Path dir() {
		Path dir = FabricLoader.getInstance().getGameDir().resolve("3d_modelle");

		try {
			Files.createDirectories(dir);
		} catch (IOException e) {
			QuickSchematic.LOGGER.error("Konnte Modell-Ordner nicht anlegen", e);
		}

		return dir;
	}

	/** Alle unterstützten Dateien im Modell-Ordner (auch in Unterordnern, z.B. entpackte Downloads). */
	public static List<Path> list() {
		List<Path> out = new ArrayList<>();
		Path dir = dir();

		try (Stream<Path> files = Files.walk(dir, 4)) {
			files.filter(Files::isRegularFile).filter(ModelLoader::supported)
					.sorted(Comparator.comparing(p -> dir.relativize(p).toString().toLowerCase(Locale.ROOT)))
					.forEach(out::add);
		} catch (IOException e) {
			QuickSchematic.LOGGER.error("Konnte Modelle nicht auflisten", e);
		}

		return out;
	}

	public static String displayName(Path p) {
		try {
			return dir().relativize(p).toString().replace('\\', '/');
		} catch (Exception e) {
			return p.getFileName().toString();
		}
	}

	/** Lädt (oder holt aus dem Cache) das Dreiecksnetz einer Datei – im Hintergrund. */
	public static synchronized CompletableFuture<Mesh3D> mesh(Path file) {
		String key;

		try {
			key = file.toAbsolutePath() + "@" + Files.getLastModifiedTime(file).toMillis();
		} catch (IOException e) {
			return CompletableFuture.failedFuture(e);
		}

		return MESHES.computeIfAbsent(key, k -> CompletableFuture.supplyAsync(() -> {
			try {
				return ModelLoader.load(file);
			} catch (IOException e) {
				throw new CompletionException(e);
			}
		}, EXEC));
	}

	public static String paletteName() {
		return palette < 0 ? "Standard (alle Vollblöcke)" : GradientTool.GROUPS.get(palette).name();
	}

	public static Voxelizer.Settings settings() {
		return new Voxelizer.Settings(height, zUp, solid, Payloads.MAX_VOXEL_EDGE, Payloads.MAX_VOXEL_VOLUME);
	}

	/** Pro Tick im Modell-Modus: bei geänderten Einstellungen neu berechnen, fertige Ergebnisse übernehmen. */
	public static void tick(Minecraft mc) {
		if (selected == null) {
			current = null;
			status = "Kein Modell gewählt";
			statusIsError = true;
			return;
		}

		String key = selected + "|" + height + "|" + zUp + "|" + solid + "|" + palette;

		if (!key.equals(buildKey)) {
			buildKey = key;
			current = null;
			status = "Berechne Modell …";
			statusIsError = false;

			// Palette auf dem Hauptthread vorbereiten (liest Blocktexturen)
			List<String> ids = palette < 0 ? GiantBuilder.standardPaletteIds(mc) : GradientTool.available(palette);

			if (ids.isEmpty()) {
				status = "Palette ist leer";
				statusIsError = true;
				build = null;
				return;
			}

			ColorMatcher matcher = ColorMatcher.of(mc, ids);
			Voxelizer.Settings settings = settings();
			int generation = GENERATION.incrementAndGet();
			String label = selected.getFileName().toString();

			build = mesh(selected).thenApplyAsync(mesh -> {
				Voxelizer.Result r = Voxelizer.voxelize(mesh, settings, matcher.ids(), matcher::nearest,
						() -> GENERATION.get() != generation);

				if (r == null) {
					return null; // abgebrochen
				}

				return new GiantBuilder.Model("model:" + key, label, r.sizeX(), r.sizeY(), r.sizeZ(), r.palette(), r.voxels());
			}, EXEC);
		}

		if (build != null && build.isDone()) {
			try {
				current = build.join();
				status = current == null ? "Modell ist leer" : null;
				statusIsError = current == null;
			} catch (CompletionException | java.util.concurrent.CancellationException e) {
				Throwable cause = e.getCause() != null ? e.getCause() : e;

				if (cause instanceof CompletionException && cause.getCause() != null) {
					cause = cause.getCause();
				}

				current = null;
				status = cause.getMessage() != null ? cause.getMessage() : cause.toString();
				statusIsError = true;
				QuickSchematic.LOGGER.warn("3D-Modell fehlgeschlagen: {}", status);
			}

			build = null;
		}
	}

	/** Neu berechnen erzwingen (z.B. nach Ressourcenpaket-Wechsel). */
	public static void invalidate() {
		buildKey = null;
	}

	/** Stoppt laufende Berechnungen (Modus verlassen). */
	public static void cancel() {
		GENERATION.incrementAndGet();
		buildKey = null;
		build = null;
	}
}
