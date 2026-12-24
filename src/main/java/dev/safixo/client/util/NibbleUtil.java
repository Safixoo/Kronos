package dev.safixo.client.util;

public class NibbleUtil {
	public static int getNibble(byte[] array, int index) {
		int arrayIndex = index >> 1;
		int shift = (index << 2) & 0b100;

		return (array[arrayIndex] & 0xFF) >>> shift & 0xF;
	}

	public static int getLightNibble(byte[] skyArray, byte[] blockArray, int index) {
		int arrayIndex = index >> 1;
		int shift = (index << 2) & 0b100;

		int skyLight = (skyArray[arrayIndex] & 0xFF) << (20 - shift);
		int blockLight = (blockArray[arrayIndex] & 0xFF) << (4 - shift);

		return (skyLight | blockLight) & 0x00F0_00F0;
	}

	public static int getLightNibbleNullable(byte[] skyArray, byte[] blockArray, int index, int minBlockLight) {
		int arrayIndex = index >> 1;
		int shift = (index << 2) & 0b100;

		int skyLight = skyArray == null ? 0 : (skyArray[arrayIndex] & 0xFF) << (20 - shift);
		int blockLight = blockArray == null ? 0 : (blockArray[arrayIndex] & 0xFF) << (4 - shift);

		return (skyLight | Math.max(blockLight, minBlockLight << 4)) & 0x00F0_00F0;
	}

	public static int getLightNibble(byte[] skyArray, byte[] blockArray, int index, int minBlockLight) {
		int arrayIndex = index >> 1;
		int shift = (index << 2) & 0b100;

		int skyLight = (skyArray[arrayIndex] & 0xFF) << (20 - shift);
		int blockLight = (blockArray[arrayIndex] & 0xFF) << (4 - shift);

		return (skyLight | Math.max(blockLight, minBlockLight << 4)) & 0x00F0_00F0;
	}

	public static void setNibble(byte[] array, int index, int value) {
		int arrayIndex = index >> 1;
		int shift = (index << 2) & 0b100;

		value = array[arrayIndex] & (0xF0 >>> shift) | (value & 0xF) << shift;
		array[arrayIndex] = (byte) value;
	}
}
