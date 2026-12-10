package de.quickschematic.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import de.quickschematic.Placement;
import de.quickschematic.net.Payloads;

/**
 * Farbverlauf: füllt (oder färbt) die Auswahl mit einem Übergang von einem Start- zu einem Endblock.
 * Die Zwischenfarben kommen aus der gewählten Blockpalette – es wird jeweils der Block genommen,
 * dessen Texturfarbe der Mischfarbe am nächsten liegt (CIELAB). Optional mit Dithering für weiche Übergänge.
 */
public final class GradientTool {
	public enum Direction {
		VIEW("Blickrichtung"),
		CROSS("Quer (links → rechts)"),
		UP("Unten → oben"),
		DIAGONAL("Diagonal (vorne-unten → hinten-oben)"),
		RADIAL("Innen → außen");

		public final String label;

		Direction(String label) {
			this.label = label;
		}
	}

	public enum Mode {
		FILL("Auswahl komplett füllen"),
		RECOLOR("Nur vorhandene Blöcke umfärben");

		public final String label;

		Mode(String label) {
			this.label = label;
		}
	}

	public record Group(String name, List<String> ids) {
	}

	public static final List<Group> GROUPS = new ArrayList<>();

	static {
		String[] colors = {"white", "light_gray", "gray", "black", "brown", "red", "orange", "yellow", "lime", "green",
				"cyan", "light_blue", "blue", "purple", "magenta", "pink"};
		List<String> wool = new ArrayList<>(), concrete = new ArrayList<>(), terracotta = new ArrayList<>(), glass = new ArrayList<>();
		terracotta.add("terracotta");
		glass.add("glass");

		for (String c : colors) {
			wool.add(c + "_wool");
			concrete.add(c + "_concrete");
			terracotta.add(c + "_terracotta");
			glass.add(c + "_stained_glass");
		}

		group("Wolle", wool);
		group("Beton", concrete);
		group("Terrakotta", terracotta);
		group("Buntglas", glass);
		group("Stein & Erde", List.of("snow_block", "calcite", "diorite", "polished_diorite", "smooth_stone", "andesite", "stone",
				"cobblestone", "tuff", "deepslate", "cobbled_deepslate", "polished_deepslate", "blackstone", "polished_blackstone",
				"granite", "polished_granite", "dripstone_block", "dirt", "coarse_dirt", "packed_mud", "mud", "sandstone",
				"red_sandstone", "end_stone"));
		group("Holz", List.of("birch_planks", "pale_oak_planks", "bamboo_planks", "oak_planks", "jungle_planks", "acacia_planks",
				"cherry_planks", "mangrove_planks", "spruce_planks", "crimson_planks", "warped_planks", "dark_oak_planks"));
		group("Kupfer", List.of("copper_block", "exposed_copper", "weathered_copper", "oxidized_copper",
				"cut_copper", "exposed_cut_copper", "weathered_cut_copper", "oxidized_cut_copper"));
		group("Natur & Nether", List.of("moss_block", "pale_moss_block", "hay_block", "melon", "pumpkin", "honeycomb_block",
				"shroomlight", "bone_block", "packed_ice", "blue_ice", "prismarine", "dark_prismarine", "purpur_block",
				"quartz_block", "netherrack", "nether_wart_block", "warped_wart_block", "red_nether_bricks", "obsidian",
				"crying_obsidian", "amethyst_block", "sculk"));

		Set<String> all = new LinkedHashSet<>();

		for (Group g : GROUPS) {
			if (!g.name().equals("Buntglas")) {
				all.addAll(g.ids());
			}
		}

		GROUPS.add(0, new Group("Alle (ohne Glas)", List.copyOf(all)));
	}

	private static void group(String name, List<String> ids) {
		GROUPS.add(new Group(name, ids.stream().map(s -> "minecraft:" + s).toList()));
	}

	// ------------------------------------------------------------------ Einstellungen (werden im Verlauf-Fenster geändert)

	public static int group = 1; // Wolle
	public static String start = "minecraft:white_wool";
	public static String end = "minecraft:black_wool";
	public static Direction direction = Direction.UP;
	public static Mode mode = Mode.FILL;
	public static boolean dither = true;

	private static final int[] BAYER = {0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5};
	private static final int LEVELS = 256;

	private GradientTool() {
	}

	/** Blöcke der Gruppe, die es in dieser Spielversion wirklich gibt. */
	public static List<String> available(int groupIndex) {
		List<String> out = new ArrayList<>();

		for (String id : GROUPS.get(Math.floorMod(groupIndex, GROUPS.size())).ids()) {
			if (exists(id)) {
				out.add(id);
			}
		}

		return out;
	}

	public static boolean exists(String id) {
		Identifier ident = Identifier.tryParse(id);
		return ident != null && BuiltInRegistries.BLOCK.getValue(ident) != Blocks.AIR;
	}

	public static String blockName(String id) {
		Identifier ident = Identifier.tryParse(id);
		Block block = ident == null ? Blocks.AIR : BuiltInRegistries.BLOCK.getValue(ident);
		return block.getName().getString();
	}

	/** Schlüssel für den Vorschau-Cache: ändert sich, sobald etwas am Ergebnis anders wäre. */
	public static String cacheKey(BlockPos a, BlockPos b, int facing) {
		boolean facingMatters = direction == Direction.VIEW || direction == Direction.CROSS || direction == Direction.DIAGONAL;
		return a + "|" + b + "|" + group + "|" + start + "|" + end + "|" + direction + "|" + mode + "|" + dither
				+ "|" + (facingMatters ? facing : -1);
	}

	/**
	 * Berechnet den Verlauf für die Auswahl a–b. Koordinaten des Ergebnisses: ungedreht, Ursprung = kleinste Ecke.
	 * @return Modell oder null (zu groß / keine Blöcke)
	 */
	public static GiantBuilder.Model build(Minecraft mc, BlockPos a, BlockPos b, int facing) {
		int minX = Math.min(a.getX(), b.getX()), minY = Math.min(a.getY(), b.getY()), minZ = Math.min(a.getZ(), b.getZ());
		int sx = Math.abs(a.getX() - b.getX()) + 1, sy = Math.abs(a.getY() - b.getY()) + 1, sz = Math.abs(a.getZ() - b.getZ()) + 1;

		if ((long) sx * sy * sz > Payloads.MAX_VOXEL_VOLUME || sx > Payloads.MAX_VOXEL_EDGE || sy > Payloads.MAX_VOXEL_EDGE || sz > Payloads.MAX_VOXEL_EDGE) {
			return null;
		}

		Path path = path(mc);

		if (path == null) {
			return null;
		}

		List<String> candidates = path.candidates();
		int[] table = path.table();
		int runs = path.runs();

		// Dithering-Stärke: etwa eine Stufenbreite
		double ditherAmp = dither && runs > 1 ? 1.0 / runs : 0;

		int fx = Placement.stepX(facing), fz = Placement.stepZ(facing);
		int right = (facing + 1) & 3;
		int rx = Placement.stepX(right), rz = Placement.stepZ(right);
		double cx = (sx - 1) / 2.0, cy = (sy - 1) / 2.0, cz = (sz - 1) / 2.0;
		double maxR = Math.sqrt(cx * cx + cy * cy + cz * cz);

		int[] voxels = new int[sx * sy * sz];
		Map<Integer, Integer> compact = new HashMap<>();
		List<String> palette = new ArrayList<>();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		boolean recolor = mode == Mode.RECOLOR && mc.level != null;

		for (int y = 0; y < sy; y++) {
			for (int z = 0; z < sz; z++) {
				for (int x = 0; x < sx; x++) {
					if (recolor) {
						pos.set(minX + x, minY + y, minZ + z);

						if (mc.level.getBlockState(pos).isAir()) {
							continue;
						}
					}

					double t = switch (direction) {
						case VIEW -> along(fx, fz, x, z, sx, sz);
						case CROSS -> along(rx, rz, x, z, sx, sz);
						case UP -> frac(y, sy);
						case DIAGONAL -> (along(fx, fz, x, z, sx, sz) + frac(y, sy)) / 2.0;
						case RADIAL -> maxR == 0 ? 0 : Math.sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy) + (z - cz) * (z - cz)) / maxR;
					};

					if (ditherAmp > 0) {
						double threshold = (BAYER[((y & 3) << 2) | ((x + z) & 3)] + 0.5) / 16.0;
						t += (threshold - 0.5) * ditherAmp;
					}

					int level = (int) Math.round(Math.max(0, Math.min(1, t)) * (LEVELS - 1));
					int candidate = table[level];
					Integer c = compact.get(candidate);

					if (c == null) {
						palette.add(candidates.get(candidate));
						c = palette.size();
						compact.put(candidate, c);
					}

					voxels[(y * sz + z) * sx + x] = c;
				}
			}
		}

		if (palette.isEmpty()) {
			return null;
		}

		return new GiantBuilder.Model("gradient", "Farbverlauf", sx, sy, sz, List.copyOf(palette), voxels);
	}

	/** Kandidatenblöcke und Tabelle "Verlaufsposition 0..255 → Block". */
	private record Path(List<String> candidates, int[] table, int runs) {
	}

	private static Path path(Minecraft mc) {
		// Kandidaten: Palette + Start + Ende
		List<String> candidates = new ArrayList<>(available(group));

		for (String id : new String[]{start, end}) {
			if (exists(id) && !candidates.contains(id)) {
				candidates.add(id);
			}
		}

		if (candidates.isEmpty() || !exists(start) || !exists(end)) {
			return null;
		}

		double[][] lab = new double[candidates.size()][];

		for (int i = 0; i < candidates.size(); i++) {
			int rgb = GiantBuilder.blockColor(mc, candidates.get(i));
			lab[i] = GiantBuilder.toLab((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
		}

		double[] from = lab[candidates.indexOf(start)];
		double[] to = lab[candidates.indexOf(end)];

		// Tabelle: Verlaufsposition (0..255) → bester Block. Enden sind exakt Start-/Endblock.
		int[] table = new int[LEVELS];
		int runs = 1;

		for (int i = 0; i < LEVELS; i++) {
			double t = i / (double) (LEVELS - 1);

			if (i == 0) {
				table[i] = candidates.indexOf(start);
			} else if (i == LEVELS - 1) {
				table[i] = candidates.indexOf(end);
			} else {
				double l = from[0] + (to[0] - from[0]) * t;
				double aa = from[1] + (to[1] - from[1]) * t;
				double bb = from[2] + (to[2] - from[2]) * t;
				int best = 0;
				double bestD = Double.MAX_VALUE;

				for (int c = 0; c < lab.length; c++) {
					double dl = lab[c][0] - l, da = lab[c][1] - aa, db = lab[c][2] - bb;
					double d = dl * dl + da * da + db * db;

					if (d < bestD) {
						bestD = d;
						best = c;
					}
				}

				table[i] = best;
			}

			if (i > 0 && table[i] != table[i - 1]) {
				runs++;
			}
		}

		return new Path(candidates, table, runs);
	}

	/** Farbstreifen der aktuellen Einstellungen (ohne Dithering) für das Einstellungsfenster. */
	public static int[] strip(Minecraft mc, int samples) {
		Path path = path(mc);

		if (path == null || samples < 2) {
			return null;
		}

		int[] out = new int[samples];

		for (int i = 0; i < samples; i++) {
			int level = (int) Math.round(i / (double) (samples - 1) * (LEVELS - 1));
			out[i] = GiantBuilder.blockColor(mc, path.candidates().get(path.table()[level]));
		}

		return out;
	}

	/** Wie viele verschiedene Blöcke der Verlauf nutzt. */
	public static int steps(Minecraft mc) {
		Path path = path(mc);
		return path == null ? 0 : path.runs();
	}

	/** 0 am nahen Ende, 1 am fernen Ende entlang einer horizontalen Richtung. */
	private static double along(int dx, int dz, int x, int z, int sx, int sz) {
		if (dx > 0) {
			return frac(x, sx);
		} else if (dx < 0) {
			return sx <= 1 ? 0 : 1 - frac(x, sx);
		} else if (dz > 0) {
			return frac(z, sz);
		} else {
			return sz <= 1 ? 0 : 1 - frac(z, sz);
		}
	}

	private static double frac(int v, int size) {
		return size <= 1 ? 0 : v / (double) (size - 1);
	}
}
