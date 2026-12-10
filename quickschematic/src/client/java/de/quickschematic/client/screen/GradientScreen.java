package de.quickschematic.client.screen;

import java.util.List;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

import de.quickschematic.client.ClientState;
import de.quickschematic.client.GradientTool;
import de.quickschematic.client.QuickSchematicClient;

/** Einstellungen für den Farbverlauf: Palette, Start-/Endblock, Richtung, Modus, Übergang. */
public class GradientScreen extends Screen {
	private static final int STRIP_SAMPLES = 64;
	// Zeilen (Abstand zum oberen Rand) – passt auch in kleine Fenster (~230 px)
	private static final int ROW_PALETTE = 14, ROW_START = 38, ROW_END = 60, ROW_HANDS = 84, ROW_DIRECTION = 108,
			ROW_MODE = 130, ROW_DITHER = 152, ROW_STRIP = 178, ROW_BUTTONS = 208;

	private int top;
	private int[] strip;
	private String stripKey;

	public GradientScreen() {
		super(Component.literal("Farbverlauf"));
	}

	@Override
	protected void init() {
		int cx = this.width / 2;
		top = Math.max(4, this.height / 2 - 114);
		int y = top + ROW_PALETTE;

		// Palette
		this.addRenderableWidget(Button.builder(Component.literal("<"), b -> setGroup(GradientTool.group - 1))
				.pos(cx - 150, y).size(20, 20).build());
		this.addRenderableWidget(Button.builder(Component.literal("Palette: " + groupName()), b -> setGroup(GradientTool.group + 1))
				.pos(cx - 126, y).size(252, 20).build());
		this.addRenderableWidget(Button.builder(Component.literal(">"), b -> setGroup(GradientTool.group + 1))
				.pos(cx + 130, y).size(20, 20).build());

		// Start- und Endblock (Farbfeld wird links daneben gezeichnet)
		blockRow(top + ROW_START, true);
		blockRow(top + ROW_END, false);

		y = top + ROW_HANDS;
		this.addRenderableWidget(Button.builder(Component.literal("Aus Händen (Haupt → Start, Neben → Ende)"), b -> fromHands())
				.pos(cx - 150, y).size(228, 20).build());
		this.addRenderableWidget(Button.builder(Component.literal("⇄ Tauschen"), b -> {
			String t = GradientTool.start;
			GradientTool.start = GradientTool.end;
			GradientTool.end = t;
			refresh();
		}).pos(cx + 82, y).size(68, 20).build());

		y = top + ROW_DIRECTION;
		this.addRenderableWidget(Button.builder(Component.literal("Richtung: " + GradientTool.direction.label), b -> {
			GradientTool.Direction[] d = GradientTool.Direction.values();
			GradientTool.direction = d[(GradientTool.direction.ordinal() + 1) % d.length];
			refresh();
		}).pos(cx - 150, y).size(300, 20).build());

		y = top + ROW_MODE;
		this.addRenderableWidget(Button.builder(Component.literal("Modus: " + GradientTool.mode.label), b -> {
			GradientTool.Mode[] m = GradientTool.Mode.values();
			GradientTool.mode = m[(GradientTool.mode.ordinal() + 1) % m.length];
			refresh();
		}).pos(cx - 150, y).size(300, 20).build());

		y = top + ROW_DITHER;
		this.addRenderableWidget(Button.builder(Component.literal("Übergang: " + (GradientTool.dither ? "Weich (gemischt)" : "Harte Stufen")), b -> {
			GradientTool.dither = !GradientTool.dither;
			refresh();
		}).pos(cx - 150, y).size(300, 20).build());

		// Farbstreifen wird bei ROW_STRIP gezeichnet
		y = top + ROW_BUTTONS;
		Button preview = this.addRenderableWidget(Button.builder(Component.literal("§bVorschau anzeigen"), b -> {
			this.onClose();
			QuickSchematicClient.startGradient();
		}).pos(cx - 150, y).size(148, 20).build());
		preview.active = ClientState.hasSelection();

		this.addRenderableWidget(Button.builder(Component.literal("Abbrechen"), b -> this.onClose())
				.pos(cx + 2, y).size(148, 20).build());
	}

	private void blockRow(int y, boolean isStart) {
		int cx = this.width / 2;
		String current = isStart ? GradientTool.start : GradientTool.end;
		String label = (isStart ? "Start: " : "Ende: ") + GradientTool.blockName(current);

		this.addRenderableWidget(Button.builder(Component.literal("<"), b -> cycle(isStart, -1))
				.pos(cx - 126, y).size(20, 20).build());
		this.addRenderableWidget(Button.builder(Component.literal(label), b -> cycle(isStart, 1))
				.pos(cx - 102, y).size(228, 20).build());
		this.addRenderableWidget(Button.builder(Component.literal(">"), b -> cycle(isStart, 1))
				.pos(cx + 130, y).size(20, 20).build());
	}

	private static String groupName() {
		return GradientTool.GROUPS.get(GradientTool.group).name();
	}

	private void setGroup(int index) {
		GradientTool.group = Math.floorMod(index, GradientTool.GROUPS.size());
		List<String> ids = GradientTool.available(GradientTool.group);

		if (!ids.isEmpty()) {
			GradientTool.start = ids.getFirst();
			GradientTool.end = ids.getLast();
		}

		refresh();
	}

	private void cycle(boolean isStart, int delta) {
		List<String> ids = GradientTool.available(GradientTool.group);

		if (ids.isEmpty()) {
			return;
		}

		String current = isStart ? GradientTool.start : GradientTool.end;
		int i = ids.indexOf(current);
		int next = i < 0 ? 0 : Math.floorMod(i + delta, ids.size());

		if (isStart) {
			GradientTool.start = ids.get(next);
		} else {
			GradientTool.end = ids.get(next);
		}

		refresh();
	}

	private void fromHands() {
		if (this.minecraft.player == null) {
			return;
		}

		String main = blockId(this.minecraft.player.getMainHandItem());
		String off = blockId(this.minecraft.player.getOffhandItem());

		if (main != null) {
			GradientTool.start = main;
		}

		if (off != null) {
			GradientTool.end = off;
		}

		refresh();
	}

	private static String blockId(ItemStack stack) {
		if (!stack.isEmpty() && stack.getItem() instanceof BlockItem blockItem) {
			return BuiltInRegistries.BLOCK.getKey(blockItem.getBlock()).toString();
		}

		return null;
	}

	private void refresh() {
		this.rebuildWidgets();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		int cx = this.width / 2;
		graphics.centeredText(this.font, "Farbverlauf über die Auswahl", cx, top, 0xFFFFFFFF);

		// Farbfelder für Start / Ende
		swatch(graphics, cx - 150, top + ROW_START, GradientTool.start);
		swatch(graphics, cx - 150, top + ROW_END, GradientTool.end);

		// Farbstreifen = so sieht der Verlauf aus
		String key = GradientTool.group + "|" + GradientTool.start + "|" + GradientTool.end;

		if (!key.equals(stripKey)) {
			stripKey = key;
			strip = GradientTool.strip(this.minecraft, STRIP_SAMPLES);
		}

		int stripY = top + ROW_STRIP;

		if (strip != null) {
			int x0 = cx - 150;
			int w = 300;

			for (int i = 0; i < strip.length; i++) {
				int a = x0 + i * w / strip.length;
				int b = x0 + (i + 1) * w / strip.length;
				graphics.fill(a, stripY, b, stripY + 14, 0xFF000000 | strip[i]);
			}

			String info = ClientState.hasSelection()
					? GradientTool.steps(this.minecraft) + " verschiedene Blöcke im Verlauf"
					: "§cErst eine Auswahl setzen (zwei Ecken)";
			graphics.centeredText(this.font, info, cx, stripY + 17, 0xFFAAAAAA);
		} else {
			graphics.centeredText(this.font, "Start- oder Endblock fehlt", cx, stripY + 3, 0xFFFF6666);
		}
	}

	private void swatch(GuiGraphicsExtractor graphics, int x, int y, String blockId) {
		int rgb = de.quickschematic.client.GiantBuilder.blockColor(this.minecraft, blockId);
		graphics.fill(x, y, x + 20, y + 20, 0xFF000000);
		graphics.fill(x + 1, y + 1, x + 19, y + 19, 0xFF000000 | rgb);
	}
}
