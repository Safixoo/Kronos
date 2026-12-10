package dev.safixo.client.util;

public class MipmapUtil {
	private static final int LINEAR_PRECISION_BITS = 12;
	private static final int[] SRGB_TO_LINEAR = new int[256];
	private static final byte[] LINEAR_TO_SRGB = new byte[(1 << LINEAR_PRECISION_BITS) + 1];

	static {
		for (int i = 0; i < 256; i++) {
			SRGB_TO_LINEAR[i] = (int) Math.floor(Math.pow(i / 255.0, 2.2) * (double) (1 << LINEAR_PRECISION_BITS));
		}
		for (int i = 1; i <= 1 << LINEAR_PRECISION_BITS; i++) {
			LINEAR_TO_SRGB[i] = (byte) (Math.floor(Math.pow(i / (double) (1 << LINEAR_PRECISION_BITS), 1.0 / 2.2) * 255.0));
		}
	}

	public static int blend(int one, int two, int three, int four) {
		return averageRgba(averageRgba(one, two), averageRgba(three, four));
	}

	public static int averageRgba(int one, int two) {
		int alphaOne = unpackAlpha(one);
		int alphaTwo = unpackAlpha(two);

		if (alphaOne == 0) {
			return (two & 0x00FFFFFF) | ((alphaTwo >> 2) << 24);
		}
		if (alphaTwo == 0) {
			return (one & 0x00FFFFFF) | ((alphaOne >> 2) << 24);
		}

		return averageRgb(one, two, (alphaOne + alphaTwo) >> 1);
	}

	private static int unpackAlpha(int color) {
		return color >>> 24;
	}

	private static int averageRgb(int a, int b, int alpha) {
		int ar = unpackLR(a);
		int ag = unpackLG(a);
		int ab = unpackLB(a);

		int br = unpackLR(b);
		int bg = unpackLG(b);
		int bb = unpackLB(b);

		return packLinearToSrgb((ar + br) >> 1, (ag + bg) >> 1, (ab + bb) >> 1, alpha);
	}

	private static int averageRgb(int a, int b, int c, int d, int alpha) {
		int ar = unpackLR(a) + unpackLR(c);
		int ag = unpackLG(a) + unpackLG(c);
		int ab = unpackLB(a) + unpackLB(c);

		int br = unpackLR(b) + unpackLR(d);
		int bg = unpackLG(b) + unpackLG(d);
		int bb = unpackLB(b) + unpackLB(d);

		return packLinearToSrgb((ar + br) >> 2, (ag + bg) >> 2, (ab + bb) >> 2, alpha);
	}

	private static int unpackLR(int color) {
		return SRGB_TO_LINEAR[(color >>> 0) & 0xFF];
	}

	private static int unpackLG(int color) {
		return SRGB_TO_LINEAR[(color >>> 8) & 0xFF];
	}

	private static int unpackLB(int color) {
		return SRGB_TO_LINEAR[(color >>> 16) & 0xFF];
	}

	private static int unpackSRGB(int comp) {
		return LINEAR_TO_SRGB[comp] & 0xFF;
	}

	private static int packLinearToSrgb(int r, int g, int b, int a) {
		return unpackSRGB(b) << 16 | unpackSRGB(g) << 8 | unpackSRGB(r) | (a << 24);
	}
}
