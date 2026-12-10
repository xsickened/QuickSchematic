package de.quickschematic.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import de.quickschematic.Placement;
import de.quickschematic.client.model.ModelImport;
import de.quickschematic.client.screen.GradientScreen;
import de.quickschematic.client.screen.ModelScreen;
import de.quickschematic.client.screen.SaveScreen;
import de.quickschematic.client.screen.SchematicListScreen;
import de.quickschematic.net.Payloads;

public class QuickSchematicClient implements ClientModInitializer {
	private static final String MOD_ID = Payloads.MOD_ID;
	private static final double REACH = 96.0;

	public static KeyMapping keyPos1, keyPos2, keySave, keyMenu, keyPaste, keyRotate, keyCancel, keyGiant, keyUndo;
	public static KeyMapping keyCopy, keyLock, keyGradient, keyModel, keyScaleUp, keyScaleDown;
	public static KeyMapping keyForward, keyBack, keyLeft, keyRight, keyUp, keyDown;

	@Override
	public void onInitializeClient() {
		// Alle Tasten erscheinen unter Optionen → Steuerung → Tastenbelegung → "QuickSchematic"
		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
		keyPos1 = key("pos1", InputConstants.KEY_J, category);
		keyPos2 = key("pos2", InputConstants.KEY_K, category);
		keySave = key("save", InputConstants.KEY_I, category);
		keyCopy = key("copy", InputConstants.KEY_B, category);
		keyMenu = key("menu", InputConstants.KEY_M, category);
		keyPaste = key("paste", InputConstants.KEY_V, category);
		keyRotate = key("rotate", InputConstants.KEY_R, category);
		keyLock = key("lock", InputConstants.KEY_O, category);
		keyCancel = key("cancel", InputConstants.KEY_N, category);
		keyGiant = key("giant", InputConstants.KEY_G, category);
		keyGradient = key("gradient", InputConstants.KEY_H, category);
		keyUndo = key("undo", InputConstants.KEY_Z, category);
		keyModel = key("model", InputConstants.KEY_U, category);
		// Größe im Spiel ändern: standardmäßig unbelegt, im Steuerungsmenü frei belegbar
		keyScaleUp = key("model_bigger", InputConstants.UNKNOWN.getValue(), category);
		keyScaleDown = key("model_smaller", InputConstants.UNKNOWN.getValue(), category);
		keyForward = key("nudge_forward", InputConstants.KEY_UP, category);
		keyBack = key("nudge_back", InputConstants.KEY_DOWN, category);
		keyLeft = key("nudge_left", InputConstants.KEY_LEFT, category);
		keyRight = key("nudge_right", InputConstants.KEY_RIGHT, category);
		keyUp = key("nudge_up", InputConstants.KEY_PAGEUP, category);
		keyDown = key("nudge_down", InputConstants.KEY_PAGEDOWN, category);

		ClientTickEvents.END_CLIENT_TICK.register(QuickSchematicClient::tick);
		SelectionRenderer.register();
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, "status"), QuickSchematicClient::hud);

		ClientPlayNetworking.registerGlobalReceiver(Payloads.ListResponse.TYPE, (payload, context) -> {
			ClientState.schematics = payload.entries();
			ClientState.listLoaded = true;

			// Gewählte Schematic aktualisieren (z.B. nach Überschreiben) oder abwählen, falls gelöscht
			if (ClientState.selected != null) {
				var old = ClientState.selected;
				ClientState.selected = payload.entries().stream()
						.filter(i -> i.name().equals(old.name()))
						.findFirst().orElse(null);

				if (ClientState.selected == null) {
					ClientState.pasteMode = false;
					ClientState.previewData = null;
				} else if (!ClientState.selected.equals(old)) {
					requestPreview(ClientState.selected.name()); // Datei wurde überschrieben
				}
			}

			if (context.client().gui.screen() instanceof SchematicListScreen screen) {
				screen.refresh();
			}
		});

		ClientPlayNetworking.registerGlobalReceiver(Payloads.PreviewData.TYPE, (payload, context) -> {
			if (ClientState.selected != null && ClientState.selected.name().equals(payload.name())) {
				ClientState.previewData = payload;
			}
		});

		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			ClientState.listLoaded = false;
			ClientState.leaveModes();
			ClientState.selected = null;
			ClientState.previewData = null;
			ClientState.gridOrigin = null;
		});
	}

	/** Holt den Inhalt einer Schematic vom Server, um sie halbtransparent anzuzeigen. */
	public static void requestPreview(String name) {
		ClientState.previewData = null;
		ClientState.invalidateMesh();

		if (ClientPlayNetworking.canSend(Payloads.PreviewRequest.TYPE)) {
			ClientPlayNetworking.send(new Payloads.PreviewRequest(name));
		}
	}

	/** Wählt eine Schematic zum Einfügen aus (aus dem Menü oder der Zwischenablage). */
	public static void startPaste(Payloads.SchematicInfo info) {
		ClientState.leaveModes();
		ClientState.selected = info;
		ClientState.pasteMode = true;
		requestPreview(info.name());
	}

	private static KeyMapping key(String name, int code, KeyMapping.Category category) {
		return KeyMappingHelper.registerKeyMapping(new KeyMapping("key." + MOD_ID + "." + name, InputConstants.Type.KEYBOARD, code, category));
	}

	// ------------------------------------------------------------------ Tick & Tasten

	private static void tick(Minecraft mc) {
		if (mc.player == null || mc.level == null) {
			return;
		}

		float yaw = mc.player.getYRot();
		ClientState.facing = Placement.facingFromYaw(yaw);
		ClientState.hit = Raycast.cast(mc.level, mc.player.getEyePosition(), yaw, mc.player.getXRot(), REACH);

		if (ClientState.hit != null) {
			ClientState.anchor = ClientState.hit.before();
		} else {
			int f = ClientState.facing;
			ClientState.anchor = mc.player.blockPosition().offset(Placement.stepX(f) * 3, 0, Placement.stepZ(f) * 3);
		}

		handleKeys(mc);

		if (ClientState.giantMode) {
			String key = giantSourceKey(mc);

			if (!Objects.equals(key, ClientState.giantKey)) {
				ClientState.giantKey = key;
				ClientState.giantModel = GiantBuilder.get(mc, key);
			}
		}

		if (ClientState.modelMode) {
			ModelImport.tick(mc);
		}

		if (ClientState.gradientMode) {
			if (!ClientState.hasSelection()) {
				ClientState.leaveModes();
			} else {
				String key = GradientTool.cacheKey(ClientState.pos1, ClientState.pos2, ClientState.effectiveFacing());

				if (!key.equals(ClientState.gradientKey)) {
					ClientState.gradientKey = key;
					ClientState.gradientModel = GradientTool.build(mc, ClientState.pos1, ClientState.pos2, ClientState.effectiveFacing());
				}
			}
		}
	}

	private static void handleKeys(Minecraft mc) {
		while (keyPos1.consumeClick()) {
			ClientState.pos1 = targetBlock(mc);
			message(mc, "§dEcke 1: §f" + fmt(ClientState.pos1) + sizeSuffix());
		}

		while (keyPos2.consumeClick()) {
			ClientState.pos2 = targetBlock(mc);
			message(mc, "§9Ecke 2: §f" + fmt(ClientState.pos2) + sizeSuffix());
		}

		while (keySave.consumeClick()) {
			if (requireSelection(mc) && serverReady(mc)) {
				mc.gui.setScreen(new SaveScreen());
			}
		}

		while (keyCopy.consumeClick()) {
			copyToClipboard(mc);
		}

		while (keyMenu.consumeClick()) {
			openMenu(mc);
		}

		while (keyGradient.consumeClick()) {
			if (requireSelection(mc)) {
				mc.gui.setScreen(new GradientScreen());
			}
		}

		while (keyModel.consumeClick()) {
			mc.gui.setScreen(new ModelScreen());
		}

		while (keyScaleUp.consumeClick()) {
			scaleModel(mc, 1);
		}

		while (keyScaleDown.consumeClick()) {
			scaleModel(mc, -1);
		}

		while (keyPaste.consumeClick()) {
			paste(mc);
		}

		while (keyRotate.consumeClick()) {
			if (ClientState.gradientMode) {
				// im Verlauf-Modus: Richtung durchschalten
				GradientTool.Direction[] dirs = GradientTool.Direction.values();
				GradientTool.direction = dirs[(GradientTool.direction.ordinal() + 1) % dirs.length];
				message(mc, "§bVerlauf: " + GradientTool.direction.label);
			} else if (ClientState.pasteMode || ClientState.giantMode || ClientState.modelMode) {
				ClientState.rotation = (ClientState.rotation + 1) & 3;
				message(mc, "§eDrehung: " + ClientState.rotation * 90 + "°");
			}
		}

		while (keyLock.consumeClick()) {
			if (ClientState.locked) {
				ClientState.unlock();
				message(mc, "§7Vorschau folgt wieder dem Blick.");
			} else if (ClientState.pasteMode || ClientState.giantMode || ClientState.gradientMode || ClientState.modelMode) {
				ClientState.lock();
				message(mc, "§bVorschau festgehalten §7– Pfeiltasten/Bild↑↓ verschieben, " + keyName(keyLock) + " löst");
			}
		}

		nudge(mc, keyForward, 1, 0, 0);
		nudge(mc, keyBack, -1, 0, 0);
		nudge(mc, keyRight, 0, 0, 1);
		nudge(mc, keyLeft, 0, 0, -1);
		nudge(mc, keyUp, 0, 1, 0);
		nudge(mc, keyDown, 0, -1, 0);

		while (keyCancel.consumeClick()) {
			if (ClientState.pasteMode || ClientState.giantMode || ClientState.gradientMode || ClientState.modelMode) {
				ClientState.leaveModes();
				message(mc, "§7Vorschau beendet.");
			} else if (ClientState.pos1 != null || ClientState.pos2 != null) {
				ClientState.pos1 = null;
				ClientState.pos2 = null;
				message(mc, "§7Auswahl gelöscht.");
			}
		}

		while (keyGiant.consumeClick()) {
			setGiantMode(!ClientState.giantMode);
		}

		while (keyUndo.consumeClick()) {
			if (serverReady(mc)) {
				ClientPlayNetworking.send(Payloads.Undo.INSTANCE);
			}
		}
	}

	/**
	 * Verschiebt relativ zur Blickrichtung: vorwärts/zurück, rechts/links, hoch/runter.
	 * Mit aktiver Vorschau wird diese festgehalten und verschoben (Giant: eine ganze Rasterzelle),
	 * sonst wird die Auswahl verschoben.
	 */
	private static void nudge(Minecraft mc, KeyMapping key, int forward, int up, int right) {
		while (key.consumeClick()) {
			boolean preview = ClientState.pasteMode || ClientState.giantMode || ClientState.modelMode;
			int f = preview ? (ClientState.locked ? ClientState.lockedFacing : ClientState.facing) : ClientState.facing;
			int r = (f + 1) & 3;
			int dx = Placement.stepX(f) * forward + Placement.stepX(r) * right;
			int dz = Placement.stepZ(f) * forward + Placement.stepZ(r) * right;

			if (preview) {
				ClientState.lock();

				if (ClientState.lockedAnchor == null) {
					return;
				}

				int step = 1;
				GiantBuilder.Model m = ClientState.giantModel;

				if (ClientState.giantMode && m != null && ClientState.giantSnap && ClientState.gridOrigin != null
						&& ClientState.gridSize == ClientState.giantCell(m)) {
					step = ClientState.gridSize;
				}

				ClientState.lockedAnchor = ClientState.lockedAnchor.offset(dx * step, up * step, dz * step);
			} else if (ClientState.hasSelection()) {
				ClientState.pos1 = ClientState.pos1.offset(dx, up, dz);
				ClientState.pos2 = ClientState.pos2.offset(dx, up, dz);
				message(mc, "§dAuswahl verschoben §7(" + fmt(ClientState.selectionMin()) + ")");
			}
		}
	}

	/** Kopiert die Auswahl ohne Namen in die eigene Zwischenablage und startet direkt das Einfügen. */
	private static void copyToClipboard(Minecraft mc) {
		if (!requireSelection(mc) || !serverReady(mc)) {
			return;
		}

		String name = Payloads.CLIPBOARD_PREFIX + mc.player.getUUID().toString().substring(0, 8);
		int[] size = ClientState.selectionSize();
		int facing = ClientState.facing;
		ClientPlayNetworking.send(new Payloads.Save(name, ClientState.pos1, ClientState.pos2, facing));
		// Pakete werden in Reihenfolge verarbeitet: die Vorschau-Anfrage kommt erst nach dem Speichern an
		startPaste(new Payloads.SchematicInfo(name, size[0], size[1], size[2], facing));
	}

	private static boolean requireSelection(Minecraft mc) {
		if (ClientState.hasSelection()) {
			return true;
		}

		message(mc, "§cErst beide Ecken setzen (" + keyName(keyPos1) + " / " + keyName(keyPos2) + ").");
		return false;
	}

	private static void paste(Minecraft mc) {
		if (!serverReady(mc)) {
			return;
		}

		if (ClientState.gradientMode) {
			GiantBuilder.Model model = ClientState.gradientModel;
			Placement.Layout layout = ClientState.previewLayout();

			if (model == null || layout == null) {
				message(mc, "§cVerlauf nicht möglich (Auswahl zu groß oder leer).");
				return;
			}

			sendVoxels(model, layout, Placement.NORTH, 0);
			message(mc, "§bBaue Farbverlauf …");
		} else if (ClientState.modelMode) {
			GiantBuilder.Model model = ModelImport.current;
			Placement.Layout layout = ClientState.previewLayout();

			if (model == null || layout == null) {
				message(mc, "§c" + (ModelImport.status != null ? ModelImport.status : "Modell noch nicht bereit."));
				return;
			}

			sendVoxels(model, layout, ClientState.effectiveFacing(), ClientState.rotation);
			message(mc, "§dBaue Modell " + model.label() + " …");
		} else if (ClientState.pasteMode && ClientState.selected != null) {
			ClientPlayNetworking.send(new Payloads.Paste(ClientState.selected.name(), ClientState.effectiveAnchor(),
					ClientState.effectiveFacing(), ClientState.rotation, ClientState.pasteAir));
			message(mc, "§aFüge " + displayName(ClientState.selected.name()) + " ein …");
		} else if (ClientState.giantMode) {
			GiantBuilder.Model model = ClientState.giantModel;

			if (model == null) {
				message(mc, "§cGiant: Halte einen Block/ein Item in der Hand oder schau einen Block an.");
				return;
			}

			Placement.Layout layout = ClientState.previewLayout();

			if (layout == null) {
				return;
			}

			int cell = ClientState.giantCell(model);

			// Erster Riese (oder andere Auflösung): legt das Raster fest, alle weiteren rasten daran ein
			if (ClientState.giantSnap && (ClientState.gridOrigin == null || ClientState.gridSize != cell)) {
				ClientState.gridOrigin = layout.min();
				ClientState.gridSize = cell;
			}

			sendVoxels(model, layout, ClientState.effectiveFacing(), ClientState.rotation);
			message(mc, "§6Baue Giant-" + model.label() + " …");
		} else {
			openMenu(mc);
		}
	}

	private static void sendVoxels(GiantBuilder.Model model, Placement.Layout layout, int facing, int rotation) {
		ClientPlayNetworking.send(new Payloads.Giant(model.label(), layout.min(), facing, rotation,
				model.sizeX(), model.sizeY(), model.sizeZ(), new ArrayList<>(model.palette()), model.voxels()));
	}

	/** Zwischenablage-Namen lesbar anzeigen. */
	public static String displayName(String name) {
		return name.startsWith(Payloads.CLIPBOARD_PREFIX) ? "Zwischenablage" : name;
	}

	private static void openMenu(Minecraft mc) {
		if (!serverReady(mc)) {
			return;
		}

		ClientState.listLoaded = false;
		ClientPlayNetworking.send(Payloads.ListRequest.INSTANCE);
		mc.gui.setScreen(new SchematicListScreen());
	}

	/** Startet die Vorschau des gewählten 3D-Modells. */
	public static void startModel() {
		ClientState.leaveModes();
		ClientState.modelMode = true;
		ModelImport.invalidate();
		message(Minecraft.getInstance(), "§d3D-Modell: " + keyName(keyPaste) + " platzieren, " + keyName(keyRotate)
				+ " drehen, " + keyName(keyModel) + " Einstellungen");
	}

	/** Modell im Spiel größer/kleiner machen (in ca. 25%-Schritten). */
	private static void scaleModel(Minecraft mc, int direction) {
		if (!ClientState.modelMode) {
			return;
		}

		int h = ModelImport.height;
		int next = direction > 0 ? Math.max(h + 1, Math.round(h * 1.25f)) : Math.min(h - 1, Math.round(h / 1.25f));
		ModelImport.height = Math.max(ModelImport.MIN_HEIGHT, Math.min(ModelImport.MAX_HEIGHT, next));
		message(mc, "§dModellhöhe: " + ModelImport.height + " Blöcke");
	}

	/** Startet die Verlauf-Vorschau mit den aktuellen Einstellungen. */
	public static void startGradient() {
		ClientState.leaveModes();
		ClientState.gradientMode = true;
		message(Minecraft.getInstance(), "§bFarbverlauf: " + keyName(keyPaste) + " bauen, " + keyName(keyRotate)
				+ " Richtung, " + keyName(keyGradient) + " Einstellungen");
	}

	public static void setGiantMode(boolean on) {
		if (on) {
			ClientState.leaveModes();
			ClientState.giantMode = true;
			GiantBuilder.clearCaches(); // Texturen frisch lesen (falls Ressourcenpaket gewechselt)
		} else {
			ClientState.giantMode = false;
			ClientState.giantKey = null;
			ClientState.giantModel = null;
			ClientState.rotation = 0;
			ClientState.unlock();
		}

		Minecraft mc = Minecraft.getInstance();

		if (mc.player != null) {
			message(mc, on ? "§6Giant-Modus AN §7– halte einen Block und drücke " + keyName(keyPaste) : "§7Giant-Modus aus.");
		}
	}

	/** Was soll riesig gebaut werden? Gehaltenes Item/Block, sonst der angeschaute Block. */
	private static String giantSourceKey(Minecraft mc) {
		ItemStack stack = mc.player.getMainHandItem();

		if (!stack.isEmpty()) {
			if (stack.getItem() instanceof BlockItem blockItem) {
				return "block:" + BuiltInRegistries.BLOCK.getKey(blockItem.getBlock());
			}

			return "item:" + BuiltInRegistries.ITEM.getKey(stack.getItem());
		}

		if (ClientState.hit != null) {
			return "block:" + BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(ClientState.hit.block()).getBlock());
		}

		return null;
	}

	private static BlockPos targetBlock(Minecraft mc) {
		return ClientState.hit != null ? ClientState.hit.block() : mc.player.blockPosition();
	}

	private static boolean serverReady(Minecraft mc) {
		if (ClientPlayNetworking.canSend(Payloads.ListRequest.TYPE)) {
			return true;
		}

		message(mc, "§cQuickSchematic ist auf diesem Server nicht installiert.");
		return false;
	}

	public static void message(Minecraft mc, String text) {
		mc.gui.hud.setOverlayMessage(Component.literal(text), false);
	}

	private static String fmt(BlockPos p) {
		return p.getX() + " " + p.getY() + " " + p.getZ();
	}

	private static String sizeSuffix() {
		int[] s = ClientState.selectionSize();
		return s == null ? "" : "  §7(" + s[0] + "×" + s[1] + "×" + s[2] + ")";
	}

	public static String keyName(KeyMapping key) {
		return "[" + key.getTranslatedKeyMessage().getString() + "]";
	}

	// ------------------------------------------------------------------ HUD

	private static void hud(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft mc = Minecraft.getInstance();

		if (mc.player == null) {
			return;
		}

		List<String> lines = new ArrayList<>();
		String lockInfo = ClientState.locked ? "  §b[festgehalten]" : "";
		String nudgeHint = "§7Pfeiltasten/Bild↑↓ verschieben  " + keyName(keyLock) + (ClientState.locked ? " lösen" : " festhalten");

		if (ClientState.modelMode) {
			GiantBuilder.Model m = ModelImport.current;
			String name = ModelImport.selected == null ? "–" : ModelImport.displayName(ModelImport.selected);
			lines.add("§d3D-Modell: §f" + name + (m != null ? " §7(" + m.sizeX() + "×" + m.sizeY() + "×" + m.sizeZ() + ")" : "")
					+ "  §7Höhe " + ModelImport.height + ", " + (ModelImport.solid ? "massiv" : "hohl") + ", Blick: "
					+ Placement.facingName(ClientState.effectiveFacing()) + "  Drehung: " + ClientState.rotation * 90 + "°" + lockInfo);

			if (ModelImport.status != null) {
				lines.add((ModelImport.statusIsError ? "§c" : "§7") + ModelImport.status);
			} else if (ClientState.previewOutlineOnly) {
				lines.add("§7Zu groß für Block-Vorschau – zeige nur den Umriss");
			}

			lines.add("§7" + keyName(keyPaste) + " platzieren  " + keyName(keyRotate) + " drehen  " + keyName(keyModel)
					+ " Einstellungen/Größe  " + keyName(keyCancel) + " beenden  " + keyName(keyUndo) + " rückgängig");
			lines.add(nudgeHint);
		} else if (ClientState.gradientMode) {
			GiantBuilder.Model m = ClientState.gradientModel;
			lines.add("§bFarbverlauf: §f" + GradientTool.blockName(GradientTool.start) + " §7→ §f" + GradientTool.blockName(GradientTool.end)
					+ " §7(" + GradientTool.GROUPS.get(GradientTool.group).name() + ", " + GradientTool.direction.label + ")" + lockInfo);

			if (m == null) {
				lines.add("§cAuswahl zu groß (max. " + Payloads.MAX_VOXEL_VOLUME + " Blöcke) oder keine Blöcke zum Umfärben");
			} else if (ClientState.previewOutlineOnly) {
				lines.add("§7Zu groß für Block-Vorschau – zeige nur den Umriss");
			}

			lines.add("§7" + keyName(keyPaste) + " bauen  " + keyName(keyRotate) + " Richtung  " + keyName(keyGradient)
					+ " Einstellungen  " + keyName(keyCancel) + " beenden");
			lines.add("§7Pfeiltasten/Bild↑↓ verschieben die Auswahl  " + keyName(keyLock) + (ClientState.locked ? " Blickrichtung lösen" : " Blickrichtung festhalten"));
		} else if (ClientState.giantMode) {
			GiantBuilder.Model m = ClientState.giantModel;

			if (m != null) {
				lines.add("§6Giant: §f" + m.label() + " §7(" + m.sizeX() + "×" + m.sizeY() + "×" + m.sizeZ() + ")  Blick: "
						+ Placement.facingName(ClientState.effectiveFacing()) + "  Drehung: " + ClientState.rotation * 90 + "°" + lockInfo);
			} else {
				lines.add("§6Giant: §7Block/Item in die Hand nehmen oder Block anschauen");
			}

			if (ClientState.giantSnap) {
				lines.add(ClientState.gridOrigin == null
						? "§7Raster: wird mit dem ersten Riesen festgelegt"
						: "§7Raster: " + ClientState.gridSize + "er, Ursprung " + fmt(ClientState.gridOrigin));
			}

			lines.add("§7" + keyName(keyPaste) + " bauen  " + keyName(keyRotate) + " drehen  " + keyName(keyCancel) + " aus  " + keyName(keyUndo) + " rückgängig");
			lines.add(nudgeHint);
		} else if (ClientState.pasteMode && ClientState.selected != null) {
			var s = ClientState.selected;
			lines.add("§aEinfügen: §f" + displayName(s.name()) + " §7(" + s.sizeX() + "×" + s.sizeY() + "×" + s.sizeZ() + ")  Blick: "
					+ Placement.facingName(ClientState.effectiveFacing()) + "  Drehung: " + ClientState.rotation * 90 + "°" + lockInfo);

			if (ClientState.previewData == null) {
				lines.add("§7Lade Vorschau …");
			} else if (ClientState.previewOutlineOnly) {
				lines.add("§7Zu groß für Block-Vorschau – zeige nur den Umriss");
			}

			lines.add("§7" + keyName(keyPaste) + " einfügen  " + keyName(keyRotate) + " drehen  " + keyName(keyCancel) + " beenden  " + keyName(keyUndo) + " rückgängig");
			lines.add(nudgeHint);
		}

		if (ClientState.pos1 != null || ClientState.pos2 != null) {
			lines.add("§dAuswahl: §f" + (ClientState.pos1 == null ? "–" : fmt(ClientState.pos1)) + " §7→ §f"
					+ (ClientState.pos2 == null ? "–" : fmt(ClientState.pos2)) + sizeSuffix()
					+ (ClientState.hasSelection() && !ClientState.gradientMode
					? "  §7" + keyName(keySave) + " speichern  " + keyName(keyCopy) + " kopieren  " + keyName(keyGradient) + " Verlauf" : ""));
		}

		if (lines.isEmpty()) {
			return;
		}

		Font font = mc.font;
		int y = 4;

		for (String line : lines) {
			int w = font.width(line);
			graphics.fill(2, y - 2, 6 + w, y + font.lineHeight, 0x90000000);
			graphics.text(font, line, 4, y, 0xFFFFFFFF);
			y += font.lineHeight + 3;
		}
	}
}
