package de.quickschematic.client.screen;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import de.quickschematic.client.GradientTool;
import de.quickschematic.client.QuickSchematicClient;
import de.quickschematic.client.model.Mesh3D;
import de.quickschematic.client.model.ModelImport;
import de.quickschematic.client.model.Voxelizer;

/** 3D-Modell wählen, Größe/Achse/Füllung/Palette einstellen und Vorschau starten. */
public class ModelScreen extends Screen {
	private List<Path> files = List.of();
	private int page;
	private int rows;
	private Mesh3D dimsMesh;
	private String dimsKey;
	private int[] dims;

	public ModelScreen() {
		super(Component.literal("3D-Modell einfügen"));
	}

	@Override
	protected void init() {
		files = ModelImport.list();
		int cx = this.width / 2;
		int top = 28;
		int bottomButtons = this.height - 26;
		int paletteRow = bottomButtons - 24;
		int optionRow = paletteRow - 24;
		int heightRow = optionRow - 24;
		int listBottom = heightRow - 16;
		rows = Math.max(2, Math.min(8, (listBottom - top) / 22));
		int pages = Math.max(1, (files.size() + rows - 1) / rows);
		page = Math.min(page, pages - 1);

		if (ModelImport.selected == null && !files.isEmpty()) {
			select(files.getFirst());
		}

		// Dateiliste
		for (int row = 0; row < rows; row++) {
			int i = page * rows + row;

			if (i >= files.size()) {
				break;
			}

			Path file = files.get(i);
			boolean active = file.equals(ModelImport.selected);
			String label = (active ? "§a▶ " : "") + ModelImport.displayName(file);
			this.addRenderableWidget(Button.builder(Component.literal(label), b -> {
				select(file);
				refresh();
			}).pos(cx - 126, top + row * 22).size(252, 20).build());
		}

		if (pages > 1) {
			Button prev = this.addRenderableWidget(Button.builder(Component.literal("<"), b -> {
				page--;
				refresh();
			}).pos(cx - 150, top).size(20, 20).build());
			prev.active = page > 0;
			Button next = this.addRenderableWidget(Button.builder(Component.literal(">"), b -> {
				page++;
				refresh();
			}).pos(cx + 130, top).size(20, 20).build());
			next.active = page < pages - 1;
		}

		// Höhe
		int[] deltas = {-10, -1, 1, 10};
		int[] xs = {cx - 150, cx - 118, cx + 92, cx + 124};

		for (int k = 0; k < 4; k++) {
			int d = deltas[k];
			this.addRenderableWidget(Button.builder(Component.literal((d > 0 ? "+" : "") + d), b -> {
				ModelImport.height = Math.max(ModelImport.MIN_HEIGHT, Math.min(ModelImport.MAX_HEIGHT, ModelImport.height + d));
				refresh();
			}).pos(xs[k], heightRow).size(28, 20).build());
		}

		this.addRenderableWidget(Button.builder(Component.literal("Höhe: " + ModelImport.height + " Blöcke"), b -> {
			// Klick: durch gängige Größen springen
			int[] presets = {8, 16, 32, 64, 128, 256};
			int next = presets[0];

			for (int p : presets) {
				if (p > ModelImport.height) {
					next = p;
					break;
				}
			}

			ModelImport.height = next;
			refresh();
		}).pos(cx - 86, heightRow).size(174, 20).build());

		// Optionen
		this.addRenderableWidget(Button.builder(Component.literal("Oben: " + (ModelImport.zUp ? "Z-Achse (CAD/STL)" : "Y-Achse (OBJ/glTF)")), b -> {
			ModelImport.zUp = !ModelImport.zUp;
			refresh();
		}).pos(cx - 150, optionRow).size(148, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Füllung: " + (ModelImport.solid ? "Massiv" : "Hohl")), b -> {
			ModelImport.solid = !ModelImport.solid;
			refresh();
		}).pos(cx + 2, optionRow).size(148, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Blockpalette: " + ModelImport.paletteName()), b -> {
			int n = GradientTool.GROUPS.size();
			ModelImport.palette = ModelImport.palette + 1 >= n ? -1 : ModelImport.palette + 1;
			refresh();
		}).pos(cx - 150, paletteRow).size(300, 20).build());

		// Aktionen
		this.addRenderableWidget(Button.builder(Component.literal("Ordner öffnen"), b -> openFolder())
				.pos(cx - 150, bottomButtons).size(96, 20).build());

		Button place = this.addRenderableWidget(Button.builder(Component.literal("§dVorschau & platzieren"), b -> {
			this.onClose();
			QuickSchematicClient.startModel();
		}).pos(cx - 50, bottomButtons).size(100, 20).build());
		place.active = ModelImport.selected != null;

		this.addRenderableWidget(Button.builder(Component.literal("Schließen"), b -> this.onClose())
				.pos(cx + 54, bottomButtons).size(96, 20).build());
	}

	private static void select(Path file) {
		ModelImport.selected = file;
		ModelImport.mesh(file); // schon mal im Hintergrund laden
	}

	private void refresh() {
		this.rebuildWidgets();
	}

	/** Öffnet den Modell-Ordner im Dateimanager (ohne AWT, das im Spiel nicht verfügbar ist). */
	private static void openFolder() {
		String path = ModelImport.dir().toAbsolutePath().toString();
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		String[] cmd = os.contains("win") ? new String[]{"explorer", path}
				: os.contains("mac") ? new String[]{"open", path}
				: new String[]{"xdg-open", path};

		try {
			new ProcessBuilder(cmd).start();
		} catch (Exception e) {
			de.quickschematic.QuickSchematic.LOGGER.warn("Konnte Ordner nicht öffnen: {}", path);
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		int cx = this.width / 2;
		graphics.centeredText(this.font, "3D-Modell einfügen (.obj, .gltf, .glb, .stl)", cx, 10, 0xFFFFFFFF);

		if (files.isEmpty()) {
			graphics.centeredText(this.font, "Keine Modelle gefunden. Lege Dateien (mit Texturen) in:", cx, 40, 0xFFAAAAAA);
			graphics.centeredText(this.font, ModelImport.dir().toAbsolutePath().toString(), cx, 52, 0xFFFFFF88);
		}

		// Infozeile über der Höhen-Zeile
		int infoY = this.height - 26 - 24 - 24 - 24 - 12;
		String info = "";
		int color = 0xFFAAAAAA;

		if (ModelImport.selected != null) {
			CompletableFuture<Mesh3D> f = ModelImport.mesh(ModelImport.selected);

			if (!f.isDone()) {
				info = "Lade Modell …";
			} else if (f.isCompletedExceptionally()) {
				info = "§cFehler: " + errorOf(f);
			} else {
				Mesh3D mesh = f.join();
				Voxelizer.Settings s = ModelImport.settings();
				String key = s.height() + "|" + s.zUp();

				if (mesh != dimsMesh || !key.equals(dimsKey)) {
					dimsMesh = mesh;
					dimsKey = key;
					dims = Voxelizer.dimensions(mesh, s);
				}

				int[] d = dims;
				long volume = (long) d[0] * d[1] * d[2];
				boolean tooBig = d[0] > s.maxEdge() || d[1] > s.maxEdge() || d[2] > s.maxEdge() || volume > s.maxVolume();
				long textured = mesh.materials.stream().filter(Mesh3D.Material::hasTexture).count();
				info = (tooBig ? "§c" : "") + "Größe: " + d[0] + " × " + d[1] + " × " + d[2]
						+ (tooBig ? " – zu groß!" : "") + "  §7| " + mesh.triangles() + " Dreiecke, " + textured + " Textur(en)";
			}
		}

		graphics.centeredText(this.font, info, cx, infoY, color);
	}

	private static String errorOf(CompletableFuture<?> f) {
		try {
			f.join();
			return "";
		} catch (Exception e) {
			Throwable t = e;

			while (t.getCause() != null) {
				t = t.getCause();
			}

			return t.getMessage() != null ? t.getMessage() : t.toString();
		}
	}
}
