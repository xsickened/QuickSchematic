package de.quickschematic.client;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Eigener Block-Raycast mit großer Reichweite (Voxel-Traversierung / DDA).
 * Liefert den getroffenen Block und die freie Zelle davor (= Einfügeanker).
 */
public final class Raycast {
	public record Hit(BlockPos block, BlockPos before) {
	}

	private Raycast() {
	}

	public static Hit cast(Level level, Vec3 eye, float yawDeg, float pitchDeg, double maxDistance) {
		double yaw = Math.toRadians(yawDeg);
		double pitch = Math.toRadians(pitchDeg);
		double dx = -Math.sin(yaw) * Math.cos(pitch);
		double dy = -Math.sin(pitch);
		double dz = Math.cos(yaw) * Math.cos(pitch);

		int x = (int) Math.floor(eye.x);
		int y = (int) Math.floor(eye.y);
		int z = (int) Math.floor(eye.z);

		int stepX = dx > 0 ? 1 : -1;
		int stepY = dy > 0 ? 1 : -1;
		int stepZ = dz > 0 ? 1 : -1;

		double tDeltaX = dx == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dx);
		double tDeltaY = dy == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dy);
		double tDeltaZ = dz == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dz);

		double tMaxX = dx == 0 ? Double.MAX_VALUE : (dx > 0 ? (x + 1 - eye.x) : (eye.x - x)) * tDeltaX;
		double tMaxY = dy == 0 ? Double.MAX_VALUE : (dy > 0 ? (y + 1 - eye.y) : (eye.y - y)) * tDeltaY;
		double tMaxZ = dz == 0 ? Double.MAX_VALUE : (dz > 0 ? (z + 1 - eye.z) : (eye.z - z)) * tDeltaZ;

		BlockPos previous = new BlockPos(x, y, z);
		double t = 0;

		while (t <= maxDistance) {
			if (tMaxX < tMaxY && tMaxX < tMaxZ) {
				x += stepX;
				t = tMaxX;
				tMaxX += tDeltaX;
			} else if (tMaxY < tMaxZ) {
				y += stepY;
				t = tMaxY;
				tMaxY += tDeltaY;
			} else {
				z += stepZ;
				t = tMaxZ;
				tMaxZ += tDeltaZ;
			}

			if (y < level.getMinY() - 1 || y > level.getMaxY() + 1) {
				return null;
			}

			BlockPos pos = new BlockPos(x, y, z);
			BlockState state = level.getBlockState(pos);

			if (!state.isAir() && !(state.getBlock() instanceof LiquidBlock)) {
				return new Hit(pos, previous);
			}

			previous = pos;
		}

		return null;
	}
}
