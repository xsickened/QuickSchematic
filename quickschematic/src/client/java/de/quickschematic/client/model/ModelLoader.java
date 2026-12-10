package de.quickschematic.client.model;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.imageio.ImageIO;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Lädt 3D-Modelle: OBJ (+MTL, Texturen, Vertexfarben), glTF/GLB (eingebettete oder externe Texturen,
 * Knoten-Hierarchie) und STL (ASCII/binär, ohne Farben).
 */
public final class ModelLoader {
	public static final String[] EXTENSIONS = {".obj", ".gltf", ".glb", ".stl"};
	/** Größere Texturen werden verkleinert (spart Speicher, Blöcke sind ohnehin gröber). */
	private static final int MAX_TEXTURE = 2048;

	private ModelLoader() {
	}

	public static boolean supported(Path file) {
		String n = file.getFileName().toString().toLowerCase(Locale.ROOT);

		for (String ext : EXTENSIONS) {
			if (n.endsWith(ext)) {
				return true;
			}
		}

		return false;
	}

	public static Mesh3D load(Path file) throws IOException {
		String n = file.getFileName().toString().toLowerCase(Locale.ROOT);
		Mesh3D mesh;

		if (n.endsWith(".obj")) {
			mesh = loadObj(file);
		} else if (n.endsWith(".glb") || n.endsWith(".gltf")) {
			mesh = loadGltf(file);
		} else if (n.endsWith(".stl")) {
			mesh = loadStl(file);
		} else {
			throw new IOException("Unbekanntes Format: " + file.getFileName());
		}

		if (mesh.triangles() == 0) {
			throw new IOException("Das Modell enthält keine Dreiecke.");
		}

		return mesh;
	}

	// ================================================================== OBJ

	private static Mesh3D loadObj(Path file) throws IOException {
		Mesh3D mesh = new Mesh3D();
		mesh.flipV = true;
		List<float[]> v = new ArrayList<>();
		List<Integer> vc = new ArrayList<>();
		List<float[]> vt = new ArrayList<>();
		Map<String, Integer> materials = new HashMap<>();
		int current = -1;
		Path dir = file.toAbsolutePath().getParent();

		for (String raw : Files.readAllLines(file, StandardCharsets.UTF_8)) {
			String line = raw.strip();

			if (line.isEmpty() || line.charAt(0) == '#') {
				continue;
			}

			String[] t = line.split("\\s+");

			switch (t[0]) {
				case "v" -> {
					v.add(new float[]{f(t[1]), f(t[2]), f(t[3])});
					// Erweiterung: "v x y z r g b" (Vertexfarben, 0..1)
					vc.add(t.length >= 7 ? Mesh3D.argb(f(t[4]), f(t[5]), f(t[6]), 1) : 0xFFFFFFFF);
				}
				case "vt" -> vt.add(new float[]{f(t[1]), t.length > 2 ? f(t[2]) : 0});
				case "mtllib" -> {
					String name = line.substring(6).strip();

					try {
						loadMtl(resolve(dir, name), mesh, materials);
					} catch (IOException e) {
						// fehlende MTL ist kein Abbruchgrund – dann eben ohne Farben
					}
				}
				case "usemtl" -> {
					String name = t.length > 1 ? line.substring(6).strip() : "";
					current = materials.getOrDefault(name, -1);
				}
				case "f" -> {
					int n = t.length - 1;

					if (n < 3) {
						continue;
					}

					int[] vi = new int[n];
					int[] ti = new int[n];

					for (int i = 0; i < n; i++) {
						String[] parts = t[i + 1].split("/");
						vi[i] = index(parts[0], v.size());
						ti[i] = parts.length > 1 && !parts[1].isEmpty() ? index(parts[1], vt.size()) : -1;
					}

					// Polygon als Fächer triangulieren
					for (int i = 1; i + 1 < n; i++) {
						int a = vi[0], b = vi[i], c = vi[i + 1];

						if (a < 0 || b < 0 || c < 0 || a >= v.size() || b >= v.size() || c >= v.size()) {
							continue;
						}

						mesh.add(v.get(a), v.get(b), v.get(c),
								uv(vt, ti[0]), uv(vt, ti[i]), uv(vt, ti[i + 1]),
								vc.get(a), vc.get(b), vc.get(c), current);
					}
				}
				default -> {
				}
			}
		}

		return mesh;
	}

	private static float[] uv(List<float[]> vt, int i) {
		return i >= 0 && i < vt.size() ? vt.get(i) : null;
	}

	/** OBJ-Indizes: 1-basiert, negativ = relativ vom Ende. */
	private static int index(String s, int size) {
		try {
			int i = Integer.parseInt(s);
			return i < 0 ? size + i : i - 1;
		} catch (NumberFormatException e) {
			return -1;
		}
	}

	private static float f(String s) {
		try {
			return Float.parseFloat(s);
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	private static void loadMtl(Path file, Mesh3D mesh, Map<String, Integer> out) throws IOException {
		Path dir = file.toAbsolutePath().getParent();
		String name = null;
		float[] kd = {0.8f, 0.8f, 0.8f};
		float alpha = 1;
		Path texture = null;

		List<String> lines = new ArrayList<>(Files.readAllLines(file, StandardCharsets.UTF_8));
		lines.add("newmtl __ende__");

		for (String raw : lines) {
			String line = raw.strip();

			if (line.isEmpty() || line.charAt(0) == '#') {
				continue;
			}

			String[] t = line.split("\\s+");
			String key = t[0].toLowerCase(Locale.ROOT);

			switch (key) {
				case "newmtl" -> {
					if (name != null) {
						out.put(name, mesh.addMaterial(material(name, kd, alpha, texture)));
					}

					name = line.substring(6).strip();
					kd = new float[]{0.8f, 0.8f, 0.8f};
					alpha = 1;
					texture = null;
				}
				case "kd" -> {
					if (t.length >= 4) {
						kd = new float[]{f(t[1]), f(t[2]), f(t[3])};
					}
				}
				case "d" -> alpha = t.length > 1 ? f(t[1]) : 1;
				case "map_kd" -> texture = textureFile(dir, line.substring(t[0].length()).strip());
				default -> {
				}
			}
		}
	}

	private static Mesh3D.Material material(String name, float[] kd, float alpha, Path texture) {
		if (texture != null) {
			try {
				int[][] tex = new int[1][];
				int[] size = new int[2];
				tex[0] = readImage(Files.readAllBytes(texture), size);

				if (tex[0] != null) {
					// Mit Textur zählt nur die Textur – viele Exporter setzen Kd=0.8, das würde alles abdunkeln
					return new Mesh3D.Material(name, 0xFFFFFFFF, tex[0], size[0], size[1]);
				}
			} catch (IOException e) {
				// Textur fehlt → Materialfarbe
			}
		}

		return new Mesh3D.Material(name, Mesh3D.argb(kd[0], kd[1], kd[2], alpha), null, 0, 0);
	}

	/** "map_Kd -s 1 1 1 bild datei.png" → findet die Datei (auch mit Leerzeichen oder Windows-Pfaden). */
	private static Path textureFile(Path dir, String spec) {
		String s = spec.replace('\\', '/');
		Path full = resolve(dir, s);

		if (Files.isRegularFile(full)) {
			return full;
		}

		String[] tokens = s.split("\\s+");

		for (int start = 0; start < tokens.length; start++) {
			String candidate = String.join(" ", java.util.Arrays.copyOfRange(tokens, start, tokens.length));
			Path p = resolve(dir, candidate);

			if (Files.isRegularFile(p)) {
				return p;
			}

			// nur Dateiname im Modellordner
			Path byName = dir.resolve(Path.of(candidate).getFileName().toString());

			if (Files.isRegularFile(byName)) {
				return byName;
			}
		}

		return null;
	}

	private static Path resolve(Path dir, String name) {
		try {
			Path p = Path.of(name.replace('\\', '/'));
			return p.isAbsolute() ? p : dir.resolve(p).normalize();
		} catch (Exception e) {
			return dir.resolve("__ungueltig__");
		}
	}

	// ================================================================== STL

	private static Mesh3D loadStl(Path file) throws IOException {
		byte[] data = Files.readAllBytes(file);
		Mesh3D mesh = new Mesh3D();
		int material = mesh.addMaterial(new Mesh3D.Material("stl", 0xFFC8C8C8, null, 0, 0));

		boolean binary = data.length >= 84;

		if (binary) {
			ByteBuffer bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
			long count = bb.getInt(80) & 0xFFFFFFFFL;
			binary = 84 + count * 50 == data.length;

			if (binary) {
				for (int i = 0; i < count; i++) {
					int o = 84 + i * 50 + 12; // Normale überspringen
					float[][] p = new float[3][];

					for (int k = 0; k < 3; k++) {
						p[k] = new float[]{bb.getFloat(o + k * 12), bb.getFloat(o + k * 12 + 4), bb.getFloat(o + k * 12 + 8)};
					}

					mesh.add(p[0], p[1], p[2], null, null, null, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, material);
				}

				return mesh;
			}
		}

		// ASCII
		List<float[]> verts = new ArrayList<>(3);

		for (String raw : new String(data, StandardCharsets.UTF_8).split("\\R")) {
			String[] t = raw.strip().split("\\s+");

			if (t.length >= 4 && t[0].equalsIgnoreCase("vertex")) {
				verts.add(new float[]{f(t[1]), f(t[2]), f(t[3])});

				if (verts.size() == 3) {
					mesh.add(verts.get(0), verts.get(1), verts.get(2), null, null, null, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, material);
					verts.clear();
				}
			} else if (t[0].equalsIgnoreCase("endfacet")) {
				verts.clear();
			}
		}

		return mesh;
	}

	// ================================================================== glTF / GLB

	private static final class Gltf {
		JsonObject json;
		byte[] glbBin;
		Path dir;
		final Map<Integer, byte[]> buffers = new HashMap<>();
		final Map<Integer, Integer> materialIndex = new HashMap<>();
		Mesh3D mesh;
	}

	private static Mesh3D loadGltf(Path file) throws IOException {
		byte[] data = Files.readAllBytes(file);
		Gltf g = new Gltf();
		g.dir = file.toAbsolutePath().getParent();
		g.mesh = new Mesh3D();
		g.mesh.flipV = false;

		ByteBuffer bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);

		if (data.length >= 12 && bb.getInt(0) == 0x46546C67) { // "glTF"
			int length = Math.min(bb.getInt(8), data.length);
			int offset = 12;

			while (offset + 8 <= length) {
				int chunkLength = bb.getInt(offset);
				int chunkType = bb.getInt(offset + 4);
				int start = offset + 8;

				if (chunkType == 0x4E4F534A) { // JSON
					g.json = JsonParser.parseString(new String(data, start, chunkLength, StandardCharsets.UTF_8)).getAsJsonObject();
				} else if (chunkType == 0x004E4942) { // BIN
					g.glbBin = java.util.Arrays.copyOfRange(data, start, start + chunkLength);
				}

				offset = start + chunkLength;
			}
		} else {
			g.json = JsonParser.parseString(new String(data, StandardCharsets.UTF_8)).getAsJsonObject();
		}

		if (g.json == null) {
			throw new IOException("Ungültige glTF-Datei");
		}

		if (g.json.has("extensionsRequired")) {
			for (JsonElement e : g.json.getAsJsonArray("extensionsRequired")) {
				String ext = e.getAsString();

				if (ext.contains("draco") || ext.contains("meshopt")) {
					throw new IOException("Komprimierte glTF-Modelle (" + ext + ") werden nicht unterstützt – bitte ohne Kompression exportieren.");
				}
			}
		}

		JsonArray nodes = arr(g.json, "nodes");
		List<Integer> roots = new ArrayList<>();

		if (g.json.has("scenes") && arr(g.json, "scenes").size() > 0) {
			int scene = g.json.has("scene") ? g.json.get("scene").getAsInt() : 0;
			JsonObject s = arr(g.json, "scenes").get(Math.min(scene, arr(g.json, "scenes").size() - 1)).getAsJsonObject();

			for (JsonElement n : arr(s, "nodes")) {
				roots.add(n.getAsInt());
			}
		} else {
			for (int i = 0; i < nodes.size(); i++) {
				roots.add(i); // ohne Szene: alle Knoten (vereinfachend)
			}
		}

		if (nodes.size() == 0) {
			// Nur Meshes ohne Knoten
			for (int m = 0; m < arr(g.json, "meshes").size(); m++) {
				addMesh(g, m, identity());
			}
		}

		for (int root : roots) {
			walk(g, nodes, root, identity(), 0);
		}

		return g.mesh;
	}

	private static void walk(Gltf g, JsonArray nodes, int index, double[] parent, int depth) throws IOException {
		if (index < 0 || index >= nodes.size() || depth > 64) {
			return;
		}

		JsonObject node = nodes.get(index).getAsJsonObject();
		double[] world = mul(parent, localMatrix(node));

		if (node.has("mesh")) {
			addMesh(g, node.get("mesh").getAsInt(), world);
		}

		for (JsonElement child : arr(node, "children")) {
			walk(g, nodes, child.getAsInt(), world, depth + 1);
		}
	}

	private static void addMesh(Gltf g, int meshIndex, double[] m) throws IOException {
		JsonObject mesh = arr(g.json, "meshes").get(meshIndex).getAsJsonObject();

		for (JsonElement pe : arr(mesh, "primitives")) {
			JsonObject prim = pe.getAsJsonObject();
			int mode = prim.has("mode") ? prim.get("mode").getAsInt() : 4;

			if (mode != 4 && mode != 5 && mode != 6) {
				continue; // Punkte/Linien
			}

			JsonObject attr = prim.getAsJsonObject("attributes");

			if (attr == null || !attr.has("POSITION")) {
				continue;
			}

			float[] pos = readAccessor(g, attr.get("POSITION").getAsInt());
			int texCoordSet = 0;
			int material = -1;

			if (prim.has("material")) {
				int mi = prim.get("material").getAsInt();
				material = material(g, mi);
				JsonObject mat = arr(g.json, "materials").get(mi).getAsJsonObject();
				JsonObject pbr = mat.getAsJsonObject("pbrMetallicRoughness");

				if (pbr != null && pbr.has("baseColorTexture") && pbr.getAsJsonObject("baseColorTexture").has("texCoord")) {
					texCoordSet = pbr.getAsJsonObject("baseColorTexture").get("texCoord").getAsInt();
				}
			}

			float[] uv = attr.has("TEXCOORD_" + texCoordSet) ? readAccessor(g, attr.get("TEXCOORD_" + texCoordSet).getAsInt()) : null;
			float[] col = null;
			int colComponents = 0;

			if (attr.has("COLOR_0")) {
				int ci = attr.get("COLOR_0").getAsInt();
				col = readAccessor(g, ci);
				colComponents = components(arr(g.json, "accessors").get(ci).getAsJsonObject().get("type").getAsString());
			}

			int vertexCount = pos.length / 3;
			int[] indices;

			if (prim.has("indices")) {
				float[] idx = readAccessor(g, prim.get("indices").getAsInt());
				indices = new int[idx.length];

				for (int i = 0; i < idx.length; i++) {
					indices[i] = (int) idx[i];
				}
			} else {
				indices = new int[vertexCount];

				for (int i = 0; i < vertexCount; i++) {
					indices[i] = i;
				}
			}

			// Transformierte Positionen
			float[][] p = new float[vertexCount][];

			for (int i = 0; i < vertexCount; i++) {
				double x = pos[i * 3], y = pos[i * 3 + 1], z = pos[i * 3 + 2];
				p[i] = new float[]{
						(float) (m[0] * x + m[4] * y + m[8] * z + m[12]),
						(float) (m[1] * x + m[5] * y + m[9] * z + m[13]),
						(float) (m[2] * x + m[6] * y + m[10] * z + m[14])};
			}

			int triCount = switch (mode) {
				case 4 -> indices.length / 3;
				default -> Math.max(0, indices.length - 2);
			};

			for (int t = 0; t < triCount; t++) {
				int a, b, c;

				if (mode == 4) {
					a = indices[t * 3];
					b = indices[t * 3 + 1];
					c = indices[t * 3 + 2];
				} else if (mode == 5) { // Strip
					a = indices[t];
					b = indices[t + 1 + (t & 1)];
					c = indices[t + 2 - (t & 1)];
				} else { // Fan
					a = indices[0];
					b = indices[t + 1];
					c = indices[t + 2];
				}

				if (a >= vertexCount || b >= vertexCount || c >= vertexCount || a < 0 || b < 0 || c < 0) {
					continue;
				}

				g.mesh.add(p[a], p[b], p[c], uvAt(uv, a), uvAt(uv, b), uvAt(uv, c),
						colorAt(col, colComponents, a), colorAt(col, colComponents, b), colorAt(col, colComponents, c), material);
			}
		}
	}

	private static float[] uvAt(float[] uv, int i) {
		return uv == null || i * 2 + 1 >= uv.length ? null : new float[]{uv[i * 2], uv[i * 2 + 1]};
	}

	private static int colorAt(float[] col, int comps, int i) {
		if (col == null || comps < 3 || (i + 1) * comps > col.length) {
			return 0xFFFFFFFF;
		}

		int o = i * comps;
		return Mesh3D.argb(col[o], col[o + 1], col[o + 2], comps > 3 ? col[o + 3] : 1);
	}

	private static int material(Gltf g, int index) throws IOException {
		Integer cached = g.materialIndex.get(index);

		if (cached != null) {
			return cached;
		}

		JsonObject mat = arr(g.json, "materials").get(index).getAsJsonObject();
		String name = mat.has("name") ? mat.get("name").getAsString() : "material" + index;
		int color = 0xFFFFFFFF;
		int[] tex = null;
		int[] size = new int[2];
		JsonObject pbr = mat.getAsJsonObject("pbrMetallicRoughness");

		if (pbr != null) {
			if (pbr.has("baseColorFactor")) {
				JsonArray f = pbr.getAsJsonArray("baseColorFactor");
				// Faktoren sind linear → für die Anzeige grob nach sRGB
				color = Mesh3D.argb(srgb(f.get(0).getAsFloat()), srgb(f.get(1).getAsFloat()), srgb(f.get(2).getAsFloat()),
						f.size() > 3 ? f.get(3).getAsFloat() : 1);
			}

			if (pbr.has("baseColorTexture")) {
				tex = texture(g, pbr.getAsJsonObject("baseColorTexture").get("index").getAsInt(), size);
			}
		}

		// Alte Exporter: KHR_materials_pbrSpecularGlossiness
		if (tex == null && mat.has("extensions")) {
			JsonObject sg = mat.getAsJsonObject("extensions").getAsJsonObject("KHR_materials_pbrSpecularGlossiness");

			if (sg != null && sg.has("diffuseTexture")) {
				tex = texture(g, sg.getAsJsonObject("diffuseTexture").get("index").getAsInt(), size);
			}
		}

		int idx = g.mesh.addMaterial(new Mesh3D.Material(name, color, tex, size[0], size[1]));
		g.materialIndex.put(index, idx);
		return idx;
	}

	private static float srgb(float linear) {
		return linear <= 0.0031308f ? linear * 12.92f : (float) (1.055 * Math.pow(linear, 1 / 2.4) - 0.055);
	}

	private static int[] texture(Gltf g, int textureIndex, int[] size) {
		try {
			JsonObject texture = arr(g.json, "textures").get(textureIndex).getAsJsonObject();

			if (!texture.has("source")) {
				return null;
			}

			JsonObject image = arr(g.json, "images").get(texture.get("source").getAsInt()).getAsJsonObject();
			byte[] bytes;

			if (image.has("bufferView")) {
				bytes = bufferView(g, image.get("bufferView").getAsInt());
			} else if (image.has("uri")) {
				bytes = uri(g, image.get("uri").getAsString());
			} else {
				return null;
			}

			return readImage(bytes, size);
		} catch (Exception e) {
			return null; // z.B. WebP/KTX2 – dann nur Materialfarbe
		}
	}

	private static byte[] buffer(Gltf g, int index) throws IOException {
		byte[] cached = g.buffers.get(index);

		if (cached != null) {
			return cached;
		}

		JsonObject buf = arr(g.json, "buffers").get(index).getAsJsonObject();
		byte[] data;

		if (buf.has("uri")) {
			data = uri(g, buf.get("uri").getAsString());
		} else if (g.glbBin != null) {
			data = g.glbBin;
		} else {
			throw new IOException("glTF-Puffer " + index + " fehlt");
		}

		g.buffers.put(index, data);
		return data;
	}

	private static byte[] uri(Gltf g, String uri) throws IOException {
		if (uri.startsWith("data:")) {
			int comma = uri.indexOf(',');
			return Base64.getDecoder().decode(uri.substring(comma + 1));
		}

		String decoded = java.net.URLDecoder.decode(uri.replace("+", "%2B"), StandardCharsets.UTF_8);
		return Files.readAllBytes(resolve(g.dir, decoded));
	}

	private static byte[] bufferView(Gltf g, int index) throws IOException {
		JsonObject view = arr(g.json, "bufferViews").get(index).getAsJsonObject();
		byte[] buf = buffer(g, view.get("buffer").getAsInt());
		int offset = view.has("byteOffset") ? view.get("byteOffset").getAsInt() : 0;
		int length = view.get("byteLength").getAsInt();
		return java.util.Arrays.copyOfRange(buf, offset, offset + length);
	}

	/** Liest einen Accessor als float[] (Ganzzahlen ggf. normalisiert). */
	private static float[] readAccessor(Gltf g, int index) throws IOException {
		JsonObject acc = arr(g.json, "accessors").get(index).getAsJsonObject();
		int count = acc.get("count").getAsInt();
		int comps = components(acc.get("type").getAsString());
		int type = acc.get("componentType").getAsInt();
		boolean normalized = acc.has("normalized") && acc.get("normalized").getAsBoolean();
		float[] out = new float[count * comps];

		if (!acc.has("bufferView")) {
			return out; // laut Spezifikation: alles 0
		}

		JsonObject view = arr(g.json, "bufferViews").get(acc.get("bufferView").getAsInt()).getAsJsonObject();
		byte[] buf = buffer(g, view.get("buffer").getAsInt());
		int base = (view.has("byteOffset") ? view.get("byteOffset").getAsInt() : 0)
				+ (acc.has("byteOffset") ? acc.get("byteOffset").getAsInt() : 0);
		int size = switch (type) {
			case 5120, 5121 -> 1;
			case 5122, 5123 -> 2;
			default -> 4;
		};
		int stride = view.has("byteStride") ? view.get("byteStride").getAsInt() : size * comps;
		ByteBuffer bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN);

		for (int i = 0; i < count; i++) {
			for (int c = 0; c < comps; c++) {
				int o = base + i * stride + c * size;
				float value = switch (type) {
					case 5126 -> bb.getFloat(o);
					case 5121 -> normalized ? (bb.get(o) & 0xFF) / 255f : bb.get(o) & 0xFF;
					case 5120 -> normalized ? Math.max(bb.get(o) / 127f, -1) : bb.get(o);
					case 5123 -> normalized ? (bb.getShort(o) & 0xFFFF) / 65535f : bb.getShort(o) & 0xFFFF;
					case 5122 -> normalized ? Math.max(bb.getShort(o) / 32767f, -1) : bb.getShort(o);
					case 5125 -> (float) (bb.getInt(o) & 0xFFFFFFFFL);
					default -> 0;
				};
				out[i * comps + c] = value;
			}
		}

		return out;
	}

	private static int components(String type) {
		return switch (type) {
			case "SCALAR" -> 1;
			case "VEC2" -> 2;
			case "VEC3" -> 3;
			case "VEC4", "MAT2" -> 4;
			case "MAT3" -> 9;
			case "MAT4" -> 16;
			default -> 1;
		};
	}

	private static JsonArray arr(JsonObject o, String key) {
		return o != null && o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new JsonArray();
	}

	// ------------------------------------------------------------------ Matrizen (spaltenweise, wie glTF)

	private static double[] identity() {
		return new double[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
	}

	private static double[] localMatrix(JsonObject node) {
		if (node.has("matrix")) {
			JsonArray a = node.getAsJsonArray("matrix");
			double[] m = new double[16];

			for (int i = 0; i < 16; i++) {
				m[i] = a.get(i).getAsDouble();
			}

			return m;
		}

		double tx = 0, ty = 0, tz = 0, qx = 0, qy = 0, qz = 0, qw = 1, sx = 1, sy = 1, sz = 1;

		if (node.has("translation")) {
			JsonArray t = node.getAsJsonArray("translation");
			tx = t.get(0).getAsDouble();
			ty = t.get(1).getAsDouble();
			tz = t.get(2).getAsDouble();
		}

		if (node.has("rotation")) {
			JsonArray r = node.getAsJsonArray("rotation");
			qx = r.get(0).getAsDouble();
			qy = r.get(1).getAsDouble();
			qz = r.get(2).getAsDouble();
			qw = r.get(3).getAsDouble();
		}

		if (node.has("scale")) {
			JsonArray s = node.getAsJsonArray("scale");
			sx = s.get(0).getAsDouble();
			sy = s.get(1).getAsDouble();
			sz = s.get(2).getAsDouble();
		}

		// R aus Quaternion, dann M = T * R * S (spaltenweise)
		double xx = qx * qx, yy = qy * qy, zz = qz * qz, xy = qx * qy, xz = qx * qz, yz = qy * qz, wx = qw * qx, wy = qw * qy, wz = qw * qz;
		return new double[]{
				(1 - 2 * (yy + zz)) * sx, 2 * (xy + wz) * sx, 2 * (xz - wy) * sx, 0,
				2 * (xy - wz) * sy, (1 - 2 * (xx + zz)) * sy, 2 * (yz + wx) * sy, 0,
				2 * (xz + wy) * sz, 2 * (yz - wx) * sz, (1 - 2 * (xx + yy)) * sz, 0,
				tx, ty, tz, 1};
	}

	private static double[] mul(double[] a, double[] b) {
		double[] r = new double[16];

		for (int col = 0; col < 4; col++) {
			for (int row = 0; row < 4; row++) {
				double s = 0;

				for (int k = 0; k < 4; k++) {
					s += a[k * 4 + row] * b[col * 4 + k];
				}

				r[col * 4 + row] = s;
			}
		}

		return r;
	}

	// ------------------------------------------------------------------ Bilder

	/** Dekodiert PNG/JPEG/BMP/GIF zu ARGB; size[0]=Breite, size[1]=Höhe. null bei unbekanntem Format. */
	static int[] readImage(byte[] bytes, int[] size) throws IOException {
		BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));

		if (img == null) {
			return null;
		}

		int w = img.getWidth(), h = img.getHeight();
		int step = Math.max(1, (int) Math.ceil(Math.max(w, h) / (double) MAX_TEXTURE));
		int tw = w / step, th = h / step;
		int[] out = new int[tw * th];

		for (int y = 0; y < th; y++) {
			for (int x = 0; x < tw; x++) {
				out[y * tw + x] = img.getRGB(x * step, y * step);
			}
		}

		size[0] = tw;
		size[1] = th;
		return out;
	}
}
