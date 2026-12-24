package dev.safixo.client.render.gfx.state;

import dev.safixo.client.util.MathExt;
import org.lwjgl.opengl.GL11;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

@SuppressWarnings("unused")
public class GlFogTracker {
	public static int FOG_MODE;
	public static float FOG_START, FOG_END, FOG_DENSITY;
	public static float FOG_COLOR_R, FOG_COLOR_G, FOG_COLOR_B, FOG_COLOR_A;

	public static void glFogi(int mode, int value) {
		if (mode == GL11.GL_FOG_MODE) {
			if (FOG_MODE == value) {
				return;
			}
			FOG_MODE = value;
		}

		GlStateTracker.flushDrawState();
		GL11.glFogi(mode, value);
	}

	public static void glFogf(int mode, float value) {
		if (mode == GL11.GL_FOG_START) {
			if (MathExt.equals(FOG_START, value)) {
				return;
			}
			FOG_START = value;
		} else if (mode == GL11.GL_FOG_END) {
			if (MathExt.equals(FOG_END, value)) {
				return;
			}
			FOG_END = value;
		} else if (mode == GL11.GL_FOG_DENSITY) {
			if (MathExt.equals(FOG_DENSITY, value)) {
				return;
			}
			FOG_DENSITY = value;
		}

		GlStateTracker.flushDrawState();
		GL11.glFogf(mode, value);
	}

	public static void glFog(int mode, IntBuffer value) {
		GlStateTracker.flushDrawState();
		GL11.glFog(mode, value);
	}

	public static void glFog(int mode, FloatBuffer value) {
		if (mode == GL11.GL_FOG_COLOR) {
			float r = value.get(0);
			float g = value.get(1);
			float b = value.get(2);
			float a = value.get(3);

			if (MathExt.equals(r, FOG_COLOR_R) && MathExt.equals(g, FOG_COLOR_G) && MathExt.equals(b, FOG_COLOR_B) && MathExt.equals(a, FOG_COLOR_A)) {
				return;
			}

			FOG_COLOR_R = r;
			FOG_COLOR_G = g;
			FOG_COLOR_B = b;
			FOG_COLOR_A = a;
		}

		GlStateTracker.flushDrawState();
		GL11.glFog(mode, value);
	}
}
