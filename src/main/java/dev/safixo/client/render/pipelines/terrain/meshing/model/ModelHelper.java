package dev.safixo.client.render.pipelines.terrain.meshing.model;

import dev.safixo.client.render.pipelines.terrain.meshing.data.SectionCache;
import dev.safixo.client.util.data.PrimitivesFlags;

import static dev.safixo.client.render.pipelines.terrain.meshing.data.SectionCache.makeBlockIndex;
import static dev.safixo.client.render.pipelines.terrain.meshing.data.SectionCache.sectionIndex;

public class ModelHelper {
	private static final double SOLID_FACTOR = 0.2;

	private static final int EMPTY_BLOCK_VALUE = 255;
	private static final int SOLID_BLOCK_VALUE = (int) (EMPTY_BLOCK_VALUE - (SOLID_FACTOR * EMPTY_BLOCK_VALUE));

	private static final int FREE_SPACE_SHIFT = 8;
	private static final int AO_FACTOR_CONSTANT = (-1 << (8 + 2 + FREE_SPACE_SHIFT)) | EMPTY_BLOCK_VALUE << (2 + FREE_SPACE_SHIFT);

	public static final int SOLID_SIGNAL = SOLID_BLOCK_VALUE << FREE_SPACE_SHIFT;
	public static final int LIGHTMAP_SIGNAL = 1 << 28;

	public static int getBlockCachedLocal(SectionCache cache, int x, int y, int z) {
		int blockIndex = makeBlockIndex(x & 15, y & 15, z & 15);
		int sectionIndex = sectionIndex(x >> 4, y >> 4, z >> 4);

		boolean solidBlock = PrimitivesFlags.isLightSolid(cache.getBlockId(sectionIndex, blockIndex));

		if (solidBlock) {
			return SOLID_SIGNAL;
		}

		return cache.getLightmap(sectionIndex, blockIndex) | LIGHTMAP_SIGNAL;
	}

	public static int getBlockCachedLocal(SectionCache cache, int blockIndex) {
		boolean solidBlock = PrimitivesFlags.isLightSolid(cache.getBlockIdCenter(blockIndex));

		if (solidBlock) {
			return SOLID_SIGNAL;
		}

		return cache.getLightmapCenter(blockIndex) | LIGHTMAP_SIGNAL;
	}

	public static int opaque(int blockCache) {
		return blockCache & SOLID_SIGNAL;
	}

	public static boolean isOpaque(int blockCache) {
		return blockCache == SOLID_SIGNAL;
	}

	public static int ao(int side1, int side2, int corner) {
		int sum = (side1 + side2 + corner);
		return ((AO_FACTOR_CONSTANT - sum) >> (2 + FREE_SPACE_SHIFT)) & 0xFF;
	}

	public static int max(int a, int c, int d) {
		return Math.max(a, Math.max(c, d));
	}

	public static int max(int a, int b, int c, int d) {
		return Math.max(Math.max(a, b), Math.max(c, d));
	}
}
