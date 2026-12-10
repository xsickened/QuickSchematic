package de.quickschematic.net;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;

/** Alle Netzwerkpakete des Mods. */
public final class Payloads {
	public static final String MOD_ID = "quickschematic";
	/** Max. Größe eines Giant-Pakets (128³ Voxel als VarInt + Palette). */
	public static final int MAX_GIANT_PACKET = 16 * 1024 * 1024;
	/** Max. Größe eines Vorschau-Pakets (Server → Client). */
	public static final int MAX_PREVIEW_PACKET = 32 * 1024 * 1024;
	/** Bis zu dieser Blockanzahl schickt der Server den Inhalt für die Geister-Vorschau. */
	public static final int MAX_PREVIEW_VOLUME = 4_000_000;
	/** Max. Blöcke eines vom Client berechneten Voxel-Modells (Giant, Farbverlauf). */
	public static final int MAX_VOXEL_VOLUME = 2_097_152;
	/** Max. Kantenlänge eines Voxel-Modells. */
	public static final int MAX_VOXEL_EDGE = 512;
	/** Namensanfang der privaten Zwischenablage (wird in der Liste ausgeblendet). */
	public static final String CLIPBOARD_PREFIX = "_zw_";

	private static void writeVoxels(FriendlyByteBuf buf, List<String> palette, int[] voxels) {
		buf.writeVarInt(palette.size());

		for (String id : palette) {
			buf.writeUtf(id);
		}

		buf.writeVarInt(voxels.length);

		for (int v : voxels) {
			buf.writeVarInt(v);
		}
	}

	private static List<String> readPalette(FriendlyByteBuf buf) {
		int size = buf.readVarInt();

		if (size < 0 || size > 65536) {
			throw new IllegalArgumentException("Palette zu groß");
		}

		List<String> palette = new ArrayList<>(size);

		for (int i = 0; i < size; i++) {
			palette.add(buf.readUtf());
		}

		return palette;
	}

	private static int[] readVoxels(FriendlyByteBuf buf, int max) {
		int count = buf.readVarInt();

		if (count < 0 || count > max) {
			throw new IllegalArgumentException("Zu viele Voxel");
		}

		int[] voxels = new int[count];

		for (int i = 0; i < count; i++) {
			voxels[i] = buf.readVarInt();
		}

		return voxels;
	}

	private Payloads() {
	}

	private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> typeOf(String path) {
		return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(MOD_ID, path));
	}

	public static void register() {
		PayloadTypeRegistry.serverboundPlay().register(Save.TYPE, Save.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ListRequest.TYPE, ListRequest.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(Paste.TYPE, Paste.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(Undo.TYPE, Undo.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(Delete.TYPE, Delete.CODEC);
		PayloadTypeRegistry.serverboundPlay().registerLarge(Giant.TYPE, Giant.CODEC, MAX_GIANT_PACKET);
		PayloadTypeRegistry.serverboundPlay().register(PreviewRequest.TYPE, PreviewRequest.CODEC);
		PayloadTypeRegistry.clientboundPlay().registerLarge(ListResponse.TYPE, ListResponse.CODEC, 1024 * 1024);
		PayloadTypeRegistry.clientboundPlay().registerLarge(PreviewData.TYPE, PreviewData.CODEC, MAX_PREVIEW_PACKET);
	}

	/** Infos zu einer gespeicherten Schematic (für Liste und Vorschau). */
	public record SchematicInfo(String name, int sizeX, int sizeY, int sizeZ, int facing) {
		void write(FriendlyByteBuf buf) {
			buf.writeUtf(name);
			buf.writeVarInt(sizeX);
			buf.writeVarInt(sizeY);
			buf.writeVarInt(sizeZ);
			buf.writeVarInt(facing);
		}

		static SchematicInfo read(FriendlyByteBuf buf) {
			return new SchematicInfo(buf.readUtf(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
		}
	}

	// ---------------------------------------------------------------- Client -> Server

	public record Save(String name, BlockPos pos1, BlockPos pos2, int facing) implements CustomPacketPayload {
		public static final Type<Save> TYPE = typeOf("save");
		public static final StreamCodec<FriendlyByteBuf, Save> CODEC = StreamCodec.ofMember(Save::write, Save::read);

		private void write(FriendlyByteBuf buf) {
			buf.writeUtf(name);
			buf.writeBlockPos(pos1);
			buf.writeBlockPos(pos2);
			buf.writeVarInt(facing);
		}

		private static Save read(FriendlyByteBuf buf) {
			return new Save(buf.readUtf(), buf.readBlockPos(), buf.readBlockPos(), buf.readVarInt());
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record ListRequest(int unused) implements CustomPacketPayload {
		public static final ListRequest INSTANCE = new ListRequest(0);
		public static final Type<ListRequest> TYPE = typeOf("list_request");
		public static final StreamCodec<FriendlyByteBuf, ListRequest> CODEC = StreamCodec.ofMember(ListRequest::write, ListRequest::read);

		private void write(FriendlyByteBuf buf) {
			buf.writeVarInt(unused);
		}

		private static ListRequest read(FriendlyByteBuf buf) {
			buf.readVarInt();
			return INSTANCE;
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record Paste(String name, BlockPos anchor, int facing, int rotation, boolean pasteAir) implements CustomPacketPayload {
		public static final Type<Paste> TYPE = typeOf("paste");
		public static final StreamCodec<FriendlyByteBuf, Paste> CODEC = StreamCodec.ofMember(Paste::write, Paste::read);

		private void write(FriendlyByteBuf buf) {
			buf.writeUtf(name);
			buf.writeBlockPos(anchor);
			buf.writeVarInt(facing);
			buf.writeVarInt(rotation);
			buf.writeBoolean(pasteAir);
		}

		private static Paste read(FriendlyByteBuf buf) {
			return new Paste(buf.readUtf(), buf.readBlockPos(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean());
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record Undo(int unused) implements CustomPacketPayload {
		public static final Undo INSTANCE = new Undo(0);
		public static final Type<Undo> TYPE = typeOf("undo");
		public static final StreamCodec<FriendlyByteBuf, Undo> CODEC = StreamCodec.ofMember(Undo::write, Undo::read);

		private void write(FriendlyByteBuf buf) {
			buf.writeVarInt(unused);
		}

		private static Undo read(FriendlyByteBuf buf) {
			buf.readVarInt();
			return INSTANCE;
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	public record Delete(String name) implements CustomPacketPayload {
		public static final Type<Delete> TYPE = typeOf("delete");
		public static final StreamCodec<FriendlyByteBuf, Delete> CODEC = StreamCodec.ofMember(Delete::write, Delete::read);

		private void write(FriendlyByteBuf buf) {
			buf.writeUtf(name);
		}

		private static Delete read(FriendlyByteBuf buf) {
			return new Delete(buf.readUtf());
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/**
	 * Vom Client berechnetes Voxel-Modell (Giant-Modus und Farbverlauf): der Client berechnet die Pixel-Skulptur aus der Textur und schickt die Voxel.
	 * Koordinaten sind im "Blick nach Norden"-Rahmen; der Server dreht wie bei einer Schematic.
	 * {@code anchor} ist hier die exakte kleinste Ecke (vom Client berechnet, ggf. auf das Giant-Raster
	 * eingerastet), damit Vorschau und Ergebnis garantiert übereinstimmen.
	 * voxels: 0 = Luft, k = palette[k-1] (Block-IDs wie "minecraft:white_wool").
	 */
	public record Giant(String label, BlockPos anchor, int facing, int rotation, int sizeX, int sizeY, int sizeZ, List<String> palette, int[] voxels) implements CustomPacketPayload {
		public static final Type<Giant> TYPE = typeOf("giant");
		public static final StreamCodec<FriendlyByteBuf, Giant> CODEC = StreamCodec.ofMember(Giant::write, Giant::read);

		private void write(FriendlyByteBuf buf) {
			buf.writeUtf(label);
			buf.writeBlockPos(anchor);
			buf.writeVarInt(facing);
			buf.writeVarInt(rotation);
			buf.writeVarInt(sizeX);
			buf.writeVarInt(sizeY);
			buf.writeVarInt(sizeZ);
			writeVoxels(buf, palette, voxels);
		}

		private static Giant read(FriendlyByteBuf buf) {
			String label = buf.readUtf();
			BlockPos anchor = buf.readBlockPos();
			int facing = buf.readVarInt();
			int rotation = buf.readVarInt();
			int sx = buf.readVarInt();
			int sy = buf.readVarInt();
			int sz = buf.readVarInt();
			List<String> palette = readPalette(buf);
			int[] voxels = readVoxels(buf, MAX_VOXEL_VOLUME);
			return new Giant(label, anchor, facing, rotation, sx, sy, sz, palette, voxels);
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	/** Client möchte den Inhalt einer Schematic für die Geister-Vorschau. */
	public record PreviewRequest(String name) implements CustomPacketPayload {
		public static final Type<PreviewRequest> TYPE = typeOf("preview_request");
		public static final StreamCodec<FriendlyByteBuf, PreviewRequest> CODEC = StreamCodec.ofMember(PreviewRequest::write, PreviewRequest::read);

		private void write(FriendlyByteBuf buf) {
			buf.writeUtf(name);
		}

		private static PreviewRequest read(FriendlyByteBuf buf) {
			return new PreviewRequest(buf.readUtf());
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}

	// ---------------------------------------------------------------- Server -> Client

	/**
	 * Inhalt einer Schematic für die Vorschau (ungedreht, Index (y*sz+z)*sx+x).
	 * voxels: 0 = Luft, k = palette[k-1] (Block-IDs). Leeres voxels-Array = zu groß, nur Umriss zeigen.
	 */
	public record PreviewData(String name, int sizeX, int sizeY, int sizeZ, List<String> palette, int[] voxels) implements CustomPacketPayload {
		public static final Type<PreviewData> TYPE = typeOf("preview_data");
		public static final StreamCodec<FriendlyByteBuf, PreviewData> CODEC = StreamCodec.ofMember(PreviewData::write, PreviewData::read);

		private void write(FriendlyByteBuf buf) {
			buf.writeUtf(name);
			buf.writeVarInt(sizeX);
			buf.writeVarInt(sizeY);
			buf.writeVarInt(sizeZ);
			writeVoxels(buf, palette, voxels);
		}

		private static PreviewData read(FriendlyByteBuf buf) {
			String name = buf.readUtf();
			int sx = buf.readVarInt(), sy = buf.readVarInt(), sz = buf.readVarInt();
			List<String> palette = readPalette(buf);
			int[] voxels = readVoxels(buf, MAX_PREVIEW_VOLUME);
			return new PreviewData(name, sx, sy, sz, palette, voxels);
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}


	public record ListResponse(List<SchematicInfo> entries) implements CustomPacketPayload {
		public static final Type<ListResponse> TYPE = typeOf("list_response");
		public static final StreamCodec<FriendlyByteBuf, ListResponse> CODEC = StreamCodec.ofMember(ListResponse::write, ListResponse::read);

		private void write(FriendlyByteBuf buf) {
			buf.writeVarInt(entries.size());

			for (SchematicInfo info : entries) {
				info.write(buf);
			}
		}

		private static ListResponse read(FriendlyByteBuf buf) {
			int n = buf.readVarInt();
			List<SchematicInfo> list = new ArrayList<>(n);

			for (int i = 0; i < n; i++) {
				list.add(SchematicInfo.read(buf));
			}

			return new ListResponse(list);
		}

		@Override
		public Type<? extends CustomPacketPayload> type() {
			return TYPE;
		}
	}
}
