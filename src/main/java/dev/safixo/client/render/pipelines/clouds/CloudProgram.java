package dev.safixo.client.render.pipelines.clouds;

import dev.safixo.client.render.gfx.shader.GlProgram;
import dev.safixo.client.render.gfx.state.GlMatrixTracker;
import dev.safixo.client.util.ColorBGR8;
import dev.safixo.client.util.memory.NativeBuffer;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL20;

import java.nio.FloatBuffer;

public class CloudProgram extends GlProgram {
	public static final int CLOUD_BUFFER_UNIT = 8;

	private int u_CloudOffset;
	private int u_Color;
	private int u_Distance;
	private int u_Mvp;
	private int u_CloudBuffer;
	private int u_PlayerCell;
	private int u_Vertices;

	private int lastPlayerX;
	private int lastPlayerZ;
	private int lastDistance;
	private int lastColor;

	private static final FloatBuffer MATRIX = NativeBuffer.memAllocFloat(16);

	public CloudProgram() {
		super("clouds/clouds_vertex.glsl", "clouds/clouds_fragment.glsl");

		this.useProgram();

		GL20.glUniform1i(this.u_CloudBuffer, CloudProgram.CLOUD_BUFFER_UNIT);
		FloatBuffer buffer = NativeBuffer.memAllocFloat(4 * 4 * 6);
		fillVerticesInfo(buffer);

		GL20.glUniform4(this.u_Vertices, buffer);

		this.disableProgram();
	}

	private static void fillVerticesInfo(FloatBuffer buffer) {
		// YN
		insertVertex(buffer, 0, 0, 0);
		insertVertex(buffer, 1, 0, 0);
		insertVertex(buffer, 1, 0, 1);
		insertVertex(buffer, 0, 0, 1);
		// YP
		insertVertex(buffer, 0, 1, 1);
		insertVertex(buffer, 1, 1, 1);
		insertVertex(buffer, 1, 1, 0);
		insertVertex(buffer, 0, 1, 0);
		// ZN
		insertVertex(buffer, 0, 1, 0);
		insertVertex(buffer, 1, 1, 0);
		insertVertex(buffer, 1, 0, 0);
		insertVertex(buffer, 0, 0, 0);
		// ZP
		insertVertex(buffer, 0, 0, 1);
		insertVertex(buffer, 1, 0, 1);
		insertVertex(buffer, 1, 1, 1);
		insertVertex(buffer, 0, 1, 1);
		// XN
		insertVertex(buffer, 0, 0, 1);
		insertVertex(buffer, 0, 1, 1);
		insertVertex(buffer, 0, 1, 0);
		insertVertex(buffer, 0, 0, 0);
		// XP
		insertVertex(buffer, 1, 0, 0);
		insertVertex(buffer, 1, 1, 0);
		insertVertex(buffer, 1, 1, 1);
		insertVertex(buffer, 1, 0, 1);

		buffer.flip();
	}

	private static void insertVertex(FloatBuffer buffer, float x, float y, float z) {
		y *= CloudRenderer.LENGTH_Y_SHRINKER;

		buffer.put(x);
		buffer.put(y);
		buffer.put(z);
		buffer.put(0);
	}

	@Override
	public void processUniformLocations() {
		this.u_CloudOffset = GL20.glGetUniformLocation(this.getHandle(), "u_CloudOffset");
		this.u_Mvp = GL20.glGetUniformLocation(this.getHandle(), "u_Mvp");
		this.u_Color = GL20.glGetUniformLocation(this.getHandle(), "u_Color");
		this.u_PlayerCell = GL20.glGetUniformLocation(this.getHandle(), "u_PlayerCell");
		this.u_Distance = GL20.glGetUniformLocation(this.getHandle(), "u_Distance");
		this.u_CloudBuffer = GL20.glGetUniformLocation(this.getHandle(), "u_CloudBuffer");
		this.u_Vertices = GL20.glGetUniformLocation(this.getHandle(), "u_Vertices");
	}

	public void uploadUniforms(float r, float g, float b, float a, int distance) {
		int color = ColorBGR8.packColor(r, g, b) | ColorBGR8.normToInt(a) << 24;

		if (color != this.lastColor) {
			GL20.glUniform4f(this.u_Color, r / 255.0f, g / 255.0f, b / 255.0f, a * CloudRenderer.CLOUD_ALPHA);
		}

		if (distance != this.lastDistance) {
			GL20.glUniform1f(this.u_Distance, distance);
		}
		Matrix4f modelViewMat = GlMatrixTracker.MODEL_VIEW_STACK.top();
		Matrix4f projMat = GlMatrixTracker.PROJECTION_STACK.top();

		Matrix4f mvp = projMat.mul(modelViewMat, new Matrix4f());
		GL20.glUniformMatrix4(this.u_Mvp, false,
			mvp.scale(CloudRenderer.CLOUD_WIDTH, CloudRenderer.CLOUD_HEIGHT / CloudRenderer.LENGTH_Y_SHRINKER, CloudRenderer.CLOUD_WIDTH
		).get(MATRIX));

		this.lastDistance = distance;
		this.lastColor = color;
	}

	public void setPlayerCell(int cellX, int cellZ) {
		if (cellX != this.lastPlayerX || cellZ != this.lastPlayerZ) {
			GL20.glUniform2i(this.u_PlayerCell, cellX, cellZ);
		}

		this.lastPlayerX = cellX;
		this.lastPlayerZ = cellZ;
	}

	public void setOffset(float worldOffsetX, float worldOffsetY, float worldOffsetZ) {
		GL20.glUniform3f(this.u_CloudOffset, worldOffsetX, (worldOffsetY / CloudRenderer.CLOUD_HEIGHT) * CloudRenderer.LENGTH_Y_SHRINKER, worldOffsetZ);
	}
}
