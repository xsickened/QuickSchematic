package de.quickschematic.client;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;

import de.quickschematic.Placement;

/**
 * Halbtransparente "Hologramm"-Vorschau: jeder Block als farbiger, durchscheinender Würfel
 * (Farbe = Durchschnitt seiner echten Textur). Innenflächen zwischen vollen Blöcken werden
 * weggelassen, damit auch große Bauten flüssig bleiben.
 *
 * Das Mesh liegt bereits gedreht vor; Ursprung = kleinste Ecke der Platzierung.
 */
public final class GhostMesh {
	/** Mehr Flächen pro Bild würden die FPS spürbar drücken – dann nur noch Umriss. */
	public static final int MAX_QUADS = 120_000;
	public static final int ALPHA = 115;
	private static final float EPS = 0.004f;

	private final float[] vertices; // 12 Floats (4 Ecken × xyz) pro Fläche
	private final int[] colors;     // ARGB pro Fläche
	private final int quads;

	private GhostMesh(float[] vertices, int[] colors, int quads) {
		this.vertices = vertices;
		this.colors = colors;
		this.quads = quads;
	}

	public int quads() {
		return quads;
	}

	/**
	 * @param voxels   0 = Luft, k = palette[k-1]; Index (y*sz+z)*sx+x (ungedreht)
	 * @param steps    Drehung in 90°-Schritten im Uhrzeigersinn
	 * @return Mesh oder null, wenn es zu groß wäre
	 */
	public static GhostMesh build(Minecraft mc, int sx, int sy, int sz, List<String> palette, int[] voxels, int steps) {
		if (voxels == null || voxels.length != sx * sy * sz || voxels.length == 0) {
			return null;
		}

		int n = palette.size() + 1;
		int[] color = new int[n];
		boolean[] full = new boolean[n];

		for (int i = 1; i < n; i++) {
			color[i] = GiantBuilder.blockColor(mc, palette.get(i - 1));
			full[i] = GiantBuilder.isFullCube(mc, palette.get(i - 1));
		}

		// In gedrehtes Raster umsortieren
		int rx = (steps & 1) == 0 ? sx : sz;
		int rz = (steps & 1) == 0 ? sz : sx;
		int[] grid = new int[rx * sy * rz];

		for (int y = 0; y < sy; y++) {
			for (int z = 0; z < sz; z++) {
				for (int x = 0; x < sx; x++) {
					int v = voxels[(y * sz + z) * sx + x];

					if (v > 0 && v < n) {
						int nx = Placement.rotX(x, z, sx, sz, steps);
						int nz = Placement.rotZ(x, z, sx, sz, steps);
						grid[(y * rz + nz) * rx + nx] = v;
					}
				}
			}
		}

		Builder b = new Builder();

		for (int y = 0; y < sy; y++) {
			for (int z = 0; z < rz; z++) {
				for (int x = 0; x < rx; x++) {
					int v = grid[(y * rz + z) * rx + x];

					if (v == 0) {
						continue;
					}

					int c = color[v];

					if (!full[v]) {
						// kleiner Block: eingerückter Würfel, alle Seiten
						b.cube(x + 0.25f, y, z + 0.25f, x + 0.75f, y + 0.7f, z + 0.75f, c, 0x3F);
					} else {
						int faces = 0;
						faces |= open(grid, full, rx, sy, rz, x, y + 1, z) ? UP : 0;
						faces |= open(grid, full, rx, sy, rz, x, y - 1, z) ? DOWN : 0;
						faces |= open(grid, full, rx, sy, rz, x, y, z - 1) ? NORTH : 0;
						faces |= open(grid, full, rx, sy, rz, x, y, z + 1) ? SOUTH : 0;
						faces |= open(grid, full, rx, sy, rz, x - 1, y, z) ? WEST : 0;
						faces |= open(grid, full, rx, sy, rz, x + 1, y, z) ? EAST : 0;

						if (faces != 0) {
							// minimal größer, damit nichts mit echten Blöcken flimmert (z.B. beim Umfärben)
							b.cube(x - EPS, y - EPS, z - EPS, x + 1 + EPS, y + 1 + EPS, z + 1 + EPS, c, faces);
						}
					}

					if (b.quads > MAX_QUADS) {
						return null;
					}
				}
			}
		}

		return new GhostMesh(b.vertices, b.colors, b.quads);
	}

	private static boolean open(int[] grid, boolean[] full, int rx, int sy, int rz, int x, int y, int z) {
		if (x < 0 || y < 0 || z < 0 || x >= rx || y >= sy || z >= rz) {
			return true;
		}

		int v = grid[(y * rz + z) * rx + x];
		return v == 0 || !full[v];
	}

	/** Zeichnet das Mesh; poseStack muss bereits auf die kleinste Ecke verschoben sein. */
	public void emit(PoseStack.Pose pose, VertexConsumer vc) {
		for (int q = 0; q < quads; q++) {
			int o = q * 12;
			int c = colors[q];
			vc.addVertex(pose, vertices[o], vertices[o + 1], vertices[o + 2]).setColor(c);
			vc.addVertex(pose, vertices[o + 3], vertices[o + 4], vertices[o + 5]).setColor(c);
			vc.addVertex(pose, vertices[o + 6], vertices[o + 7], vertices[o + 8]).setColor(c);
			vc.addVertex(pose, vertices[o + 9], vertices[o + 10], vertices[o + 11]).setColor(c);
		}
	}

	private static final int UP = 1, DOWN = 2, NORTH = 4, SOUTH = 8, WEST = 16, EAST = 32;

	private static final class Builder {
		float[] vertices = new float[12 * 1024];
		int[] colors = new int[1024];
		int quads;

		void cube(float x0, float y0, float z0, float x1, float y1, float z1, int rgb, int faces) {
			// Schattierung wie im Spiel: oben hell, unten dunkel, Seiten dazwischen
			if ((faces & NORTH) != 0) quad(shade(rgb, 0.80f), x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0);
			if ((faces & SOUTH) != 0) quad(shade(rgb, 0.80f), x1, y0, z1, x0, y0, z1, x0, y1, z1, x1, y1, z1);
			if ((faces & WEST) != 0) quad(shade(rgb, 0.65f), x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1);
			if ((faces & EAST) != 0) quad(shade(rgb, 0.65f), x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0);
			if ((faces & UP) != 0) quad(shade(rgb, 1.00f), x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1);
			if ((faces & DOWN) != 0) quad(shade(rgb, 0.50f), x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0);
		}

		private static int shade(int rgb, float f) {
			int r = Math.min(255, (int) (((rgb >> 16) & 0xFF) * f));
			int g = Math.min(255, (int) (((rgb >> 8) & 0xFF) * f));
			int b = Math.min(255, (int) ((rgb & 0xFF) * f));
			return ALPHA << 24 | r << 16 | g << 8 | b;
		}

		private void quad(int color, float... p) {
			if (quads == colors.length) {
				colors = java.util.Arrays.copyOf(colors, colors.length * 2);
				vertices = java.util.Arrays.copyOf(vertices, vertices.length * 2);
			}

			System.arraycopy(p, 0, vertices, quads * 12, 12);
			colors[quads++] = color;
		}
	}
}
