package dev.safixo.client.render.vertex.writers;

import com.google.common.collect.ImmutableList;
import dev.safixo.client.render.pipelines.terrain.meshing.data.Quad;
import dev.safixo.client.render.vertex.VertexWriter;
import dev.safixo.client.util.memory.UnsafeUtil;
import dev.safixo.client.render.gfx.vertex.GlVertexFormat;
import dev.safixo.client.render.gfx.vertex.attribute.GlVertexAttribute;

public class CloudFormat extends GlVertexFormat {
	public CloudFormat(ImmutableList<GlVertexAttribute> vertexProperties) {
		super(vertexProperties);
	}

	@Override
	public int writeQuad(Quad quad, long ptr) {
		return 0;
	}

	@Override
	public void writeVertex(VertexWriter writer, float x, float y, float z, long ptr) {
	}

	public static void writeCloudVertex(long ptr, int x, int y, int z, int color) {
		UnsafeUtil.memPutLong(ptr, formatPosition(x, y, z) | packColor(color));
	}

	public static void writeCloudVertex(long ptr, long vertex) {
		UnsafeUtil.memPutLong(ptr, vertex);
	}

	public static void writeCloudQuad(long ptr, long vertex) {
		UnsafeUtil.memPutLong(ptr, vertex);
	}

	public static long formatPosition(long x, long y, long z) {
		return x | (y << 8) | (z << 16);
	}

	public static long packFacing(long facing) {
		return facing << 34;
	}

	public static long packCell(int cellX, int cellZ) {
		return cellX | (long) cellZ << 16;
	}

	public static long packColor(int color) {
		long r = color & 0x0000FFL;
		long g = color & 0x00FF00L;
		long b = color & 0xFF0000L;

		return r << 8 | g << 16 | b << 24;
	}

	public static long mulColor(long color, int factor) {
		return (((color * factor) >>> 8) & 0xFF00_FF00_FF00L);
 	}
}
