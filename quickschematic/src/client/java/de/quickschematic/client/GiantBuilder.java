package de.quickschematic.client;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.imageio.ImageIO;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.block.Block;

import de.quickschematic.QuickSchematic;

/**
 * Giant-Modus: liest die Textur(en) eines Blocks/Items aus dem aktiven Ressourcenpaket
 * und baut daraus ein Voxel-Modell, bei dem jeder Pixel ein Block mit passender Farbe ist.
 *
 * Volle Blöcke  → hohler Würfel (N×N×N), jede Seite mit ihrer eigenen Textur.
 * Andere Blöcke → flaches Pixel-Bild (N×N×1), z.B. Blumen, Fackeln, Items.
 *
 * Koordinaten sind im "Blick nach Norden"-Rahmen: +X = rechts, +Y = oben, hohes Z = Seite zum Spieler.
 */
public final class GiantBuilder {
	public record Model(String key, String label, int sizeX, int sizeY, int sizeZ, List<String> palette, int[] voxels) {
	}

	private record Img(int size, int[] argb) {
		int sample(int u, int v, int n) {
			int x = Math.min(size - 1, u * size / n);
			int y = Math.min(size - 1, v * size / n);
			return argb[y * size + x];
		}
	}

	private record PaletteEntry(String id, double l, double a, double b) {
	}

	public static final int MAX_SIZE = 64;

	/** Biomfarben (Ebenen-Biom) für Texturen, die im Spiel eingefärbt werden. */
	private static final Map<String, Integer> TINTS = new HashMap<>();

	static {
		int grass = 0x91BD59, foliage = 0x77AB2F;
		for (String s : new String[]{"grass_block_top", "short_grass", "grass", "tall_grass_top", "tall_grass_bottom", "fern",
				"large_fern_top", "large_fern_bottom", "sugar_cane"}) {
			TINTS.put("block/" + s, grass);
		}
		for (String s : new String[]{"oak_leaves", "jungle_leaves", "acacia_leaves", "dark_oak_leaves", "mangrove_leaves", "vine"}) {
			TINTS.put("block/" + s, foliage);
		}
		TINTS.put("block/birch_leaves", 0x80A755);
		TINTS.put("block/spruce_leaves", 0x619961);
		TINTS.put("block/lily_pad", 0x208030);
		TINTS.put("block/water_still", 0x3F76E4);
	}

	/** Blöcke, aus denen die Riesen-Pixel gebaut werden (volle, gleichmäßig gefärbte Würfel). */
	private static final String[] CANDIDATES;

	static {
		List<String> c = new ArrayList<>();
		String[] colors = {"white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "light_gray", "cyan",
				"purple", "blue", "brown", "green", "red", "black"};
		for (String col : colors) {
			c.add(col + "_wool");
			c.add(col + "_concrete");
			c.add(col + "_terracotta");
		}
		String[] more = {"terracotta", "oak_planks", "spruce_planks", "birch_planks", "jungle_planks", "acacia_planks",
				"dark_oak_planks", "mangrove_planks", "cherry_planks", "pale_oak_planks", "bamboo_planks", "crimson_planks",
				"warped_planks", "stone", "cobblestone", "mossy_cobblestone", "smooth_stone", "stone_bricks", "andesite",
				"polished_andesite", "diorite", "polished_diorite", "granite", "polished_granite", "deepslate",
				"cobbled_deepslate", "polished_deepslate", "deepslate_bricks", "tuff", "calcite", "dripstone_block",
				"blackstone", "polished_blackstone", "sandstone", "red_sandstone", "bricks", "mud_bricks", "packed_mud",
				"mud", "nether_bricks", "red_nether_bricks", "netherrack", "soul_sand", "quartz_block", "prismarine",
				"prismarine_bricks", "dark_prismarine", "end_stone", "end_stone_bricks", "purpur_block", "obsidian",
				"crying_obsidian", "snow_block", "clay", "dirt", "coarse_dirt", "moss_block", "pale_moss_block",
				"iron_block", "gold_block", "diamond_block", "emerald_block", "lapis_block", "redstone_block", "coal_block",
				"netherite_block", "copper_block", "exposed_copper", "weathered_copper", "oxidized_copper",
				"raw_iron_block", "raw_gold_block", "raw_copper_block", "amethyst_block", "glowstone", "sea_lantern",
				"shroomlight", "honeycomb_block", "bone_block", "hay_block", "melon", "pumpkin", "red_mushroom_block",
				"brown_mushroom_block", "mushroom_stem", "nether_wart_block", "warped_wart_block", "packed_ice", "blue_ice",
				"sponge", "wet_sponge", "dried_kelp_block", "resin_block", "resin_bricks", "oak_log", "spruce_log",
				"birch_log", "dark_oak_log", "cherry_log", "stripped_oak_log", "stripped_birch_log", "stripped_cherry_log"};
		for (String m : more) {
			c.add(m);
		}
		CANDIDATES = c.stream().map(s -> "minecraft:" + s).toArray(String[]::new);
	}

	private static final Map<String, Model> MODEL_CACHE = new HashMap<>();
	private static final Map<Integer, Integer> NEAREST_CACHE = new HashMap<>();
	private static List<PaletteEntry> palette;
	private static final Map<String, Integer> COLOR_CACHE = new HashMap<>();
	private static final Map<String, Boolean> FULL_CACHE = new HashMap<>();

	private GiantBuilder() {
	}

	/** IDs der Standard-Palette (alle gleichmäßig gefärbten Vollblöcke), z.B. für 3D-Modelle. */
	public static List<String> standardPaletteIds(Minecraft mc) {
		ensurePalette(mc.getResourceManager());
		return palette.stream().map(PaletteEntry::id).toList();
	}

	/** Nach Wechsel des Ressourcenpakets aufrufen, damit Texturen neu gelesen werden. */
	public static void clearCaches() {
		MODEL_CACHE.clear();
		NEAREST_CACHE.clear();
		COLOR_CACHE.clear();
		FULL_CACHE.clear();
		palette = null;
	}

	/**
	 * Durchschnittsfarbe (RGB) der Textur eines Blocks – für die halbtransparente Vorschau.
	 * Eingefärbte Texturen (Gras, Laub, Wasser) bekommen die Biomfarbe.
	 */
	public static int blockColor(Minecraft mc, String blockId) {
		Integer cached = COLOR_CACHE.get(blockId);

		if (cached != null) {
			return cached;
		}

		int color = 0x9A9A9A;

		try {
			ResourceManager rm = mc.getResourceManager();
			Img img = firstTexture(rm, blockTextures(rm, Identifier.parse(blockId)),
					"front", "side", "all", "top", "end", "cross", "plant", "crop", "torch", "texture", "pane", "particle");

			if (img != null) {
				long r = 0, g = 0, b = 0;
				int n = 0;

				for (int c : img.argb()) {
					if (((c >>> 24) & 0xFF) >= 16) { // auch Buntglas (halbtransparente Pixel) zählt
						r += (c >> 16) & 0xFF;
						g += (c >> 8) & 0xFF;
						b += c & 0xFF;
						n++;
					}
				}

				if (n > 0) {
					color = (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
				}
			}
		} catch (Exception e) {
			// Standardgrau
		}

		COLOR_CACHE.put(blockId, color);
		return color;
	}

	/** Volle Blöcke verdecken Nachbarflächen; kleine (Fackel, Blume …) werden als kleinerer Würfel gezeigt. */
	public static boolean isFullCube(Minecraft mc, String blockId) {
		Boolean cached = FULL_CACHE.get(blockId);

		if (cached != null) {
			return cached;
		}

		boolean full = true;

		try {
			Block block = BuiltInRegistries.BLOCK.getValue(Identifier.parse(blockId));
			full = mc.level == null || block.defaultBlockState().isCollisionShapeFullBlock(mc.level, BlockPos.ZERO);
		} catch (Exception e) {
			// als voll behandeln
		}

		FULL_CACHE.put(blockId, full);
		return full;
	}

	/**
	 * @param key "block:ns:pfad" oder "item:ns:pfad"
	 * @return Modell oder null, wenn keine Textur gefunden wurde
	 */
	public static Model get(Minecraft mc, String key) {
		if (key == null) {
			return null;
		}

		if (MODEL_CACHE.containsKey(key)) {
			return MODEL_CACHE.get(key);
		}

		Model model = null;

		try {
			model = build(mc, key);
		} catch (Exception e) {
			QuickSchematic.LOGGER.warn("Giant-Modell für {} konnte nicht gebaut werden", key, e);
		}

		MODEL_CACHE.put(key, model);
		return model;
	}

	private static Model build(Minecraft mc, String key) {
		ResourceManager rm = mc.getResourceManager();
		ensurePalette(rm);

		if (palette.isEmpty()) {
			return null;
		}

		boolean isBlock = key.startsWith("block:");
		Identifier id = Identifier.parse(key.substring(key.indexOf(':') + 1));

		if (isBlock) {
			Block block = BuiltInRegistries.BLOCK.getValue(id);
			boolean fullCube = mc.level != null && block.defaultBlockState().isCollisionShapeFullBlock(mc.level, BlockPos.ZERO);
			Map<String, String> tex = blockTextures(rm, id);

			if (fullCube) {
				Img top = firstTexture(rm, tex, "up", "top", "end", "all", "side", "particle");
				Img bottom = firstTexture(rm, tex, "down", "bottom", "end", "all", "top", "side", "particle");
				Img front = firstTexture(rm, tex, "front", "south", "side", "all", "particle");
				Img back = firstTexture(rm, tex, "north", "side", "all", "particle");
				Img east = firstTexture(rm, tex, "east", "side", "all", "particle");
				Img west = firstTexture(rm, tex, "west", "side", "all", "particle");

				if (front != null) {
					return cube(key, id.getPath(), front, back, top, bottom, east, west);
				}
			}

			// Nicht-volle Blöcke: lieber das Item-Bild (Türen, Laternen, Schilder …), sonst die Blocktextur
			Img sprite = readTexture(rm, id.getNamespace() + ":item/" + id.getPath());

			if (sprite == null) {
				sprite = firstTexture(rm, itemModelTextures(rm, id), "layer0");
			}

			if (sprite == null) {
				sprite = firstTexture(rm, tex, "cross", "plant", "crop", "torch", "texture", "pane", "flowerbed", "all", "side", "top", "particle");
			}

			return sprite == null ? null : sprite(key, id.getPath(), sprite);
		}

		Img sprite = readTexture(rm, id.getNamespace() + ":item/" + id.getPath());

		if (sprite == null) {
			sprite = firstTexture(rm, itemModelTextures(rm, id), "layer0");
		}

		return sprite == null ? null : sprite(key, id.getPath(), sprite);
	}

	// ------------------------------------------------------------------ Modellaufbau

	private static final class VoxelWriter {
		final int sx, sy, sz;
		final int[] voxels;
		final Map<Integer, Integer> compact = new LinkedHashMap<>();
		final List<String> ids = new ArrayList<>();

		VoxelWriter(int sx, int sy, int sz) {
			this.sx = sx;
			this.sy = sy;
			this.sz = sz;
			this.voxels = new int[sx * sy * sz];
		}

		void set(int x, int y, int z, int argb) {
			int alpha = (argb >>> 24) & 0xFF;

			if (alpha < 128) {
				return;
			}

			int paletteIndex = nearest(argb & 0xFFFFFF);
			Integer c = compact.get(paletteIndex);

			if (c == null) {
				ids.add(palette.get(paletteIndex).id());
				c = ids.size();
				compact.put(paletteIndex, c);
			}

			voxels[(y * sz + z) * sx + x] = c;
		}

		Model finish(String key, String label) {
			return new Model(key, label, sx, sy, sz, List.copyOf(ids), voxels);
		}
	}

	private static Model sprite(String key, String label, Img img) {
		int n = Math.min(img.size(), MAX_SIZE);
		VoxelWriter w = new VoxelWriter(n, n, 1);

		for (int x = 0; x < n; x++) {
			for (int y = 0; y < n; y++) {
				w.set(x, y, 0, img.sample(x, n - 1 - y, n));
			}
		}

		return w.finish(key, label);
	}

	private static Model cube(String key, String label, Img front, Img back, Img top, Img bottom, Img east, Img west) {
		int n = Math.min(front.size(), MAX_SIZE);
		back = back == null ? front : back;
		east = east == null ? front : east;
		west = west == null ? front : west;
		top = top == null ? front : top;
		bottom = bottom == null ? top : bottom;
		VoxelWriter w = new VoxelWriter(n, n, n);
		int m = n - 1;

		for (int y = 0; y < n; y++) {
			for (int z = 0; z < n; z++) {
				for (int x = 0; x < n; x++) {
					boolean surface = x == 0 || x == m || y == 0 || y == m || z == 0 || z == m;

					if (!surface) {
						continue;
					}

					int argb;

					if (y == m) {
						argb = top.sample(x, z, n);
					} else if (y == 0) {
						argb = bottom.sample(x, m - z, n);
					} else if (z == m) {
						argb = front.sample(x, m - y, n);          // Seite zum Spieler (Süden)
					} else if (z == 0) {
						argb = back.sample(m - x, m - y, n);       // Rückseite (Norden)
					} else if (x == m) {
						argb = east.sample(m - z, m - y, n);       // rechte Seite (Osten)
					} else {
						argb = west.sample(z, m - y, n);           // linke Seite (Westen)
					}

					w.set(x, y, z, argb);
				}
			}
		}

		return w.finish(key, label);
	}

	// ------------------------------------------------------------------ Texturen finden

	/** Liest blockstates/<id>.json → erstes Modell → Texturvariablen (inkl. Eltern-Modelle). */
	private static Map<String, String> blockTextures(ResourceManager rm, Identifier blockId) {
		String modelId = blockId.getNamespace() + ":block/" + blockId.getPath();
		JsonObject state = readJson(rm, Identifier.fromNamespaceAndPath(blockId.getNamespace(), "blockstates/" + blockId.getPath() + ".json"));

		if (state != null) {
			String found = null;

			if (state.has("variants") && state.get("variants").isJsonObject()) {
				for (Map.Entry<String, JsonElement> e : state.getAsJsonObject("variants").entrySet()) {
					found = modelOf(e.getValue());

					if (found != null) {
						break;
					}
				}
			} else if (state.has("multipart") && state.get("multipart").isJsonArray()) {
				for (JsonElement part : state.getAsJsonArray("multipart")) {
					if (part.isJsonObject() && part.getAsJsonObject().has("apply")) {
						found = modelOf(part.getAsJsonObject().get("apply"));

						if (found != null) {
							break;
						}
					}
				}
			}

			if (found != null) {
				modelId = found;
			}
		}

		Map<String, String> textures = modelTextures(rm, modelId, 0);

		if (textures.isEmpty()) {
			textures.put("all", blockId.getNamespace() + ":block/" + blockId.getPath());
		}

		return textures;
	}

	private static Map<String, String> itemModelTextures(ResourceManager rm, Identifier itemId) {
		return modelTextures(rm, itemId.getNamespace() + ":item/" + itemId.getPath(), 0);
	}

	private static String modelOf(JsonElement variant) {
		if (variant.isJsonArray()) {
			JsonArray arr = variant.getAsJsonArray();
			return arr.isEmpty() ? null : modelOf(arr.get(0));
		}

		if (variant.isJsonObject() && variant.getAsJsonObject().has("model")) {
			return variant.getAsJsonObject().get("model").getAsString();
		}

		return null;
	}

	private static Map<String, String> modelTextures(ResourceManager rm, String modelRef, int depth) {
		Map<String, String> result = new HashMap<>();

		if (depth > 12 || modelRef.startsWith("builtin/")) {
			return result;
		}

		Identifier ref = parseRef(modelRef);
		JsonObject model = readJson(rm, Identifier.fromNamespaceAndPath(ref.getNamespace(), "models/" + ref.getPath() + ".json"));

		if (model == null) {
			return result;
		}

		if (model.has("parent")) {
			result.putAll(modelTextures(rm, model.get("parent").getAsString(), depth + 1));
		}

		if (model.has("textures") && model.get("textures").isJsonObject()) {
			for (Map.Entry<String, JsonElement> e : model.getAsJsonObject("textures").entrySet()) {
				if (e.getValue().isJsonPrimitive()) {
					result.put(e.getKey(), e.getValue().getAsString());
				} else if (e.getValue().isJsonObject() && e.getValue().getAsJsonObject().has("sprite")) {
					result.put(e.getKey(), e.getValue().getAsJsonObject().get("sprite").getAsString());
				}
			}
		}

		return result;
	}

	private static Img firstTexture(ResourceManager rm, Map<String, String> textures, String... keys) {
		for (String key : keys) {
			String value = textures.get(key);

			for (int i = 0; i < 8 && value != null && value.startsWith("#"); i++) {
				value = textures.get(value.substring(1));
			}

			if (value != null && !value.startsWith("#")) {
				Img img = readTexture(rm, value);

				if (img != null) {
					return img;
				}
			}
		}

		return null;
	}

	private static Identifier parseRef(String ref) {
		return ref.contains(":") ? Identifier.parse(ref) : Identifier.fromNamespaceAndPath("minecraft", ref);
	}

	private static JsonObject readJson(ResourceManager rm, Identifier file) {
		Optional<Resource> res = rm.getResource(file);

		if (res.isEmpty()) {
			return null;
		}

		try (Reader reader = res.get().openAsReader()) {
			JsonElement el = JsonParser.parseReader(reader);
			return el.isJsonObject() ? el.getAsJsonObject() : null;
		} catch (Exception e) {
			return null;
		}
	}

	/** @param textureRef z.B. "minecraft:block/stone" */
	private static Img readTexture(ResourceManager rm, String textureRef) {
		Identifier ref = parseRef(textureRef);
		Optional<Resource> res = rm.getResource(Identifier.fromNamespaceAndPath(ref.getNamespace(), "textures/" + ref.getPath() + ".png"));

		if (res.isEmpty()) {
			return null;
		}

		try (InputStream in = res.get().open()) {
			BufferedImage image = ImageIO.read(in);

			if (image == null || image.getWidth() < 1) {
				return null;
			}

			int size = image.getWidth();
			int h = Math.min(size, image.getHeight()); // animierte Texturen: nur erstes Bild
			int[] argb = new int[size * size];
			Integer tint = TINTS.get(ref.getPath());

			for (int y = 0; y < size; y++) {
				for (int x = 0; x < size; x++) {
					int c = y < h ? image.getRGB(x, y) : 0;

					if (tint != null) {
						int r = ((c >> 16) & 0xFF) * ((tint >> 16) & 0xFF) / 255;
						int g = ((c >> 8) & 0xFF) * ((tint >> 8) & 0xFF) / 255;
						int b = (c & 0xFF) * (tint & 0xFF) / 255;
						c = (c & 0xFF000000) | (r << 16) | (g << 8) | b;
					}

					argb[y * size + x] = c;
				}
			}

			return new Img(size, argb);
		} catch (Exception e) {
			return null;
		}
	}

	// ------------------------------------------------------------------ Farbpalette

	private static void ensurePalette(ResourceManager rm) {
		if (palette != null) {
			return;
		}

		List<PaletteEntry> list = new ArrayList<>();

		for (String id : CANDIDATES) {
			Identifier ident = Identifier.parse(id);
			Img img = firstTexture(rm, blockTextures(rm, ident), "front", "side", "all", "north", "particle");

			if (img == null) {
				continue;
			}

			long r = 0, g = 0, b = 0;
			int opaque = 0;

			for (int c : img.argb()) {
				if (((c >>> 24) & 0xFF) >= 250) {
					r += (c >> 16) & 0xFF;
					g += (c >> 8) & 0xFF;
					b += c & 0xFF;
					opaque++;
				}
			}

			if (opaque < img.argb().length * 0.98) {
				continue; // durchsichtige Blöcke taugen nicht als Pixel
			}

			double[] lab = toLab((int) (r / opaque), (int) (g / opaque), (int) (b / opaque));
			list.add(new PaletteEntry(id, lab[0], lab[1], lab[2]));
		}

		palette = list;
		NEAREST_CACHE.clear();
		QuickSchematic.LOGGER.info("Giant-Palette: {} Blöcke", list.size());
	}

	private static int nearest(int rgb) {
		Integer cached = NEAREST_CACHE.get(rgb);

		if (cached != null) {
			return cached;
		}

		double[] lab = toLab((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
		int best = 0;
		double bestDist = Double.MAX_VALUE;

		for (int i = 0; i < palette.size(); i++) {
			PaletteEntry p = palette.get(i);
			double dl = p.l() - lab[0], da = p.a() - lab[1], db = p.b() - lab[2];
			double d = dl * dl + da * da + db * db;

			if (d < bestDist) {
				bestDist = d;
				best = i;
			}
		}

		NEAREST_CACHE.put(rgb, best);
		return best;
	}

	/** sRGB → CIELAB (D65), damit "ähnliche Farbe" so wirkt, wie das Auge es sieht. */
	static double[] toLab(int r8, int g8, int b8) {
		double r = lin(r8 / 255.0), g = lin(g8 / 255.0), b = lin(b8 / 255.0);
		double x = (r * 0.4124 + g * 0.3576 + b * 0.1805) / 0.95047;
		double y = (r * 0.2126 + g * 0.7152 + b * 0.0722);
		double z = (r * 0.0193 + g * 0.1192 + b * 0.9505) / 1.08883;
		x = f(x);
		y = f(y);
		z = f(z);
		return new double[]{116 * y - 16, 500 * (x - y), 200 * (y - z)};
	}

	private static double lin(double c) {
		return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
	}

	private static double f(double t) {
		return t > 0.008856 ? Math.cbrt(t) : (7.787 * t + 16.0 / 116.0);
	}
}
