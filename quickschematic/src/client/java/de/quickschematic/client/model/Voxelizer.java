package de.quickschematic.client.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntUnaryOperator;

/**
 * Wandelt ein Dreiecksnetz in Blöcke um.
 *
 * Jedes Dreieck wird dicht abgetastet (Abstand < 1/2 Block). An jedem Punkt wird die Texturfarbe gelesen und
 * dem farblich nächsten Minecraft-Block zugeordnet; jeder Block-Platz nimmt den Block, für den die meisten
 * Punkte "gestimmt" haben (Mehrheitswahl). So entstehen an Farbkanten keine erfundenen Mischfarben.
 * Optional wird das Innere gefüllt (Farbe des nächstgelegenen Oberflächenblocks).
 *
 * Ergebnis-Koordinaten: +X rechts, +Y oben, +Z zum Betrachter (wie glTF) – also der "Blick nach Norden"-Rahmen
 * des Mods: die Vorderseite eines glTF-Modells schaut den Spieler an.
 */
public final class Voxelizer {
	public record Settings(double height, boolean zUp, boolean solid, int maxEdge, int maxVolume) {
	}

	public record Result(int sizeX, int sizeY, int sizeZ, List<String> palette, int[] voxels, int blocks) {
	}

	private Voxelizer() {
	}

	/** Maße des Ergebnisses (x, y, z) bei gegebener Zielhöhe – ohne zu voxelisieren. */
	public static int[] dimensions(Mesh3D mesh, Settings s) {
		double[] b = bounds(mesh, s.zUp());
		double scale = scale(b, s.height());
		return new int[]{
				(int) Math.floor((b[3] - b[0]) * scale) + 1,
				(int) Math.floor((b[4] - b[1]) * scale) + 1,
				(int) Math.floor((b[5] - b[2]) * scale) + 1};
	}

	/**
	 * @param nearest Farbe (RGB) → Index in {@code blockIds}
	 * @param cancelled wird regelmäßig geprüft, damit veraltete Berechnungen abbrechen
	 */
	public static Result voxelize(Mesh3D mesh, Settings s, List<String> blockIds, IntUnaryOperator nearest, java.util.function.BooleanSupplier cancelled) {
		double[] b = bounds(mesh, s.zUp());
		double scale = scale(b, s.height());
		int sx = (int) Math.floor((b[3] - b[0]) * scale) + 1;
		int sy = (int) Math.floor((b[4] - b[1]) * scale) + 1;
		int sz = (int) Math.floor((b[5] - b[2]) * scale) + 1;

		if (sx > s.maxEdge() || sy > s.maxEdge() || sz > s.maxEdge() || (long) sx * sy * sz > s.maxVolume()) {
			throw new IllegalStateException("Zu groß: " + sx + "×" + sy + "×" + sz + " – bitte kleiner skalieren (max. "
					+ s.maxEdge() + " pro Seite, " + s.maxVolume() + " Blöcke im Quader).");
		}

		int volume = sx * sy * sz;
		// Mehrheitswahl (Boyer-Moore) pro Block-Platz: Kandidat + Zähler, 0 = noch leer
		int[] candidate = new int[volume];
		int[] votes = new int[volume];
		boolean[] hit = new boolean[volume];
		float[] a = new float[3], c1 = new float[3], c2 = new float[3];

		for (int t = 0; t < mesh.triangles(); t++) {
			if ((t & 1023) == 0 && cancelled.getAsBoolean()) {
				return null;
			}

			corner(mesh, t, 0, s.zUp(), b, scale, a);
			corner(mesh, t, 1, s.zUp(), b, scale, c1);
			corner(mesh, t, 2, s.zUp(), b, scale, c2);

			double longest = Math.max(dist(a, c1), Math.max(dist(c1, c2), dist(c2, a)));
			int steps = Math.max(1, (int) Math.ceil(longest * 2.2));
			float u0 = mesh.uv(t, 0, 0), v0 = mesh.uv(t, 0, 1);
			float u1 = mesh.uv(t, 1, 0), v1 = mesh.uv(t, 1, 1);
			float u2 = mesh.uv(t, 2, 0), v2 = mesh.uv(t, 2, 1);
			int k0 = mesh.color(t, 0), k1 = mesh.color(t, 1), k2 = mesh.color(t, 2);
			boolean sameColor = k0 == k1 && k1 == k2;

			for (int i = 0; i <= steps; i++) {
				for (int j = 0; j <= steps - i; j++) {
					float w1 = i / (float) steps, w2 = j / (float) steps, w0 = 1 - w1 - w2;
					int x = clamp((int) Math.floor(a[0] * w0 + c1[0] * w1 + c2[0] * w2), sx);
					int y = clamp((int) Math.floor(a[1] * w0 + c1[1] * w1 + c2[1] * w2), sy);
					int z = clamp((int) Math.floor(a[2] * w0 + c1[2] * w1 + c2[2] * w2), sz);
					float u = u0 * w0 + u1 * w1 + u2 * w2;
					float v = v0 * w0 + v1 * w1 + v2 * w2;
					int vertexColor = sameColor ? k0 : lerpColor(k0, k1, k2, w0, w1, w2);
					int color = mesh.sample(t, u, v, vertexColor);

					if ((color >>> 24) < 128) {
						continue; // durchsichtige Stellen (z.B. Blätter-Texturen) bleiben leer
					}

					int idx = (y * sz + z) * sx + x;
					int block = nearest.applyAsInt(color & 0xFFFFFF);
					hit[idx] = true;

					if (votes[idx] == 0) {
						candidate[idx] = block;
						votes[idx] = 1;
					} else if (candidate[idx] == block) {
						votes[idx]++;
					} else {
						votes[idx]--;
					}
				}
			}
		}

		// Farben → Blöcke
		int[] voxels = new int[volume];
		Map<Integer, Integer> compact = new HashMap<>();
		List<String> palette = new ArrayList<>();
		int count = 0;

		for (int i = 0; i < volume; i++) {
			if (!hit[i]) {
				continue;
			}

			int block = candidate[i];
			Integer ci = compact.get(block);

			if (ci == null) {
				palette.add(blockIds.get(block));
				ci = palette.size();
				compact.put(block, ci);
			}

			voxels[i] = ci;
			count++;
		}

		if (s.solid()) {
			count += fillInterior(voxels, sx, sy, sz);
		}

		return new Result(sx, sy, sz, palette, voxels, count);
	}

	/**
	 * Füllt alles, was von außen nicht erreichbar ist. Farbe = nächster Oberflächenblock (Breitensuche),
	 * so sieht auch ein späterer Anschnitt ordentlich aus.
	 * @return Anzahl neu gefüllter Blöcke
	 */
	static int fillInterior(int[] voxels, int sx, int sy, int sz) {
		int volume = voxels.length;
		boolean[] outside = new boolean[volume];
		int[] queue = new int[volume];
		int head = 0, tail = 0;

		// 1) Von allen Randzellen aus die Luft "draußen" markieren
		for (int y = 0; y < sy; y++) {
			for (int z = 0; z < sz; z++) {
				for (int x = 0; x < sx; x++) {
					if (x == 0 || y == 0 || z == 0 || x == sx - 1 || y == sy - 1 || z == sz - 1) {
						int i = (y * sz + z) * sx + x;

						if (voxels[i] == 0 && !outside[i]) {
							outside[i] = true;
							queue[tail++] = i;
						}
					}
				}
			}
		}

		while (head < tail) {
			int i = queue[head++];
			int x = i % sx, z = (i / sx) % sz, y = i / (sx * sz);

			for (int d = 0; d < 6; d++) {
				int j = neighbour(x, y, z, d, sx, sy, sz);

				if (j >= 0 && voxels[j] == 0 && !outside[j]) {
					outside[j] = true;
					queue[tail++] = j;
				}
			}
		}

		// 2) Von der Oberfläche nach innen ausbreiten
		head = 0;
		tail = 0;

		for (int i = 0; i < volume; i++) {
			if (voxels[i] != 0) {
				queue[tail++] = i;
			}
		}

		int filled = 0;

		while (head < tail) {
			int i = queue[head++];
			int x = i % sx, z = (i / sx) % sz, y = i / (sx * sz);

			for (int d = 0; d < 6; d++) {
				int j = neighbour(x, y, z, d, sx, sy, sz);

				if (j >= 0 && voxels[j] == 0 && !outside[j]) {
					voxels[j] = voxels[i];
					filled++;
					queue[tail++] = j;
				}
			}
		}

		return filled;
	}

	private static int neighbour(int x, int y, int z, int d, int sx, int sy, int sz) {
		switch (d) {
			case 0 -> x++;
			case 1 -> x--;
			case 2 -> y++;
			case 3 -> y--;
			case 4 -> z++;
			default -> z--;
		}

		if (x < 0 || y < 0 || z < 0 || x >= sx || y >= sy || z >= sz) {
			return -1;
		}

		return (y * sz + z) * sx + x;
	}

	private static int lerpColor(int c0, int c1, int c2, float w0, float w1, float w2) {
		int out = 0;

		for (int shift = 0; shift <= 24; shift += 8) {
			float v = ((c0 >>> shift) & 0xFF) * w0 + ((c1 >>> shift) & 0xFF) * w1 + ((c2 >>> shift) & 0xFF) * w2;
			out |= Math.max(0, Math.min(255, Math.round(v))) << shift;
		}

		return out;
	}

	/** Ecke eines Dreiecks in Block-Koordinaten. */
	private static void corner(Mesh3D mesh, int t, int corner, boolean zUp, double[] b, double scale, float[] out) {
		double x = mesh.pos(t, corner, 0), y = mesh.pos(t, corner, 1), z = mesh.pos(t, corner, 2);

		if (zUp) { // Z-oben (CAD/STL) → Y-oben
			double oy = y;
			y = z;
			z = -oy;
		}

		out[0] = (float) ((x - b[0]) * scale);
		out[1] = (float) ((y - b[1]) * scale);
		out[2] = (float) ((z - b[2]) * scale);
	}

	/** minX, minY, minZ, maxX, maxY, maxZ nach Achsen-Umrechnung. */
	static double[] bounds(Mesh3D mesh, boolean zUp) {
		double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};

		for (int t = 0; t < mesh.triangles(); t++) {
			for (int c = 0; c < 3; c++) {
				double x = mesh.pos(t, c, 0), y = mesh.pos(t, c, 1), z = mesh.pos(t, c, 2);

				if (zUp) {
					double oy = y;
					y = z;
					z = -oy;
				}

				b[0] = Math.min(b[0], x);
				b[1] = Math.min(b[1], y);
				b[2] = Math.min(b[2], z);
				b[3] = Math.max(b[3], x);
				b[4] = Math.max(b[4], y);
				b[5] = Math.max(b[5], z);
			}
		}

		return b;
	}

	/** Maßstab so, dass die Modellhöhe {@code height} Blöcke ergibt (flache Modelle: längste Seite). */
	private static double scale(double[] b, double height) {
		double h = b[4] - b[1];

		if (h < 1e-6) {
			h = Math.max(b[3] - b[0], b[5] - b[2]);
		}

		// -1e-9: genau "height" Blöcke statt height+1 bei exakt passender Größe
		return h < 1e-9 ? 1 : (height - 1e-6) / h;
	}

	private static double dist(float[] p, float[] q) {
		double dx = p[0] - q[0], dy = p[1] - q[1], dz = p[2] - q[2];
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	private static int clamp(int v, int size) {
		return v < 0 ? 0 : (v >= size ? size - 1 : v);
	}
}
