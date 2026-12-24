package dev.safixo.client.util.collection;

import dev.safixo.client.util.memory.UnsafeUtil;
import org.joml.Matrix4f;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.nio.FloatBuffer;

/**
 * JOML already have a very useful Matrix4fStack, the problem is that it can be very performance intensive with its
 * matrix copies when popping and pushing. (TODO: Check if it works in 32-bit)
 */
public class Matrix4Stack {
	private static final int LONG_BYTES = 8;
	public static final long M00_OFFSET;

	static {
		Field m00;

		try {
			m00 = Matrix4f.class.getDeclaredField("m00");
			M00_OFFSET = UnsafeUtil.getFieldOffset(m00);
		} catch (NoSuchFieldException e) {
			throw new RuntimeException(e);
		}
	}

	private final Matrix4f[] mats;
	private Matrix4f top;
	private int curr;

	public Matrix4Stack(int size) {
		this.mats = new Matrix4f[size];

		for (int i = 0; i < size; i++) {
			this.mats[i] = new Matrix4f();
		}

		this.top = this.mats[0];
	}

	public void push() {
		Matrix4f oldTop = this.top;
		Matrix4f top = this.mats[++this.curr];
		copyMat(oldTop, top);

		this.top = top;
	}

	public static void copyMat(Matrix4f src, Matrix4f dst) {
		Unsafe unsafe = UnsafeUtil.UNSAFE;
		long offset = M00_OFFSET;

		unsafe.putLong(dst, offset, unsafe.getLong(src, offset));
		offset += LONG_BYTES;
		unsafe.putLong(dst, offset, unsafe.getLong(src, offset));
		offset += LONG_BYTES;
		unsafe.putLong(dst, offset, unsafe.getLong(src, offset));
		offset += LONG_BYTES;
		unsafe.putLong(dst, offset, unsafe.getLong(src, offset));
		offset += LONG_BYTES;

		unsafe.putLong(dst, offset, unsafe.getLong(src, offset));
		offset += LONG_BYTES;
		unsafe.putLong(dst, offset, unsafe.getLong(src, offset));
		offset += LONG_BYTES;
		unsafe.putLong(dst, offset, unsafe.getLong(src, offset));
		offset += LONG_BYTES;
		unsafe.putLong(dst, offset, unsafe.getLong(src, offset));
	}

	public static void copyMat(Matrix4f src, FloatBuffer dst) {
		Unsafe unsafe = UnsafeUtil.UNSAFE;
		long offset = M00_OFFSET;

		unsafe.putLong(dst, offset, unsafe.getLong(src, offset));
		offset += LONG_BYTES;
		unsafe.putLong(dst, offset, unsafe.getLong(src, offset));
		offset += LONG_BYTES;
		unsafe.putLong(dst, offset, unsafe.getLong(src, offset));
		offset += LONG_BYTES;
		unsafe.putLong(dst, offset, unsafe.getLong(src, offset));
		offset += LONG_BYTES;

		unsafe.putLong(dst, offset, unsafe.getLong(src, offset));
		offset += LONG_BYTES;
		unsafe.putLong(dst, offset, unsafe.getLong(src, offset));
		offset += LONG_BYTES;
		unsafe.putLong(dst, offset, unsafe.getLong(src, offset));
		offset += LONG_BYTES;
		unsafe.putLong(dst, offset, unsafe.getLong(src, offset));
	}

	public static void copyMat(long src, long dst) {
		Unsafe unsafe = UnsafeUtil.UNSAFE;
		long offset = 0;

		unsafe.putLong(offset + dst, unsafe.getLong(src + offset));
		offset += LONG_BYTES;
		unsafe.putLong(offset + dst, unsafe.getLong(src + offset));
		offset += LONG_BYTES;
		unsafe.putLong(offset + dst, unsafe.getLong(src + offset));
		offset += LONG_BYTES;
		unsafe.putLong(offset + dst, unsafe.getLong(src + offset));
		offset += LONG_BYTES;

		unsafe.putLong(offset + dst, unsafe.getLong(src + offset));
		offset += LONG_BYTES;
		unsafe.putLong(offset + dst, unsafe.getLong(src + offset));
		offset += LONG_BYTES;
		unsafe.putLong(offset + dst, unsafe.getLong(src + offset));
		offset += LONG_BYTES;
		unsafe.putLong(offset + dst, unsafe.getLong(src + offset));
	}

	public static void copyMat(Matrix4f src, long dst) {
		Unsafe unsafe = UnsafeUtil.UNSAFE;

		long offset = M00_OFFSET;
		// Little trick to reduce sums.
		dst -= M00_OFFSET;

		unsafe.putLong(offset + dst, unsafe.getLong(src, offset));
		offset += LONG_BYTES;
		unsafe.putLong(offset + dst, unsafe.getLong(src, offset));
		offset += LONG_BYTES;
		unsafe.putLong(offset + dst, unsafe.getLong(src, offset));
		offset += LONG_BYTES;
		unsafe.putLong(offset + dst, unsafe.getLong(src, offset));
		offset += LONG_BYTES;

		unsafe.putLong(offset + dst, unsafe.getLong(src, offset));
		offset += LONG_BYTES;
		unsafe.putLong(offset + dst, unsafe.getLong(src, offset));
		offset += LONG_BYTES;
		unsafe.putLong(offset + dst, unsafe.getLong(src, offset));
		offset += LONG_BYTES;
		unsafe.putLong(offset + dst, unsafe.getLong(src, offset));
	}

	public void pop() {
		this.top = this.mats[--this.curr];
	}

	public Matrix4f top() {
		return this.top;
	}
}
