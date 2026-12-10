package de.quickschematic.client;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;

/**
 * Ordnet Farben dem ähnlichsten Block einer Palette zu (CIELAB-Abstand).
 * Die Blockfarben werden einmal auf dem Hauptthread gelesen; danach ist {@link #nearest} ohne Minecraft nutzbar
 * (z.B. im Hintergrund-Thread). Eine Instanz gehört immer nur einem Thread.
 */
public final class ColorMatcher {
	private final List<String> ids;
	private final double[][] lab;
	private final Map<Integer, Integer> cache = new HashMap<>();

	private ColorMatcher(List<String> ids, double[][] lab) {
		this.ids = ids;
		this.lab = lab;
	}

	/** Muss auf dem Hauptthread aufgerufen werden (liest Texturen). */
	public static ColorMatcher of(Minecraft mc, List<String> ids) {
		double[][] lab = new double[ids.size()][];

		for (int i = 0; i < ids.size(); i++) {
			int rgb = GiantBuilder.blockColor(mc, ids.get(i));
			lab[i] = GiantBuilder.toLab((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
		}

		return new ColorMatcher(List.copyOf(ids), lab);
	}

	public List<String> ids() {
		return ids;
	}

	public int nearest(int rgb) {
		int key = rgb & 0xFCFCFC; // 6 Bit pro Kanal reichen und halten den Cache klein
		Integer cached = cache.get(key);

		if (cached != null) {
			return cached;
		}

		double[] c = GiantBuilder.toLab((key >> 16) & 0xFF, (key >> 8) & 0xFF, key & 0xFF);
		int best = 0;
		double bestD = Double.MAX_VALUE;

		for (int i = 0; i < lab.length; i++) {
			double dl = lab[i][0] - c[0], da = lab[i][1] - c[1], db = lab[i][2] - c[2];
			double d = dl * dl + da * da + db * db;

			if (d < bestD) {
				bestD = d;
				best = i;
			}
		}

		cache.put(key, best);
		return best;
	}
}
