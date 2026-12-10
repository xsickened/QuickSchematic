package de.quickschematic;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Clearable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.TagValueInput;

/**
 * Setzt Schematics verteilt über mehrere Ticks (kein Server-Hänger bei großen Bauten)
 * und merkt sich pro Spieler die letzten Einfügungen für "Rückgängig".
 */
public final class PasteManager {
	/** Blöcke pro Server-Tick. */
	public static final int BLOCKS_PER_TICK = 60_000;
	public static final int MAX_UNDO = 10;

	private static final Deque<Job> JOBS = new ArrayDeque<>();
	private static final Map<UUID, Deque<UndoEntry>> UNDO = new HashMap<>();

	private record UndoEntry(ServerLevel level, Schematic snapshot, BlockPos min) {
	}

	private static final class Job {
		final UUID player;
		final ServerLevel level;
		final Schematic schematic;
		final BlockPos min;
		final int steps;
		final Rotation rotation;
		final boolean pasteAir;
		final String label;
		int cursor;
		int placed;

		Job(UUID player, ServerLevel level, Schematic schematic, BlockPos min, int steps, boolean pasteAir, String label) {
			this.player = player;
			this.level = level;
			this.schematic = schematic;
			this.min = min;
			this.steps = steps & 3;
			this.rotation = Placement.rotation(steps);
			this.pasteAir = pasteAir;
			this.label = label;
		}
	}

	private PasteManager() {
	}

	/** Startet das Einfügen. Vorher wird der Zielbereich für "Rückgängig" gesichert. */
	public static void paste(ServerPlayer player, ServerLevel level, Schematic schematic, Placement.Layout layout, boolean pasteAir, String label) {
		Schematic snapshot = Schematic.capture(level, layout.min(), layout.max(), Placement.NORTH);
		Deque<UndoEntry> stack = UNDO.computeIfAbsent(player.getUUID(), k -> new ArrayDeque<>());
		stack.push(new UndoEntry(level, snapshot, layout.min()));

		while (stack.size() > MAX_UNDO) {
			stack.removeLast();
		}

		JOBS.add(new Job(player.getUUID(), level, schematic, layout.min(), layout.steps(), pasteAir, label));
	}

	public static void undo(ServerPlayer player) {
		Deque<UndoEntry> stack = UNDO.get(player.getUUID());

		if (stack == null || stack.isEmpty()) {
			player.sendOverlayMessage(Component.literal("§cNichts zum Rückgängigmachen."));
			return;
		}

		UndoEntry entry = stack.pop();
		JOBS.add(new Job(player.getUUID(), entry.level, entry.snapshot, entry.min, 0, true, "Rückgängig"));
	}

	public static void forget(UUID player) {
		UNDO.remove(player);
	}

	public static void tick(MinecraftServer server) {
		int budget = BLOCKS_PER_TICK;
		Iterator<Job> it = JOBS.iterator();

		while (budget > 0 && it.hasNext()) {
			Job job = it.next();
			budget = run(job, budget);

			if (job.cursor >= job.schematic.volume()) {
				it.remove();
				ServerPlayer player = server.getPlayerList().getPlayer(job.player);

				if (player != null) {
					player.sendOverlayMessage(Component.literal("§a" + job.label + " fertig: " + job.placed + " Blöcke gesetzt."));
				}
			}
		}
	}

	private static int run(Job job, int budget) {
		Schematic s = job.schematic;
		ServerLevel level = job.level;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int volume = s.volume();
		int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

		while (budget > 0 && job.cursor < volume) {
			int i = job.cursor++;
			BlockState state = s.palette.get(s.blocks[i]);

			if (!job.pasteAir && state.isAir()) {
				continue;
			}

			budget--;
			int x = i % s.sizeX;
			int z = (i / s.sizeX) % s.sizeZ;
			int y = i / (s.sizeX * s.sizeZ);
			int wx = job.min.getX() + Placement.rotX(x, z, s.sizeX, s.sizeZ, job.steps);
			int wz = job.min.getZ() + Placement.rotZ(x, z, s.sizeX, s.sizeZ, job.steps);
			pos.set(wx, job.min.getY() + y, wz);

			if (!level.isInWorldBounds(pos)) {
				continue;
			}

			BlockState rotated = state.rotate(job.rotation);
			BlockEntity old = level.getBlockEntity(pos);

			// Inhalt alter Truhen o.ä. leeren, damit beim Ersetzen nichts herausfällt
			if (old instanceof Clearable clearable) {
				clearable.clearContent();
			}

			if (level.setBlock(pos, rotated, flags)) {
				job.placed++;
			}

			CompoundTag data = s.blockEntities.get(i);

			if (data != null) {
				BlockEntity be = level.getBlockEntity(pos);

				if (be != null) {
					be.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data));
					be.setChanged();
					level.sendBlockUpdated(pos, rotated, rotated, Block.UPDATE_ALL);
				}
			}
		}

		return budget;
	}
}
