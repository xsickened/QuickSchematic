package de.quickschematic;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import de.quickschematic.net.Payloads;

public class QuickSchematic implements ModInitializer {
	public static final String MOD_ID = Payloads.MOD_ID;
	public static final Logger LOGGER = LoggerFactory.getLogger("QuickSchematic");

	/** Obergrenze für eine einzelne Auswahl (z.B. 256 x 128 x 256). */
	public static final int MAX_VOLUME = 256 * 128 * 256;

	@Override
	public void onInitialize() {
		Payloads.register();

		ServerPlayNetworking.registerGlobalReceiver(Payloads.Save.TYPE, (p, ctx) -> handleSave(ctx.player(), p));
		ServerPlayNetworking.registerGlobalReceiver(Payloads.ListRequest.TYPE, (p, ctx) -> sendList(ctx.player()));
		ServerPlayNetworking.registerGlobalReceiver(Payloads.Paste.TYPE, (p, ctx) -> handlePaste(ctx.player(), p));
		ServerPlayNetworking.registerGlobalReceiver(Payloads.Giant.TYPE, (p, ctx) -> handleGiant(ctx.player(), p));
		ServerPlayNetworking.registerGlobalReceiver(Payloads.Delete.TYPE, (p, ctx) -> handleDelete(ctx.player(), p));
		ServerPlayNetworking.registerGlobalReceiver(Payloads.PreviewRequest.TYPE, (p, ctx) -> handlePreview(ctx.player(), p));
		ServerPlayNetworking.registerGlobalReceiver(Payloads.Undo.TYPE, (p, ctx) -> {
			if (allowed(ctx.player())) {
				PasteManager.undo(ctx.player());
			}
		});

		ServerTickEvents.END_SERVER_TICK.register(PasteManager::tick);
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> PasteManager.forget(handler.player.getUUID()));

		LOGGER.info("QuickSchematic geladen – Schematics liegen in {}", SchematicStorage.dir());
	}

	/** Nur im Kreativmodus erlaubt (sonst wäre es ein Item-/Block-Duplikator). */
	private static boolean allowed(ServerPlayer player) {
		if (player.getAbilities().instabuild) {
			return true;
		}

		player.sendOverlayMessage(Component.literal("§cQuickSchematic funktioniert nur im Kreativmodus."));
		return false;
	}

	private static ServerLevel level(ServerPlayer player) {
		return (ServerLevel) player.level();
	}

	private static void handleSave(ServerPlayer player, Payloads.Save p) {
		if (!allowed(player)) {
			return;
		}

		String name = SchematicStorage.sanitize(p.name());

		if (name == null) {
			player.sendOverlayMessage(Component.literal("§cUngültiger Name."));
			return;
		}

		long volume = (long) (Math.abs(p.pos1().getX() - p.pos2().getX()) + 1)
				* (Math.abs(p.pos1().getY() - p.pos2().getY()) + 1)
				* (Math.abs(p.pos1().getZ() - p.pos2().getZ()) + 1);

		if (volume > MAX_VOLUME) {
			player.sendOverlayMessage(Component.literal("§cAuswahl zu groß (" + volume + " Blöcke, max. " + MAX_VOLUME + ")."));
			return;
		}

		try {
			Schematic schematic = Schematic.capture(level(player), p.pos1(), p.pos2(), p.facing());
			schematic.save(SchematicStorage.file(name));
			if (name.startsWith(Payloads.CLIPBOARD_PREFIX)) {
				player.sendOverlayMessage(Component.literal("§aIn die Zwischenablage kopiert §7("
						+ schematic.sizeX + "×" + schematic.sizeY + "×" + schematic.sizeZ + ")"));
			} else {
				player.sendSystemMessage(Component.literal("§a[QuickSchematic] Gespeichert: §f" + name + " §7("
						+ schematic.sizeX + "×" + schematic.sizeY + "×" + schematic.sizeZ + ")"));
			}
			sendList(player);
		} catch (Exception e) {
			LOGGER.error("Speichern fehlgeschlagen", e);
			player.sendSystemMessage(Component.literal("§c[QuickSchematic] Speichern fehlgeschlagen: " + e.getMessage()));
		}
	}

	private static void sendList(ServerPlayer player) {
		ServerPlayNetworking.send(player, new Payloads.ListResponse(SchematicStorage.list()));
	}

	private static void handlePaste(ServerPlayer player, Payloads.Paste p) {
		if (!allowed(player)) {
			return;
		}

		String name = SchematicStorage.sanitize(p.name());
		Path file = name == null ? null : SchematicStorage.file(name);

		if (file == null || !Files.exists(file)) {
			player.sendOverlayMessage(Component.literal("§cSchematic nicht gefunden: " + p.name()));
			return;
		}

		if (!tooFar(player, p.anchor())) {
			try {
				ServerLevel level = level(player);
				Schematic s = Schematic.load(file, level);
				Placement.Layout layout = Placement.compute(s.sizeX, s.sizeY, s.sizeZ, s.facing, p.facing(), p.rotation(), p.anchor());
				PasteManager.paste(player, level, s, layout, p.pasteAir(), "Einfügen von " + name);
			} catch (Exception e) {
				LOGGER.error("Einfügen fehlgeschlagen", e);
				player.sendSystemMessage(Component.literal("§c[QuickSchematic] Laden fehlgeschlagen: " + e.getMessage()));
			}
		}
	}

	private static void handleGiant(ServerPlayer player, Payloads.Giant p) {
		if (!allowed(player) || tooFar(player, p.anchor())) {
			return;
		}

		int sx = p.sizeX(), sy = p.sizeY(), sz = p.sizeZ();

		if (sx < 1 || sy < 1 || sz < 1 || sx > Payloads.MAX_VOXEL_EDGE || sy > Payloads.MAX_VOXEL_EDGE || sz > Payloads.MAX_VOXEL_EDGE
				|| (long) sx * sy * sz > Payloads.MAX_VOXEL_VOLUME || p.voxels().length != sx * sy * sz) {
			player.sendOverlayMessage(Component.literal("§cUngültiges Giant-Modell."));
			return;
		}

		List<BlockState> palette = new ArrayList<>(p.palette().size());

		for (String id : p.palette()) {
			Identifier ident = Identifier.tryParse(id);
			Block block = ident == null ? Blocks.AIR : BuiltInRegistries.BLOCK.getValue(ident);
			palette.add(block.defaultBlockState());
		}

		for (int v : p.voxels()) {
			if (v < 0 || v > palette.size()) {
				player.sendOverlayMessage(Component.literal("§cUngültiges Giant-Modell."));
				return;
			}
		}

		Schematic s = Schematic.fromVoxels(sx, sy, sz, Placement.NORTH, palette, p.voxels());
		// Der Client schickt die exakte Ecke → Riesenblöcke liegen lückenlos im Raster
		Placement.Layout layout = Placement.fixed(sx, sy, sz, Placement.NORTH, p.facing(), p.rotation(), p.anchor());
		String label = p.label().length() > 40 ? p.label().substring(0, 40) : p.label();
		PasteManager.paste(player, level(player), s, layout, false, label);
	}

	/** Schickt den Inhalt einer Schematic (nur Block-IDs) für die halbtransparente Vorschau. */
	private static void handlePreview(ServerPlayer player, Payloads.PreviewRequest p) {
		String name = SchematicStorage.sanitize(p.name());
		Path file = name == null ? null : SchematicStorage.file(name);

		if (file == null || !Files.exists(file)) {
			return;
		}

		try {
			Schematic s = Schematic.load(file, level(player));
			List<String> ids = new ArrayList<>();
			int[] voxels = new int[0];

			if (s.volume() <= Payloads.MAX_PREVIEW_VOLUME) {
				// Palette (Blockzustände) → kompakte Liste von Block-IDs, Luft = 0
				Map<String, Integer> idIndex = new HashMap<>();
				int[] remap = new int[s.palette.size()];

				for (int i = 0; i < s.palette.size(); i++) {
					BlockState state = s.palette.get(i);

					if (state.isAir()) {
						remap[i] = 0;
						continue;
					}

					String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
					Integer index = idIndex.get(id);

					if (index == null) {
						ids.add(id);
						index = ids.size();
						idIndex.put(id, index);
					}

					remap[i] = index;
				}

				voxels = new int[s.blocks.length];

				for (int i = 0; i < voxels.length; i++) {
					voxels[i] = remap[s.blocks[i]];
				}
			}

			ServerPlayNetworking.send(player, new Payloads.PreviewData(name, s.sizeX, s.sizeY, s.sizeZ, ids, voxels));
		} catch (Exception e) {
			LOGGER.warn("Vorschau für {} fehlgeschlagen", name, e);
		}
	}

	private static void handleDelete(ServerPlayer player, Payloads.Delete p) {
		if (!allowed(player)) {
			return;
		}

		String name = SchematicStorage.sanitize(p.name());

		try {
			if (name != null && Files.deleteIfExists(SchematicStorage.file(name))) {
				player.sendOverlayMessage(Component.literal("§eGelöscht: " + name));
			}
		} catch (Exception e) {
			LOGGER.error("Löschen fehlgeschlagen", e);
		}

		sendList(player);
	}

	/** Schutz gegen Pakete mit absurden Positionen. */
	private static boolean tooFar(ServerPlayer player, BlockPos anchor) {
		double dist = Math.sqrt(player.blockPosition().distSqr(anchor));

		if (dist > 600) {
			player.sendOverlayMessage(Component.literal("§cZiel zu weit entfernt."));
			return true;
		}

		return false;
	}
}
