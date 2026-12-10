package de.quickschematic.client.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Formatunabhängiges Dreiecksnetz: pro Dreieck 3 Ecken mit Position, UV und Farbe sowie ein Material.
 * Bewusst ohne Minecraft-Klassen, damit Laden/Voxelisieren auch im Hintergrund-Thread laufen kann.
 */
public final class Mesh3D {
	/** Farbe (ARGB, Multiplikator) und optionale Textur (ARGB-Pixel, Zeile für Zeile von oben). */
	public record Material(String name, int color, int[] texture, int width, int height) {
		public boolean hasTexture() {
			return texture != null && width > 0 && height > 0;
		}
	}

	/** OBJ: v=0 ist unten im Bild → beim Abtasten spiegeln. glTF: v=0 ist oben. */
	public boolean flipV;

	private float[] pos = new float[9 * 256];   // 3 Ecken × xyz
	private float[] uv = new float[6 * 256];    // 3 Ecken × uv (NaN = keine UV)
	private int[] col = new int[3 * 256];       // 3 Ecken × ARGB
	private int[] mat = new int[256];
	private int triangles;
	public final List<Material> materials = new ArrayList<>();

	public int triangles() {
		return triangles;
	}

	public int addMaterial(Material m) {
		materials.add(m);
		return materials.size() - 1;
	}

	/** Fügt ein Dreieck hinzu. uvA..uvC dürfen null sein, Farben 0xFFFFFFFF = neutral. */
	public void add(float[] a, float[] b, float[] c, float[] uvA, float[] uvB, float[] uvC, int colA, int colB, int colC, int material) {
		if (triangles == mat.length) {
			int n = mat.length * 2;
			pos = Arrays.copyOf(pos, n * 9);
			uv = Arrays.copyOf(uv, n * 6);
			col = Arrays.copyOf(col, n * 3);
			mat = Arrays.copyOf(mat, n);
		}

		int p = triangles * 9, u = triangles * 6, c3 = triangles * 3;
		System.arraycopy(a, 0, pos, p, 3);
		System.arraycopy(b, 0, pos, p + 3, 3);
		System.arraycopy(c, 0, pos, p + 6, 3);
		putUv(u, uvA);
		putUv(u + 2, uvB);
		putUv(u + 4, uvC);
		col[c3] = colA;
		col[c3 + 1] = colB;
		col[c3 + 2] = colC;
		mat[triangles] = material;
		triangles++;
	}

	private void putUv(int at, float[] t) {
		uv[at] = t == null ? Float.NaN : t[0];
		uv[at + 1] = t == null ? Float.NaN : t[1];
	}

	/** Position einer Ecke (corner 0..2), Achse 0..2. */
	public float pos(int tri, int corner, int axis) {
		return pos[tri * 9 + corner * 3 + axis];
	}

	public float uv(int tri, int corner, int axis) {
		return uv[tri * 6 + corner * 2 + axis];
	}

	public int color(int tri, int corner) {
		return col[tri * 3 + corner];
	}

	public int material(int tri) {
		return mat[tri];
	}

	/** Farbe eines Oberflächenpunkts: Textur (falls vorhanden) × Materialfarbe × Vertexfarbe. */
	public int sample(int tri, float u, float v, int vertexColor) {
		int m = mat[tri];
		Material material = m >= 0 && m < materials.size() ? materials.get(m) : null;
		int base = material == null ? 0xFFC8C8C8 : material.color();

		if (material != null && material.hasTexture() && !Float.isNaN(u) && !Float.isNaN(v)) {
			float tv = flipV ? 1 - v : v;
			int x = Math.floorMod((int) Math.floor(u * material.width()), material.width());
			int y = Math.floorMod((int) Math.floor(tv * material.height()), material.height());
			int tex = material.texture()[y * material.width() + x];
			base = multiply(tex, material.color());
		}

		return vertexColor == 0xFFFFFFFF ? base : multiply(base, vertexColor);
	}

	public static int multiply(int a, int b) {
		int al = ((a >>> 24) * (b >>> 24)) / 255;
		int r = (((a >> 16) & 0xFF) * ((b >> 16) & 0xFF)) / 255;
		int g = (((a >> 8) & 0xFF) * ((b >> 8) & 0xFF)) / 255;
		int bl = ((a & 0xFF) * (b & 0xFF)) / 255;
		return al << 24 | r << 16 | g << 8 | bl;
	}

	public static int argb(float r, float g, float b, float a) {
		return clamp(a) << 24 | clamp(r) << 16 | clamp(g) << 8 | clamp(b);
	}

	private static int clamp(float f) {
		return Math.max(0, Math.min(255, Math.round(f * 255)));
	}
}
