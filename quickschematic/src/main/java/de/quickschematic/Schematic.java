package de.quickschematic;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Eigenes, schlankes Schematic-Format (.qschem = GZIP-NBT).
 * Index eines Blocks: (y * sizeZ + z) * sizeX + x
 */
public final class Schematic {
	public static final int FORMAT_VERSION = 1;

	public final int sizeX, sizeY, sizeZ;
	/** Blickrichtung des Spielers beim Speichern (0=S,1=W,2=N,3=E). */
	public final int facing;
	public final List<BlockState> palette;
	public final int[] blocks;
	public final Map<Integer, CompoundTag> blockEntities;

	public Schematic(int sizeX, int sizeY, int sizeZ, int facing, List<BlockState> palette, int[] blocks, Map<Integer, CompoundTag> blockEntities) {
		this.sizeX = sizeX;
		this.sizeY = sizeY;
		this.sizeZ = sizeZ;
		this.facing = facing & 3;
		this.palette = palette;
		this.blocks = blocks;
		this.blockEntities = blockEntities;
	}

	public int volume() {
		return sizeX * sizeY * sizeZ;
	}

	public int index(int x, int y, int z) {
		return (y * sizeZ + z) * sizeX + x;
	}

	/** Liest einen Quader aus der Welt (inklusive Block-Entity-Daten wie Truheninhalte). */
	public static Schematic capture(ServerLevel level, BlockPos a, BlockPos b, int facing) {
		int minX = Math.min(a.getX(), b.getX()), minY = Math.min(a.getY(), b.getY()), minZ = Math.min(a.getZ(), b.getZ());
		int maxX = Math.max(a.getX(), b.getX()), maxY = Math.max(a.getY(), b.getY()), maxZ = Math.max(a.getZ(), b.getZ());
		int sx = maxX - minX + 1, sy = maxY - minY + 1, sz = maxZ - minZ + 1;

		List<BlockState> palette = new ArrayList<>();
		Map<BlockState, Integer> lookup = new HashMap<>();
		int[] blocks = new int[sx * sy * sz];
		Map<Integer, CompoundTag> blockEntities = new HashMap<>();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

		for (int y = 0; y < sy; y++) {
			for (int z = 0; z < sz; z++) {
				for (int x = 0; x < sx; x++) {
					pos.set(minX + x, minY + y, minZ + z);
					BlockState state = level.getBlockState(pos);
					Integer id = lookup.get(state);

					if (id == null) {
						id = palette.size();
						palette.add(state);
						lookup.put(state, id);
					}

					int index = (y * sz + z) * sx + x;
					blocks[index] = id;

					if (state.hasBlockEntity()) {
						BlockEntity be = level.getBlockEntity(pos);

						if (be != null) {
							CompoundTag data = be.saveWithFullMetadata(level.registryAccess());
							data.remove("x");
							data.remove("y");
							data.remove("z");
							blockEntities.put(index, data);
						}
					}
				}
			}
		}

		return new Schematic(sx, sy, sz, facing, palette, blocks, blockEntities);
	}

	/**
	 * Baut eine Schematic aus Block-IDs (für den Giant-Modus).
	 * voxels: 0 = Luft, k = palette[k-1]
	 */
	public static Schematic fromVoxels(int sx, int sy, int sz, int facing, List<BlockState> blockPalette, int[] voxels) {
		List<BlockState> palette = new ArrayList<>(blockPalette.size() + 1);
		palette.add(Blocks.AIR.defaultBlockState());
		palette.addAll(blockPalette);
		return new Schematic(sx, sy, sz, facing, palette, voxels.clone(), new HashMap<>());
	}

	public CompoundTag toNbt() {
		CompoundTag root = new CompoundTag();
		root.putInt("QSVersion", FORMAT_VERSION);
		root.put("Size", new IntArrayTag(new int[]{sizeX, sizeY, sizeZ}));
		root.putInt("Facing", facing);

		ListTag paletteTag = new ListTag();

		for (BlockState state : palette) {
			paletteTag.add(NbtUtils.writeBlockState(state));
		}

		root.put("Palette", paletteTag);
		root.put("Blocks", new IntArrayTag(blocks));

		ListTag beTag = new ListTag();

		for (Map.Entry<Integer, CompoundTag> e : blockEntities.entrySet()) {
			CompoundTag entry = new CompoundTag();
			entry.putInt("Index", e.getKey());
			entry.put("Data", e.getValue());
			beTag.add(entry);
		}

		root.put("BlockEntities", beTag);
		return root;
	}

	public static Schematic fromNbt(CompoundTag root, HolderGetter<Block> blocksLookup) throws IOException {
		int[] size = intArray(root, "Size");

		if (size == null || size.length != 3) {
			throw new IOException("Ungültige Schematic: Größe fehlt");
		}

		int facing = root.getIntOr("Facing", Placement.NORTH);
		List<BlockState> palette = new ArrayList<>();

		if (root.get("Palette") instanceof ListTag list) {
			for (Tag t : list) {
				if (t instanceof CompoundTag c) {
					palette.add(NbtUtils.readBlockState(blocksLookup, c));
				}
			}
		}

		int[] blocks = intArray(root, "Blocks");

		if (blocks == null || blocks.length != size[0] * size[1] * size[2] || palette.isEmpty()) {
			throw new IOException("Ungültige Schematic: Blockdaten beschädigt");
		}

		Map<Integer, CompoundTag> blockEntities = new HashMap<>();

		if (root.get("BlockEntities") instanceof ListTag list) {
			for (Tag t : list) {
				if (t instanceof CompoundTag c && c.get("Data") instanceof CompoundTag data) {
					blockEntities.put(c.getIntOr("Index", -1), data);
				}
			}
		}

		return new Schematic(size[0], size[1], size[2], facing, palette, blocks, blockEntities);
	}

	public static int[] intArray(CompoundTag tag, String key) {
		return tag.get(key) instanceof IntArrayTag arr ? arr.getAsIntArray() : null;
	}

	public void save(Path file) throws IOException {
		Files.createDirectories(file.getParent());
		NbtIo.writeCompressed(toNbt(), file);
	}

	public static Schematic load(Path file, ServerLevel level) throws IOException {
		CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
		return fromNbt(root, level.registryAccess().lookupOrThrow(Registries.BLOCK));
	}
}
