package de.quickschematic.client;

import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import de.quickschematic.Placement;
import de.quickschematic.net.Payloads;
import de.quickschematic.net.Payloads.SchematicInfo;

/** Gesamter Client-Zustand des Mods. */
public final class ClientState {
	// Auswahl
	public static BlockPos pos1;
	public static BlockPos pos2;

	// Einfügen
	public static SchematicInfo selected;
	public static boolean pasteMode;
	public static int rotation;
	public static boolean pasteAir = true;

	// Giant
	public static boolean giantMode;
	public static String giantKey;
	public static GiantBuilder.Model giantModel;
	/** Riesenblöcke rasten auf ein gemeinsames Gitter ein, damit sie perfekt aneinander/übereinander passen. */
	public static boolean giantSnap = true;
	/** Ursprung und Zellgröße des Giant-Rasters (wird beim ersten Giant automatisch gesetzt). */
	public static BlockPos gridOrigin;
	public static int gridSize;

	// Farbverlauf
	public static boolean gradientMode;
	public static String gradientKey;
	public static GiantBuilder.Model gradientModel;

	// 3D-Modell (Daten/Einstellungen in ModelImport)
	public static boolean modelMode;

	// Vorschau festhalten / feinjustieren
	public static boolean locked;
	public static BlockPos lockedAnchor;
	public static int lockedFacing;

	// Liste vom Server
	public static List<SchematicInfo> schematics = List.of();
	public static boolean listLoaded;

	// Inhalt der gewählten Schematic für die Geister-Vorschau (vom Server)
	public static Payloads.PreviewData previewData;

	// Mesh-Cache der Vorschau
	private static Object meshSource;
	private static int meshSteps = -1;
	private static GhostMesh mesh;
	/** true, wenn die Vorschau zu groß ist und nur der Umriss gezeigt wird. */
	public static boolean previewOutlineOnly;

	// pro Tick aktualisiert
	public static Raycast.Hit hit;
	public static BlockPos anchor;
	public static int facing;

	private ClientState() {
	}

	/** Anker der Vorschau: festgehalten oder dort, wo man hinschaut. */
	public static BlockPos effectiveAnchor() {
		return locked && lockedAnchor != null ? lockedAnchor : anchor;
	}

	/** Blickrichtung der Vorschau: festgehalten oder aktuelle. */
	public static int effectiveFacing() {
		return locked ? lockedFacing : facing;
	}

	public static void lock() {
		if (!locked && anchor != null) {
			locked = true;
			lockedAnchor = anchor;
			lockedFacing = facing;
		}
	}

	public static void unlock() {
		locked = false;
		lockedAnchor = null;
	}

	/** Beendet alle Vorschau-Modi (Einfügen, Giant, Verlauf). */
	public static void leaveModes() {
		pasteMode = false;
		giantMode = false;
		gradientMode = false;
		if (modelMode) {
			de.quickschematic.client.model.ModelImport.cancel();
		}
		modelMode = false;
		giantModel = null;
		giantKey = null;
		gradientModel = null;
		gradientKey = null;
		rotation = 0;
		unlock();
	}

	public static boolean hasSelection() {
		return pos1 != null && pos2 != null;
	}

	public static BlockPos selectionMin() {
		return new BlockPos(Math.min(pos1.getX(), pos2.getX()), Math.min(pos1.getY(), pos2.getY()), Math.min(pos1.getZ(), pos2.getZ()));
	}

	public static int[] selectionSize() {
		if (!hasSelection()) {
			return null;
		}

		return new int[]{
				Math.abs(pos1.getX() - pos2.getX()) + 1,
				Math.abs(pos1.getY() - pos2.getY()) + 1,
				Math.abs(pos1.getZ() - pos2.getZ()) + 1
		};
	}

	/** Aktuelle Vorschau (Schematic, Giant oder Verlauf) oder null. */
	public static Placement.Layout previewLayout() {
		if (gradientMode) {
			if (gradientModel == null || !hasSelection()) {
				return null;
			}

			// Verlauf liegt immer genau auf der Auswahl, ungedreht
			return Placement.fixed(gradientModel.sizeX(), gradientModel.sizeY(), gradientModel.sizeZ(),
					Placement.NORTH, Placement.NORTH, 0, selectionMin());
		}

		BlockPos a = effectiveAnchor();
		int f = effectiveFacing();

		if (a == null) {
			return null;
		}

		if (pasteMode && selected != null) {
			return Placement.compute(selected.sizeX(), selected.sizeY(), selected.sizeZ(), selected.facing(), f, rotation, a);
		}

		if (modelMode && de.quickschematic.client.model.ModelImport.current != null) {
			GiantBuilder.Model m = de.quickschematic.client.model.ModelImport.current;
			return Placement.compute(m.sizeX(), m.sizeY(), m.sizeZ(), Placement.NORTH, f, rotation, a);
		}

		if (giantMode && giantModel != null) {
			GiantBuilder.Model m = giantModel;
			Placement.Layout free = Placement.compute(m.sizeX(), m.sizeY(), m.sizeZ(), Placement.NORTH, f, rotation, a);
			int cell = giantCell(m);

			if (giantSnap && gridOrigin != null && gridSize == cell) {
				// Rasterzelle, in der der Zielpunkt liegt (Seite eines Riesen anschauen → Nachbarzelle)
				return Placement.fixed(m.sizeX(), m.sizeY(), m.sizeZ(), Placement.NORTH, f, rotation,
						Placement.snap(a, gridOrigin, cell));
			}

			return free;
		}

		return null;
	}

	/** Halbtransparentes Vorschau-Mesh für die aktuelle Platzierung (gecacht pro Inhalt + Drehung). */
	public static GhostMesh ghostMesh(Minecraft mc, Placement.Layout layout) {
		Object source;
		int sx, sy, sz;
		List<String> palette;
		int[] voxels;

		if (gradientMode && gradientModel != null) {
			GiantBuilder.Model m = gradientModel;
			source = m;
			sx = m.sizeX();
			sy = m.sizeY();
			sz = m.sizeZ();
			palette = m.palette();
			voxels = m.voxels();
		} else if (pasteMode && selected != null) {
			Payloads.PreviewData data = previewData;

			if (data == null || !data.name().equals(selected.name())) {
				previewOutlineOnly = false;
				return null; // noch nicht geladen
			}

			source = data;
			sx = data.sizeX();
			sy = data.sizeY();
			sz = data.sizeZ();
			palette = data.palette();
			voxels = data.voxels();
		} else if (modelMode && de.quickschematic.client.model.ModelImport.current != null) {
			GiantBuilder.Model m = de.quickschematic.client.model.ModelImport.current;
			source = m;
			sx = m.sizeX();
			sy = m.sizeY();
			sz = m.sizeZ();
			palette = m.palette();
			voxels = m.voxels();
		} else if (giantMode && giantModel != null) {
			source = giantModel;
			sx = giantModel.sizeX();
			sy = giantModel.sizeY();
			sz = giantModel.sizeZ();
			palette = giantModel.palette();
			voxels = giantModel.voxels();
		} else {
			return null;
		}

		if (source != meshSource || layout.steps() != meshSteps) {
			meshSource = source;
			meshSteps = layout.steps();
			mesh = GhostMesh.build(mc, sx, sy, sz, palette, voxels, layout.steps());
			previewOutlineOnly = mesh == null;
		}

		return mesh;
	}

	/** Kantenlänge einer Giant-Rasterzelle (= Texturauflösung, z.B. 16). */
	public static int giantCell(GiantBuilder.Model m) {
		return Math.max(m.sizeX(), Math.max(m.sizeY(), m.sizeZ()));
	}

	/** Nach Ressourcenpaket-Wechsel o.ä.: Mesh neu bauen. */
	public static void invalidateMesh() {
		meshSource = null;
		mesh = null;
	}
}
