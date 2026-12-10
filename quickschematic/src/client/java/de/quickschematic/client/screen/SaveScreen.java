package de.quickschematic.client.screen;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import de.quickschematic.client.ClientState;
import de.quickschematic.net.Payloads;

/** Kleines Fenster: Namen eingeben und Auswahl speichern. */
public class SaveScreen extends Screen {
	private EditBox nameBox;

	public SaveScreen() {
		super(Component.literal("Schematic speichern"));
	}

	@Override
	protected void init() {
		int cx = this.width / 2;
		int cy = this.height / 2;

		nameBox = new EditBox(this.font, cx - 100, cy - 10, 200, 20, Component.literal("Name"));
		nameBox.setMaxLength(64);
		nameBox.setValue("bau_" + (System.currentTimeMillis() / 1000 % 100000));
		this.addRenderableWidget(nameBox);
		this.setFocused(nameBox);

		this.addRenderableWidget(Button.builder(Component.literal("Speichern"), b -> save())
				.pos(cx - 100, cy + 20).size(96, 20).build());
		this.addRenderableWidget(Button.builder(Component.literal("Abbrechen"), b -> this.onClose())
				.pos(cx + 4, cy + 20).size(96, 20).build());
	}

	private void save() {
		String name = nameBox.getValue().trim();

		if (!name.isEmpty() && ClientState.hasSelection()) {
			int facing = ClientState.facing;
			ClientPlayNetworking.send(new Payloads.Save(name, ClientState.pos1, ClientState.pos2, facing));
		}

		this.onClose();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		super.extractRenderState(graphics, mouseX, mouseY, delta);
		int cx = this.width / 2;
		int cy = this.height / 2;
		graphics.centeredText(this.font, "Schematic speichern", cx, cy - 50, 0xFFFFFFFF);
		int[] size = ClientState.selectionSize();

		if (size != null) {
			graphics.centeredText(this.font, "Größe: " + size[0] + " × " + size[1] + " × " + size[2]
					+ "  (" + (size[0] * size[1] * size[2]) + " Blöcke)", cx, cy - 34, 0xFFAAAAAA);
		}
	}
}
