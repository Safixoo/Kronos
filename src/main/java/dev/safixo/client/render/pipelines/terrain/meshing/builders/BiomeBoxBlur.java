package dev.safixo.client.render.pipelines.terrain.meshing.builders;

import dev.safixo.client.util.MathExt;

// Algorithm although optimized taken from Sodium!
public class BiomeBoxBlur {
	public static void blur(long[] src, long[] tmp, int[] result, int width, int height, int radius) {
		blurImpl(src, tmp, radius, width - radius, width, 0, height, height, radius); // X-axis
		blurImpl(tmp, src, radius, width - radius, width, radius, height - radius, height, radius); // Y-axis

		averageArea(src, result, radius, width, height);
	}

	private static void averageArea(long[] src, int[] result, int radius, int width, int height) {
		int sampleSize = MathExt.square(radius * 2 + 1);
		long multiplier = getAveragingMultiplier(sampleSize);

		int biomeIndex = 0;

		// All steps (unordered):
		// - Gets the average based given sampleSize sum.
		// - Compress each color component from 16-bit wide to 8-bit.
		// - Packs it back int BGR8/RGB8 (it doesn't matter which because it is handled the same).
		for (int y = radius; y < height - radius; y++) {
			int sx = getIndex(radius, y, width);
			int ex = getIndex(width - radius, y, width);

			for (int index = sx; index < ex; index++) {
				long c16 = src[index];

				long rb = ((c16 & 0xFFFF_0000_FFFFL) * multiplier) & (0x00FF_0000_00FFL << 16);
				long g  = ((c16 & 0x0000_FFFF_0000L) * multiplier) & (0x0000_00FF_0000L << 16);

				result[biomeIndex++] = (int) (rb >>> 16 | rb >>> 32 | g >>> 24);
			}
		}
	}

	private static void blurImpl(long[] src, long[] dst, int x0, int x1, int width, int y0, int y1, int height, int radius) {
		for (int y = y0; y < y1; y++) {
			long accRGB = 0;

			int windowPivotIndex = getIndex(x0, y, width);
			int windowTailIndex = windowPivotIndex - radius;
			int windowHeadIndex = windowPivotIndex + radius;

			// Initialize window
			for (int x = -radius; x <= radius; x++) {
				accRGB += src[windowPivotIndex + x];
			}

			// Scan forwards
			int x = x0;

			while (true) {
				// The x and y coordinates are transposed to flip the output image
				// noinspection SuspiciousNameCombination
				dst[getIndex(y, x, width)] = accRGB;
				x++;

				if (x >= x1) {
					break;
				}

				// Remove the color values that are behind the window
				accRGB -= src[windowTailIndex++];

				// Add the color values that are ahead of the window
				accRGB += src[++windowHeadIndex];
			}
		}
	}

	/**
	 * Pre-computes a multiplier that can be used to avoid costly division when averaging the color data in the
	 * sliding window.
	 *
	 * @param size The size of the rolling window
	 * @author 2No2Name
	 */
	private static long getAveragingMultiplier(int size) {
		return (long) Math.ceil((1L << 16) / (double) size);
	}

	public static long repackColor(long color) {
		return (color & 0xFF) | (color & 0xFF00) << 8 | (color & 0xFF0000) << 16;
	}

	private static int getIndex(int x, int y, int width) {
		return x + (y * width);
	}

	public static long maskGreen(long c16) {
		return c16 & 0x0000_FFFF_0000L;
	}

	public static long maskRedBlue(long c16) {
		return c16 & 0xFFFF_0000_FFFFL;
	}

	public static long getRed(long c16) {
		return c16 & 0xFFFFL;
	}

	public static long getGreen(long c16) {
		return c16 >>> 16 & 0xFFFFL;
	}

	public static long getBlue(long c16) {
		return c16 >>> 32;
	}
}
