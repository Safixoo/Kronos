package dev.safixo.client.render.gfx.state;

import dev.safixo.client.util.memory.NativeBuffer;
import org.lwjgl.opengl.*;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

// Memoize the state of frequent raster states to reduce frequent gl calls and draw batch flushing,
// given that the game tends to change these states in a way that breaks the batching system pretty
// often and leads to many repeated gl calls.
@SuppressWarnings("unused")
public class GlDrawTracker {
	private static final FloatBuffer BUFFER = NativeBuffer.memAllocFloat(16);
	public static final boolean RASTER_CACHE = true;

	public static final int COLOR_MATERIAL_BIT  = 0b1000000000;
	public static final int LIGHT_0_BIT  		= 0b0100000000;
	public static final int LIGHT_1_BIT  		= 0b0010000000;
	public static final int ENABLE_TEXTURE_BIT  = 0b0001000000; // if the current unit is enabled or not
	public static final int SMOOTH_MODEL_BIT    = 0b0000100000;
	public static final int DEPTH_TEST_BIT      = 0b0000010000;
	public static final int DEPTH_MASK_BIT      = 0b0000001000;
	public static final int LIGHTING_BIT        = 0b0000000100;
	public static final int BLENDING_BIT        = 0b0000000010;
	public static final int CULLING_BIT         = 0b0000000001;

	// The awaiting to be bind "real" state.
	public static long TRACKED_STATE = DEPTH_MASK_BIT | DEPTH_TEST_BIT | SMOOTH_MODEL_BIT;

	// The bind state in the context.
	public static long CONTEXT_STATE = DEPTH_MASK_BIT | DEPTH_TEST_BIT | SMOOTH_MODEL_BIT ;

	// If the current unit has suffered texture enablement changes, used to check if
	// it should flush when texture unit changes or continue the batch of draws.
	private static boolean TEXTURE_2D_SWITCHES;

	public static boolean[] TEXTURING = new boolean[GL13.GL_TEXTURE31 - GL13.GL_TEXTURE0 + 1];

	public static void setBlendFunc(int sFact, int dFact) {
		TRACKED_STATE &= 0xFFFF;
		TRACKED_STATE |= (sFact & 0xFFFFL) << 16 | (dFact & 0xFFFFL) << 32;
	}

	public static int getDFactor(long stateMask) {
		return (int) ((stateMask >>> 32L) & 0xFFFF);
	}

	public static int getSFactor(long stateMask) {
		return (int) ((stateMask >>> 16L) & 0xFFFF);
	}

	public static void drawArraysByState(long stateMask, int mode, int first, int count) {
		GlMatrixTracker.loadCurrentMatrix();
		GlDrawTracker.flushRasterState(stateMask);
		GL11.glDrawArrays(mode, first, count);
	}

	public static void flushRasterState() {
		flushRasterState(TRACKED_STATE);
	}

	// stateMask is the mask of state that wants to enable/disabled currently
	public static void flushRasterState(long stateMask) {
		if (GlStateTracker.SKIP_CACHE || !RASTER_CACHE) {
			return;
		}

		if (stateMask != CONTEXT_STATE) {
			long diffMask = CONTEXT_STATE ^ stateMask;

			if ((diffMask & DEPTH_TEST_BIT) != 0) {
				setGlState(GL11.GL_DEPTH_TEST, (stateMask & DEPTH_TEST_BIT) != 0);
			}
			if ((diffMask & LIGHTING_BIT) != 0) {
				setGlState(GL11.GL_LIGHTING, (stateMask & LIGHTING_BIT) != 0);
			}
			if ((diffMask & BLENDING_BIT) != 0) {
				setGlState(GL11.GL_BLEND, (stateMask & BLENDING_BIT) != 0);
			}
			if ((diffMask & CULLING_BIT) != 0) {
				setGlState(GL11.GL_CULL_FACE, (stateMask & CULLING_BIT) != 0);
			}
			if ((diffMask & ENABLE_TEXTURE_BIT) != 0) {
				setGlState(GL11.GL_TEXTURE_2D, (stateMask & ENABLE_TEXTURE_BIT) != 0);
			}
			if ((diffMask & DEPTH_MASK_BIT) != 0) {
				GL11.glDepthMask((stateMask & DEPTH_MASK_BIT) != 0);
			}
			if ((diffMask & SMOOTH_MODEL_BIT) != 0) {
				GL11.glShadeModel((stateMask & SMOOTH_MODEL_BIT) != 0 ? GL11.GL_SMOOTH : GL11.GL_FLAT);
			}
			if ((diffMask & LIGHT_0_BIT) != 0) {
				setGlState(GL11.GL_LIGHT0, (stateMask & LIGHT_0_BIT) != 0);
			}
			if ((diffMask & LIGHT_1_BIT) != 0) {
				setGlState(GL11.GL_LIGHT1, (stateMask & LIGHT_1_BIT) != 0);
			}
			if ((diffMask & COLOR_MATERIAL_BIT) != 0) {
				setGlState(GL11.GL_COLOR_MATERIAL, (stateMask & COLOR_MATERIAL_BIT) != 0);
			}
			if ((diffMask >>> 16) != 0) {
				GL11.glBlendFunc(getSFactor(stateMask), getDFactor(stateMask));
			}

			CONTEXT_STATE = stateMask;
		}
	}

	public static void tryFlushByTextureEnablement() {
		if (!TEXTURE_2D_SWITCHES) {
			return;
		}

		GlStateTracker.flushDrawState();

		long diffMask = CONTEXT_STATE ^ TRACKED_STATE;
		if ((diffMask & ENABLE_TEXTURE_BIT) != 0) {
			setGlState(GL11.GL_TEXTURE_2D, (TRACKED_STATE & ENABLE_TEXTURE_BIT) != 0);
		}

		TEXTURE_2D_SWITCHES = false;
	}

	public static void noticeTextureUnitChange() {
		setContextBit(ENABLE_TEXTURE_BIT, GlBooleanTracker.isEnabled(GL11.GL_TEXTURE_2D));
		setTrackedBit(ENABLE_TEXTURE_BIT, GlBooleanTracker.isEnabled(GL11.GL_TEXTURE_2D));
	}

	public static boolean isRasterState(int cap, boolean state) {
		if (GlStateTracker.SKIP_CACHE || !GlDrawTracker.RASTER_CACHE) {
			return false;
		}

		if (cap == GL11.GL_TEXTURE_2D) {
			// If the texture 2D switch changes, check the unit, if the unit is different
			// to the one binded the texture tracker will flush all draws with the cached
			// texture 2d state until now.
			if (GlBooleanTracker.isEnabled(cap) != state) {
				GlTextureTracker.assertActiveTexture();
				TEXTURE_2D_SWITCHES = true;
			}

			GlBooleanTracker.setState(GL11.GL_TEXTURE_2D, state);
			GlDrawTracker.setTrackedBit(ENABLE_TEXTURE_BIT, state);
			return true;
		}

		int bit = 0;
		switch (cap) {
			case GL11.GL_DEPTH_TEST:
				bit = GlDrawTracker.DEPTH_TEST_BIT;
				break;
			case GL11.GL_CULL_FACE:
				bit = GlDrawTracker.CULLING_BIT;
				break;
			case GL11.GL_BLEND:
				bit = GlDrawTracker.BLENDING_BIT;
				break;
			case GL11.GL_LIGHTING:
				bit = GlDrawTracker.LIGHTING_BIT;
				break;
			case GL11.GL_COLOR_MATERIAL:
				bit = GlDrawTracker.COLOR_MATERIAL_BIT;
				break;
			case GL11.GL_LIGHT0:
				bit = GlDrawTracker.LIGHT_0_BIT;
				break;
			case GL11.GL_LIGHT1:
				bit = GlDrawTracker.LIGHT_1_BIT;
				break;
		}

		if (bit == 0) {
			return false;
		}

		GlDrawTracker.setTrackedBit(bit, state);
		GlBooleanTracker.setState(cap, state);

		return true;
	}

	public static void setTrackedBit(int bit, boolean state) {
		if (state) {
			TRACKED_STATE |= bit;
		} else {
			TRACKED_STATE &= ~bit;
		}
	}

	public static void setContextBit(int bit, boolean state) {
		if (state) {
			CONTEXT_STATE |= bit;
		} else {
			CONTEXT_STATE &= ~bit;
		}
	}

	public static boolean getTrackedBit(int bit) {
		return (TRACKED_STATE & bit) != 0;
	}


	public static boolean getContextBit(int bit) {
		return (CONTEXT_STATE & bit) != 0;
	}

	public static void setGlState(int cap, boolean turn) {
		if (turn) {
			GL11.glEnable(cap);
		} else {
			GL11.glDisable(cap);
		}
	}

	public static void glDrawArrays(int mode, int first, int count) {
		GlMatrixTracker.loadCurrentMatrix();
		GlStateTracker.flushDrawState();
		GlDrawTracker.flushRasterState();

		GL11.glDrawArrays(mode, first, count);
	}

	public static void glDrawElementsBaseVertex(int mode, int count, int type, long indices, int baseVertex) {
		GlMatrixTracker.loadCurrentMatrix();
		GlStateTracker.flushDrawState();
		GlDrawTracker.flushRasterState();

		GL32.glDrawElementsBaseVertex(mode, count, type, indices, baseVertex);
	}

	public static void glMultiDrawArrays(int mode, IntBuffer piFirst, IntBuffer piCount) {
		GlMatrixTracker.loadCurrentMatrix();
		GlStateTracker.flushDrawState();
		GlDrawTracker.flushRasterState();

		GL14.glMultiDrawArrays(mode, piFirst, piCount);
	}

	public static void glMultiDrawElementsIndirect(int mode, int type, ByteBuffer indirect, int primcount, int stride) {
		GlMatrixTracker.loadCurrentMatrix();
		GlStateTracker.flushDrawState();
		GlDrawTracker.flushRasterState();

		GL43.glMultiDrawElementsIndirect(mode, type, indirect, primcount, stride);
	}

	public static void glMultiDrawArraysIndirect(int mode, ByteBuffer indirect, int primCount, int stride) {
		GlMatrixTracker.loadCurrentMatrix();
		GlStateTracker.flushDrawState();
		GlDrawTracker.flushRasterState();

		GL43.glMultiDrawArraysIndirect(mode, indirect, primCount, stride);
	}


	public static void glDrawArraysInstancedBaseInstance(int mode, int first, int count, int primcount, int baseinstance) {
		GlMatrixTracker.loadCurrentMatrix();
		GlStateTracker.flushDrawState();
		GlDrawTracker.flushRasterState();

		GL42.glDrawArraysInstancedBaseInstance(mode, first, count, primcount, baseinstance);
	}
}
