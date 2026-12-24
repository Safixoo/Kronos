package dev.safixo.client.render.pipelines.terrain.shader;

import dev.safixo.KronosCoreMod;
import dev.safixo.client.render.gfx.shader.GlProgram;
import dev.safixo.client.render.gfx.state.GlFogTracker;
import dev.safixo.client.util.data.PrimitivesFlags;
import dev.safixo.client.util.memory.NativeBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiNewChat;
import org.joml.Matrix4f;
import org.lwjgl.opengl.*;
import dev.safixo.client.render.pipelines.terrain.cull.FrustumCuller;
import dev.safixo.client.util.data.CameraData;
import dev.safixo.client.render.vertex.writers.TerrainFormat;

import java.nio.FloatBuffer;

public class TerrainProgram extends GlProgram {
	private int u_RegionPos;
	private int u_TexId, u_LightTex;
	private int u_ProjModelViewMat;
	public int u_FogColor;

	private static final FloatBuffer MATRIX = NativeBuffer.memAllocFloat(16);

	public TerrainProgram() {
		super("terrain/terrain_vertex.glsl", "terrain/terrain_fragment.glsl");

		if (KronosCoreMod.IN_DEV) {
			GuiNewChat chat = Minecraft.getMinecraft().ingameGUI.getChatGUI();
			chat.printChatMessage("Terrain shaders reloaded!");
		}

		this.useProgram();
		GL20.glUniform1i(this.u_TexId, 0);
		GL20.glUniform1i(this.u_LightTex, 1);
		this.disableProgram();
	}

	@Override
	public void useProgram() {
		super.useProgram();
	}

	@Override
	public void disableProgram() {
		super.disableProgram();
	}

	@Override
	public void processUniformLocations() {
		this.u_TexId = GL20.glGetUniformLocation(this.getHandle(), "u_TexId");
		this.u_LightTex = GL20.glGetUniformLocation(this.getHandle(), "u_LightTex");

		this.u_RegionPos = GL20.glGetUniformLocation(this.getHandle(), "u_RegionPos");
		this.u_FogColor = GL20.glGetUniformLocation(this.getHandle(), "u_FogColor");

		this.u_ProjModelViewMat = GL20.glGetUniformLocation(this.getHandle(), "u_ProjModelViewMat");
	}

	public void setupUniforms(boolean noFog) {
		Matrix4f projMvp = new Matrix4f(FrustumCuller.ProjModelViewMatrix);

		GL20.glUniformMatrix4(this.u_ProjModelViewMat, false, projMvp.scale((float) (1.0 / TerrainFormat.SCALE)).get(MATRIX));
		GL20.glUniform3f(this.u_FogColor, GlFogTracker.FOG_COLOR_R, GlFogTracker.FOG_COLOR_G, GlFogTracker.FOG_COLOR_B);
	}

	public void setupRegionOffset(CameraData camera, int regionX, int regionY, int regionZ) {
		// First the integer subtraction to avoid float precision loss.
		float offsetX = (regionX - camera.intX) - camera.fractX;
		float offsetY = (regionY - camera.intY) - camera.fractY;
		float offsetZ = (regionZ - camera.intZ) - camera.fractZ;

		float radius = TerrainFormat.RADIUS;
		float scale = TerrainFormat.SCALE;

		GL20.glUniform3f(this.u_RegionPos, (offsetX - radius) * scale, (offsetY - radius) * scale, (offsetZ - radius) * scale);
	}
}
