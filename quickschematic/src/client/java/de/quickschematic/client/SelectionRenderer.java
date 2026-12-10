package de.quickschematic.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;

import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;

import de.quickschematic.Placement;

/** Zeichnet Auswahl und Einfüge-Vorschau als halbtransparente Boxen mit Kanten. */
public final class SelectionRenderer {
	private static final int SELECTION_FILL = ARGB.color(40, 60, 140, 255);
	private static final int SELECTION_EDGE = ARGB.color(220, 80, 170, 255);
	private static final int POS1_COLOR = ARGB.color(120, 255, 80, 80);
	private static final int POS2_COLOR = ARGB.color(120, 80, 120, 255);
	private static final int PASTE_FILL = ARGB.color(45, 80, 255, 120);
	private static final int PASTE_EDGE = ARGB.color(230, 80, 255, 120);
	private static final int GIANT_FILL = ARGB.color(45, 255, 170, 40);
	private static final int GIANT_EDGE = ARGB.color(230, 255, 170, 40);
	private static final int MODEL_EDGE = ARGB.color(230, 230, 90, 255);
	private static final int MODEL_FILL = ARGB.color(45, 230, 90, 255);
	private static final int GRADIENT_EDGE = ARGB.color(230, 90, 220, 255);
	private static final int GRADIENT_FILL = ARGB.color(45, 90, 220, 255);
	private static final int FRONT_MARK = ARGB.color(160, 255, 255, 255);

	private SelectionRenderer() {
	}

	public static void register() {
		LevelRenderEvents.BEFORE_TRANSLUCENT_TERRAIN.register(SelectionRenderer::render);
	}

	private static void render(LevelRenderContext context) {
		boolean any = ClientState.pos1 != null || ClientState.pos2 != null || ClientState.pasteMode || ClientState.giantMode
				|| ClientState.gradientMode || ClientState.modelMode;

		if (!any) {
			return;
		}

		Vec3 camera = context.levelState().cameraRenderState.pos;
		PoseStack poseStack = context.poseStack();
		poseStack.pushPose();
		poseStack.translate(-camera.x, -camera.y, -camera.z);

		if (ClientState.pos1 != null) {
			box(context, poseStack, new AABB(ClientState.pos1).inflate(0.02), POS1_COLOR, POS1_COLOR);
		}

		if (ClientState.pos2 != null) {
			box(context, poseStack, new AABB(ClientState.pos2).inflate(0.02), POS2_COLOR, POS2_COLOR);
		}

		if (ClientState.hasSelection() && !ClientState.gradientMode) {
			box(context, poseStack, region(ClientState.pos1, ClientState.pos2), SELECTION_FILL, SELECTION_EDGE);
		}

		Placement.Layout layout = ClientState.previewLayout();

		if (layout != null) {
			boolean giant = ClientState.giantMode;
			boolean gradient = ClientState.gradientMode;
			boolean model = ClientState.modelMode;
			int edgeColor = gradient ? GRADIENT_EDGE : model ? MODEL_EDGE : giant ? GIANT_EDGE : PASTE_EDGE;
			int fillColor = gradient ? GRADIENT_FILL : model ? MODEL_FILL : giant ? GIANT_FILL : PASTE_FILL;
			AABB area = region(layout.min(), layout.max());
			GhostMesh mesh = ClientState.ghostMesh(Minecraft.getInstance(), layout);

			if (mesh != null) {
				// halbtransparente Blöcke + nur Kanten des Rahmens
				poseStack.pushPose();
				poseStack.translate(layout.min().getX(), layout.min().getY(), layout.min().getZ());
				context.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.debugFilledBox(), mesh::emit);
				poseStack.popPose();
				box(context, poseStack, area, 0, edgeColor);
			} else {
				box(context, poseStack, area, fillColor, edgeColor);
			}

			// kleiner weißer Marker am Anker, damit man sieht, wo vorne ist
			if (!gradient && ClientState.effectiveAnchor() != null) {
				Vec3 c = Vec3.atCenterOf(ClientState.effectiveAnchor());
				box(context, poseStack, new AABB(c.x - 0.15, c.y - 0.5, c.z - 0.15, c.x + 0.15, c.y - 0.2, c.z + 0.15), FRONT_MARK, FRONT_MARK);
			}
		}

		poseStack.popPose();
	}

	private static AABB region(BlockPos a, BlockPos b) {
		return new AABB(
				Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
				Math.max(a.getX(), b.getX()) + 1, Math.max(a.getY(), b.getY()) + 1, Math.max(a.getZ(), b.getZ()) + 1
		).inflate(0.01);
	}

	private static void box(LevelRenderContext context, PoseStack poseStack, AABB box, int fill, int edge) {
		double t = Math.max(0.03, Math.min(0.12, box.getXsize() / 80.0));
		context.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.debugFilledBox(), (pose, buffer) -> {
			if ((fill >>> 24) != 0) {
				filledBox(pose, buffer, box, fill);
			}

			// 12 Kanten als dünne Quader
			double x0 = box.minX, y0 = box.minY, z0 = box.minZ, x1 = box.maxX, y1 = box.maxY, z1 = box.maxZ;

			for (double y : new double[]{y0, y1}) {
				for (double z : new double[]{z0, z1}) {
					filledBox(pose, buffer, new AABB(x0, y - t, z - t, x1, y + t, z + t), edge);
				}
			}

			for (double x : new double[]{x0, x1}) {
				for (double z : new double[]{z0, z1}) {
					filledBox(pose, buffer, new AABB(x - t, y0, z - t, x + t, y1, z + t), edge);
				}
			}

			for (double x : new double[]{x0, x1}) {
				for (double y : new double[]{y0, y1}) {
					filledBox(pose, buffer, new AABB(x - t, y - t, z0, x + t, y + t, z1), edge);
				}
			}
		});
	}

	private static void filledBox(PoseStack.Pose pose, VertexConsumer vc, AABB b, int color) {
		float x0 = (float) b.minX, y0 = (float) b.minY, z0 = (float) b.minZ;
		float x1 = (float) b.maxX, y1 = (float) b.maxY, z1 = (float) b.maxZ;
		// vorne
		vc.addVertex(pose, x0, y0, z0).setColor(color);
		vc.addVertex(pose, x1, y0, z0).setColor(color);
		vc.addVertex(pose, x1, y1, z0).setColor(color);
		vc.addVertex(pose, x0, y1, z0).setColor(color);
		// hinten
		vc.addVertex(pose, x1, y0, z1).setColor(color);
		vc.addVertex(pose, x0, y0, z1).setColor(color);
		vc.addVertex(pose, x0, y1, z1).setColor(color);
		vc.addVertex(pose, x1, y1, z1).setColor(color);
		// links
		vc.addVertex(pose, x0, y0, z1).setColor(color);
		vc.addVertex(pose, x0, y0, z0).setColor(color);
		vc.addVertex(pose, x0, y1, z0).setColor(color);
		vc.addVertex(pose, x0, y1, z1).setColor(color);
		// rechts
		vc.addVertex(pose, x1, y0, z0).setColor(color);
		vc.addVertex(pose, x1, y0, z1).setColor(color);
		vc.addVertex(pose, x1, y1, z1).setColor(color);
		vc.addVertex(pose, x1, y1, z0).setColor(color);
		// oben
		vc.addVertex(pose, x0, y1, z0).setColor(color);
		vc.addVertex(pose, x1, y1, z0).setColor(color);
		vc.addVertex(pose, x1, y1, z1).setColor(color);
		vc.addVertex(pose, x0, y1, z1).setColor(color);
		// unten
		vc.addVertex(pose, x0, y0, z1).setColor(color);
		vc.addVertex(pose, x1, y0, z1).setColor(color);
		vc.addVertex(pose, x1, y0, z0).setColor(color);
		vc.addVertex(pose, x0, y0, z0).setColor(color);
	}
}
