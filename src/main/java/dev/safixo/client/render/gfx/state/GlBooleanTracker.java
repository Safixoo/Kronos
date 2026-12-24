package dev.safixo.client.render.gfx.state;

import dev.safixo.client.render.FrameDebug;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

@SuppressWarnings("unused")
public class GlBooleanTracker {
	static final byte[] CAP_BITS = new byte[32827];

	private static final byte DEFINED_DISABLED = 0;
	private static final byte UNDEFINED = 1;
	private static final byte DEFINED_ENABLED = 2;

	public static final IntOpenHashSet CAPS_OUTPUTTED = new IntOpenHashSet();

	public static boolean isStateKnown(int cap) {
		if (cap == GL11.GL_TEXTURE_2D) {
			return true;
		}
		return CAP_BITS[cap] != UNDEFINED;
	}

	public static boolean isEnabled(int cap) {
		if (cap == GL11.GL_TEXTURE_2D) {
			return GlTextureTracker.ENABLED_2D_TEXTURES[GlTextureTracker.ACTIVE_UNIT];
		}
		return CAP_BITS[cap] == DEFINED_ENABLED;
	}

	public static boolean isDisabled(int cap) {
		if (cap == GL11.GL_TEXTURE_2D) {
			return !GlTextureTracker.ENABLED_2D_TEXTURES[GlTextureTracker.ACTIVE_UNIT];
		}
		return CAP_BITS[cap] == DEFINED_DISABLED;
	}

	protected static void setState(int cap, boolean state) {
		if (cap == GL11.GL_TEXTURE_2D) {
			GlTextureTracker.ENABLED_2D_TEXTURES[GlTextureTracker.ACTIVE_UNIT] = state;
		} else {
			CAP_BITS[cap] = state ? DEFINED_ENABLED : DEFINED_DISABLED;
		}
	}

	public static void glEnable(int cap) {
		if (FrameDebug.DEBUG_GL_STATE && !CAPS_OUTPUTTED.contains(cap)) {
			CAPS_OUTPUTTED.add(cap);
		}

		if (GlDrawTracker.isRasterState(cap, true)) {
			return;
		}

		if (!isEnabled(cap) || GlStateTracker.SKIP_CACHE) {
			if (cap == GL11.GL_TEXTURE_2D) {
				GlTextureTracker.assertActiveTexture();
			}
			GlStateTracker.flushDrawState();
			setState(cap, true);

			GL11.glEnable(cap);
		}
	}

	public static void glDisable(int cap) {
		if (FrameDebug.DEBUG_GL_STATE && !CAPS_OUTPUTTED.contains(cap)) {
			CAPS_OUTPUTTED.add(cap);
		}

		if (GlDrawTracker.isRasterState(cap, false)) {
			return;
		}

		if (cap == GL12.GL_RESCALE_NORMAL) {
			return;
		}

		if (!isDisabled(cap) || GlStateTracker.SKIP_CACHE) {
			if (cap == GL11.GL_TEXTURE_2D) {
				GlTextureTracker.assertActiveTexture();
			}
			GlStateTracker.flushDrawState();
			setState(cap, false);

			GL11.glDisable(cap);
		}
	}

	public static void glDepthMask(boolean state) {
		GlDrawTracker.setTrackedBit(GlDrawTracker.DEPTH_MASK_BIT, state);

		if (GlStateTracker.SKIP_CACHE || !GlDrawTracker.RASTER_CACHE) {
			GlStateTracker.flushDrawState();
			GL11.glDepthMask(state);
		}
	}
}
