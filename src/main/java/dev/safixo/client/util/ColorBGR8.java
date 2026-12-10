package dev.safixo.client.util;

public class ColorBGR8 {
	private static final float NORMALIZED_TO_U8 = 255.0F;
	private static final float U8_TO_NORMALIZED = 1.0F / NORMALIZED_TO_U8;

	private static final float NORMALIZED_TO_FACTOR = 256.0F;
	private static final float FACTOR_TO_NORMALIZED = 1.0F / NORMALIZED_TO_FACTOR;

	public static int packColor(float r, float g, float b) {
		int blue = normToInt(b);
		int green = normToInt(g);
		int red = normToInt(r);

		return (blue << 16) | (green << 8) | (red << 0);
	}

	public static int packColor(int r, int g, int b) {
		return (b << 16) | (g << 8) | (r << 0);
	}

	public static int mulColor(int color, float factor) {
		return mulColor(color, normToFactor(factor));
	}

	public static int mulColor(int color, int factor) {
		int gr = ((color & 0x00FF00) * factor);
		int rb = ((color & 0xFF00FF) * factor);

		return (gr & 0x00FF00_00 | rb & 0xFF00FF_00) >>> 8;
	}

	public static int rgbToBgr(int color) {
		return (color & 0xFF) << 16 | (color & 0x00FF00) | ((color & 0xFF0000) >> 16);
	}

	public static int normToInt(float color) {
		return (int) (color * NORMALIZED_TO_U8) & 0xFF;
	}

	public static int normToFactor(float color) {
		return (int) (color * NORMALIZED_TO_FACTOR);
	}

	public static int intToNorm(int color) {
		return (int) (color * U8_TO_NORMALIZED);
	}

	public static int extractRed(int color) {
		return (color >>> 0) & 0xFF;
	}

	public static int extractGreen(int color) {
		return (color >>> 8) & 0xFF;
	}

	public static int extractBlue(int color) {
		return (color >>> 16) & 0xFF;
	}
}
