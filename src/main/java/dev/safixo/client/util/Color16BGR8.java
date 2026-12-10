package dev.safixo.client.util;

// Fits RGB8 into 16-bit channels which allows various SWAR abusing
// the fact that channels doesn't get overflowed as easy.
public class Color16BGR8 {
	private static final long R16_MASK = 0x00FFL << (16 * 0);
	private static final long G16_MASK = 0x00FFL << (16 * 1);
	private static final long B16_MASK = 0x00FFL << (16 * 2);

	private static final long RGB16_MASK = 0x0000_00FF_00FF_00FFL;

	public static long repackColor(int color) {
		return color & 0xFF | (color << 8) & G16_MASK | (color << 16) & B16_MASK;
	}

	// More or the function works like this:
	// 1 - Multiplies by [0, 2^8] factor.
	// 2 - Masks the bits 2^8 over.
	// 3 - Uses a distributive property trick with mul which simulates a couple of shifts + ors
	//     to leave the final color in the last 24 bits, also because of the trick limitations
	//     transposes BGR to RGB.
	// 4 - Shifts back the new color into in the first 24-bits.
	public static int transposeMul16to8(long color, int factor) {
		return (int) ((((color * factor) & (RGB16_MASK << 8)) * 0x1000001000001L) >>> (64 - 24));
	}

	public static long mul16(long color, int factor) {
		return ((color * factor) >>> 8) & RGB16_MASK;
	}

}
