package de.quickschematic.client.screen;

import java.util.List;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.controls.KeyBindsScreen;
import net.minecraft.network.chat.Component;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import de.quickschematic.client.ClientState;
import de.quickschematic.client.QuickSchematicClient;
import de.quickschematic.net.Payloads;
import de.quickschematic.net.Payloads.SchematicInfo;

/** Hauptmenü: Schematic wählen, löschen, Optionen, Tastenbelegung. */
public class SchematicListScreen extends Screen {
	/** Anzahl Listeneinträge pro Seite – passt sich der Fensterhöhe an. */
	private int rows = 8;
	private int page;

	public SchematicListScreen() {
		super(Component.literal("QuickSchematic"));
	}

	@Override
	protected void init() {
		int cx = this.width / 2;
		int top = 40;
		rows = Math.max(3, Math.min(8, (this.height - top - 104) / 22));
		List<SchematicInfo> list = visible();
		int pages = Math.max(1, (list.size() + rows - 1) / rows);
		page = Math.min(page, pages - 1);

		for (int row = 0; row < rows; row++) {
			int i = page * rows + row;

			if (i >= list.size()) {
				break;
			}

			SchematicInfo info = list.get(i);
			String label = info.name() + "  §7" + info.sizeX() + "×" + info.sizeY() + "×" + info.sizeZ();
			int y = top + row * 22;

			this.addRenderableWidget(Button.builder(Component.literal(label), b -> select(info))
					.pos(cx - 130, y).size(236, 20).build());
			this.addRenderableWidget(Button.builder(Component.literal("§cX"), b -> {
						ClientPlayNetworking.send(new Payloads.Delete(info.name()));
					})
					.pos(cx + 110, y).size(20, 20).build());
		}

		int bottom = top + rows * 22 + 4;

		Button prev = this.addRenderableWidget(Button.builder(Component.literal("<"), b -> {
			page--;
			refresh();
		}).pos(cx - 130, bottom).size(20, 20).build());
		prev.active = page > 0;

		Button next = this.addRenderableWidget(Button.builder(Component.literal(">"), b -> {
			page++;
			refresh();
		}).pos(cx + 110, bottom).size(20, 20).build());
		next.active = page < pages - 1;

		this.addRenderableWidget(Button.builder(Component.literal("Luft einfügen: " + onOff(ClientState.pasteAir)), b -> {
			ClientState.pasteAir = !ClientState.pasteAir;
			refresh();
		}).pos(cx - 106, bottom).size(104, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Giant-Modus: " + onOff(ClientState.giantMode)), b -> {
			QuickSchematicClient.setGiantMode(!ClientState.giantMode);
			refresh();
		}).pos(cx + 2, bottom).size(104, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Raster: " + onOff(ClientState.giantSnap)), b -> {
			ClientState.giantSnap = !ClientState.giantSnap;
			refresh();
		}).pos(cx - 130, bottom + 48).size(84, 20).build());

		Button gradient = this.addRenderableWidget(Button.builder(Component.literal("Farbverlauf…"), b ->
				this.minecraft.gui.setScreen(new GradientScreen())
		).pos(cx - 42, bottom + 48).size(84, 20).build());
		gradient.active = ClientState.hasSelection();

		Button reset = this.addRenderableWidget(Button.builder(Component.literal("Raster neu"), b -> {
			ClientState.gridOrigin = null;
			refresh();
		}).pos(cx + 46, bottom + 48).size(84, 20).build());
		reset.active = ClientState.gridOrigin != null;

		this.addRenderableWidget(Button.builder(Component.literal("Tastenbelegung…"), b ->
				this.minecraft.gui.setScreen(new KeyBindsScreen(this, this.minecraft.options))
		).pos(cx - 130, bottom + 24).size(128, 20).build());

		this.addRenderableWidget(Button.builder(Component.literal("Schließen"), b -> this.onClose())
				.pos(cx + 2, bottom + 24).size(128, 20).build());
	}

	private static String onOff(boolean b) {
		return b ? "§aAN" : "§cAUS";
	}

	private void select(SchematicInfo info) {
		QuickSchematicClient.startPaste(info);
		this.onClose();
	}

	/** Private Zwischenablagen (eigene und fremde) nicht in der Liste zeigen. */
	private static List<SchematicInfo> visible() {
		return ClientState.schematics.stream().filter(i -> !i.name().startsWith(Payloads.CLIPBOARD_PREFIX)).toList();
	}

	/** Baut die Knöpfe neu auf (z.B. wenn die Liste vom Server angekommen ist). */
	public void refresh() {
		this.rebuildWidgets();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		int cx = this.width / 2;
		graphics.centeredText(this.font, "QuickSchematic – Schematic zum Einfügen wählen", cx, 14, 0xFFFFFFFF);

		if (!ClientState.listLoaded) {
			graphics.centeredText(this.font, "Lade Liste vom Server …", cx, 60, 0xFFAAAAAA);
		} else if (visible().isEmpty()) {
			graphics.centeredText(this.font, "Noch keine Schematics. Auswahl mit den Ecken-Tasten setzen und speichern.", cx, 60, 0xFFAAAAAA);
		}

		int pages = Math.max(1, (visible().size() + rows - 1) / rows);
		graphics.centeredText(this.font, "Seite " + (page + 1) + "/" + pages, cx, 40 + rows * 22 + 4 + 72 + 4, 0xFF888888);
	}
}
