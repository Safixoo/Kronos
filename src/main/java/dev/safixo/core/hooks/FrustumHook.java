package dev.safixo.core.hooks;

import dev.safixo.client.render.gfx.state.GlMatrixTracker;
import dev.safixo.client.render.pipelines.terrain.cull.FrustumCuller;
import net.minecraft.client.renderer.culling.ClippingHelper;
import net.minecraft.client.renderer.culling.ClippingHelperImpl;
import org.joml.Matrix4f;

@SuppressWarnings("unused")
public class FrustumHook {
	private static final Matrix4f PROJ_MATRIX = new Matrix4f();
	private static final Matrix4f MODEL_VIEW_MATRIX = new Matrix4f();

	public static void init(ClippingHelperImpl clipper) {
		PROJ_MATRIX.set(GlMatrixTracker.PROJECTION_STACK.top());
		MODEL_VIEW_MATRIX.set(GlMatrixTracker.MODEL_VIEW_STACK.top());

		Matrix4f mvp = PROJ_MATRIX.mul(MODEL_VIEW_MATRIX, FrustumCuller.ProjModelViewMatrix);
		FrustumCuller.processMatrices(mvp);
	}

	public static boolean isBoxInFrustum(ClippingHelper clipper, double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
		return FrustumCuller.withinFrustumBounds((float) minX, (float) minY, (float) minZ, (float) maxX, (float) maxY, (float) maxZ);
	}
}
