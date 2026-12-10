package de.quickschematic;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;

/**
 * Reine Mathematik für Ausrichtung und Platzierung. Wird von Client (Vorschau)
 * und Server (echtes Einfügen) identisch benutzt, damit die Vorschau exakt passt.
 *
 * Blickrichtungen als Zahl (wie Vanilla "2D data value"): 0=Süd, 1=West, 2=Nord, 3=Ost.
 * +1 entspricht einer Drehung um 90° im Uhrzeigersinn (von oben gesehen).
 */
public final class Placement {
	public static final int SOUTH = 0, WEST = 1, NORTH = 2, EAST = 3;

	private Placement() {
	}

	/** Horizontale Blickrichtung aus dem Gierwinkel (yaw) des Spielers. */
	public static int facingFromYaw(float yaw) {
		return ((int) Math.floor(yaw / 90.0 + 0.5)) & 3;
	}

	public static int stepX(int facing) {
		return switch (facing & 3) {
			case WEST -> -1;
			case EAST -> 1;
			default -> 0;
		};
	}

	public static int stepZ(int facing) {
		return switch (facing & 3) {
			case SOUTH -> 1;
			case NORTH -> -1;
			default -> 0;
		};
	}

	public static String facingName(int facing) {
		return switch (facing & 3) {
			case SOUTH -> "Süd";
			case WEST -> "West";
			case NORTH -> "Nord";
			default -> "Ost";
		};
	}

	/** Anzahl 90°-Schritte (im Uhrzeigersinn) von der gespeicherten zur aktuellen Richtung plus Zusatzdrehung. */
	public static int steps(int savedFacing, int facing, int extraRotation) {
		return (facing - savedFacing + extraRotation) & 3;
	}

	public static Rotation rotation(int steps) {
		return switch (steps & 3) {
			case 1 -> Rotation.CLOCKWISE_90;
			case 2 -> Rotation.CLOCKWISE_180;
			case 3 -> Rotation.COUNTERCLOCKWISE_90;
			default -> Rotation.NONE;
		};
	}

	/** Neue lokale X-Koordinate nach Drehung um {@code steps}×90° im Uhrzeigersinn. */
	public static int rotX(int x, int z, int sx, int sz, int steps) {
		return switch (steps & 3) {
			case 1 -> sz - 1 - z;
			case 2 -> sx - 1 - x;
			case 3 -> z;
			default -> x;
		};
	}

	/** Neue lokale Z-Koordinate nach Drehung um {@code steps}×90° im Uhrzeigersinn. */
	public static int rotZ(int x, int z, int sx, int sz, int steps) {
		return switch (steps & 3) {
			case 1 -> x;
			case 2 -> sz - 1 - z;
			case 3 -> sx - 1 - x;
			default -> z;
		};
	}

	/**
	 * Ergebnis der Platzierung: kleinste Ecke in der Welt, Drehschritte und gedrehte Maße.
	 */
	public record Layout(BlockPos min, int steps, int sizeX, int sizeY, int sizeZ) {
		public BlockPos max() {
			return min.offset(sizeX - 1, sizeY - 1, sizeZ - 1);
		}
	}

	/** Gedrehtes Layout mit fest vorgegebener kleinster Ecke (z.B. auf ein Raster eingerastet). */
	public static Layout fixed(int sx, int sy, int sz, int savedFacing, int facing, int extraRotation, BlockPos min) {
		int steps = steps(savedFacing, facing, extraRotation);
		int rx = (steps & 1) == 0 ? sx : sz;
		int rz = (steps & 1) == 0 ? sz : sx;
		return new Layout(min, steps, rx, sy, rz);
	}

	/**
	 * Rastet eine Position auf ein Gitter mit Zellgröße {@code cell} ein, dessen Ursprung {@code origin} ist.
	 * Ergebnis ist die kleinste Ecke der Rasterzelle, in der {@code pos} liegt.
	 */
	public static BlockPos snap(BlockPos pos, BlockPos origin, int cell) {
		return new BlockPos(
				Math.floorDiv(pos.getX() - origin.getX(), cell) * cell + origin.getX(),
				Math.floorDiv(pos.getY() - origin.getY(), cell) * cell + origin.getY(),
				Math.floorDiv(pos.getZ() - origin.getZ(), cell) * cell + origin.getZ());
	}

	/**
	 * Legt die Schematic so vor den Spieler, dass ihre nahe Kante am Ankerblock liegt,
	 * sie sich in Blickrichtung nach vorne erstreckt und seitlich zentriert ist.
	 */
	public static Layout compute(int sx, int sy, int sz, int savedFacing, int facing, int extraRotation, BlockPos anchor) {
		int steps = steps(savedFacing, facing, extraRotation);
		int rx = (steps & 1) == 0 ? sx : sz;
		int rz = (steps & 1) == 0 ? sz : sx;

		int fx = stepX(facing);
		int fz = stepZ(facing);
		int right = (facing + 1) & 3;
		int rX = stepX(right);
		int rZ = stepZ(right);

		int depth = fx != 0 ? rx : rz;
		int width = fx != 0 ? rz : rx;
		int half = width / 2;

		int startX = anchor.getX() - rX * half;
		int startZ = anchor.getZ() - rZ * half;
		int farX = startX + rX * (width - 1) + fx * (depth - 1);
		int farZ = startZ + rZ * (width - 1) + fz * (depth - 1);

		BlockPos min = new BlockPos(Math.min(startX, farX), anchor.getY(), Math.min(startZ, farZ));
		return new Layout(min, steps, rx, sy, rz);
	}
}
