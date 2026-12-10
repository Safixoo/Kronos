package dev.safixo.client.render.pipelines.terrain.meshing.model.light.smooth;

import dev.safixo.client.render.pipelines.terrain.meshing.builders.VoxelMesher;
import dev.safixo.client.render.pipelines.terrain.meshing.data.Quad;
import dev.safixo.client.render.pipelines.terrain.meshing.model.light.LightPipeline;
import dev.safixo.client.render.pipelines.terrain.meshing.model.light.data.LightDataAccess;
import dev.safixo.client.render.pipelines.terrain.meshing.model.light.data.QuadLightData;
import dev.safixo.client.util.Direction;
import dev.safixo.client.util.MathExt;
import dev.safixo.client.util.MeshDirection;
import dev.safixo.client.util.data.PrimitivesFlags;
import net.minecraft.block.Block;
import org.joml.Vector3f;
import org.joml.Vector3i;

import java.util.Arrays;

/**
 * A light pipeline which produces smooth interpolated lighting and ambient occlusion for model quads. This
 * implementation makes a number of improvements over vanilla's own "smooth lighting" option. In no particular order:
 * <p>
 * - Corner blocks are now selected from the correct set of neighbors above block faces (fixes MC-148689 and MC-12558)
 * - Shading issues caused by anisotropy are fixed by re-orientating quads to a consistent ordering (fixes MC-138211)
 * - Inset block faces are correctly shaded by their neighbors, fixing a number of problems with non-full blocks such as
 *   grass paths (fixes MC-11783 and MC-108621)
 * - Blocks next to emissive blocks are too bright (MC-260989)
 * - Synchronization issues between the main render thread's light engine and chunk build worker threads are corrected
 *   by copying light data alongside block states, fixing a number of inconsistencies in baked chunks (no open issue)
 * <p>
 * This implementation also includes a significant number of optimizations:
 * <p>
 * - Computed light data for a given block face is cached and re-used again when multiple quads exist for a given
 *   facing, making complex block models less expensive to render
 * - The light data cache encodes as much information as possible into integer words to improve cache locality and
 *   to eliminate the multiple array lookups that would otherwise be needed, significantly speeding up this section
 * - Block faces aligned to the block grid use a fast-path for mapping corner light values to vertices without expensive
 *   interpolation or blending, speeding up most block renders
 * - Some critical code paths have been re-written to hit the JVM's happy path, allowing it to perform auto-vectorization
 *   of the blend functions
 * - Information about a given model quad is cached to enable the light pipeline to make certain assumptions and skip
 *   unnecessary computation
 */
public class SmoothLightPipeline implements LightPipeline {
    /**
     * The cache which light data will be accessed from.
     */
    private final LightDataAccess lightCache;

    /**
     * The cached face data for each side of a block, both inset and outset.
     */
    private final AoFacesData facesData = new AoFacesData();

    /**
     * The position at which the cached face data was taken at.
     */
    private long cachedPos = Long.MIN_VALUE;

    /**
     * A temporary array for storing the intermediary results of weight data for non-aligned face blending.
     */
    private final float[] weights = new float[4];

    public SmoothLightPipeline(LightDataAccess cache) {
        this.lightCache = cache;
    }

    @Override
    public void calculate(Block block, Quad quad, Vector3i pos, QuadLightData out, int side, boolean shade) {
		this.updateCachedData(MathExt.asLong(pos.x, pos.y, pos.z));

		this.lightCache.setCurrentBlock(block);

		boolean fullBlock = PrimitivesFlags.isFullBlock(block.blockID);
		AoNeighborInfo neighborInfo = AoNeighborInfo.get(side);

        if (side != MeshDirection.GENERIC && (fullBlock || this.isAligned(neighborInfo, quad, pos))) {
			if (fullBlock) {
				this.applyAlignedFullFace(pos, side, out);
			} else {
				this.applyAlignedPartialFace(neighborInfo, quad, pos, side, out);
			}
        } else if (side != MeshDirection.GENERIC) {
            this.applyParallelFace(neighborInfo, quad, pos, side, out);
        } else {
			// usually newer Minecraft versions use this for light faces I think (??)
			int lightFace = MeshDirection.YP;
            this.applyNonParallelFace(neighborInfo, quad, pos, lightFace, out);
        }

		this.applyBlockLight(block, out);
		this.applySidedBrightness(out, side, shade);
    }

	private void applyBlockLight(Block block, QuadLightData out) {
		int blockLight = Block.lightValue[block.blockID] << 4;

		if (blockLight != 0) {
			for (int i = 0; i < 4; i++) {
				int lm = out.lm[i];
				out.lm[i] = lm & 0x00F0_0000 | Math.max(blockLight, lm & 0xF0);
				out.br[i] = 1.0f;
			}
		}
	}

	private boolean isAligned(AoNeighborInfo neighborInfo, Quad quad, Vector3i pos) {
		return equals(0.0F, neighborInfo.getDepth(quad, pos, 0)) && equals(0.0F, neighborInfo.getDepth(quad, pos, 2));
	}

    /**
     * Quickly calculates the light data for a full grid-aligned quad. This represents the most common case (outward
     * facing quads on a full-block model) and avoids interpolation between neighbors as each corner will only ever
     * have two contributing sides.
     * Flags: IS_ALIGNED, !IS_PARTIAL
     */
    private void applyAlignedFullFace(Vector3i pos, int dir, QuadLightData out) {
        int faceData = this.getCachedFaceData(pos, dir, true);

		out.lm[0] = this.facesData.lm[faceData + 0];
		out.lm[1] = this.facesData.lm[faceData + 1];
		out.lm[2] = this.facesData.lm[faceData + 2];
		out.lm[3] = this.facesData.lm[faceData + 3];

		out.br[0] = this.facesData.ao[faceData + 0];
		out.br[1] = this.facesData.ao[faceData + 1];
		out.br[2] = this.facesData.ao[faceData + 2];
		out.br[3] = this.facesData.ao[faceData + 3];
    }

    /**
     * Calculates the light data for a grid-aligned quad that does not cover the entire block volume's face.
     * Flags: IS_ALIGNED, IS_PARTIAL
     */
    private void applyAlignedPartialFace(AoNeighborInfo neighborInfo, Quad quad, Vector3i pos, int dir, QuadLightData out) {
        for (int i = 0; i < 4; i++) {
            // Clamp the vertex positions to the block's boundaries to prevent weird errors in lighting
            float cx = clamp(getBlockRelX(quad, pos, i));
            float cy = clamp(getBlockRelY(quad, pos, i));
            float cz = clamp(getBlockRelZ(quad, pos, i));

            float[] weights = this.weights;
            neighborInfo.calculateCornerWeights(cx, cy, cz, weights);
            this.applyAlignedPartialFaceVertex(pos, dir, weights, i, out, true);
        }
    }

    /**
     * This method is the same as {@link #applyNonParallelFace(AoNeighborInfo, Quad, Vector3i, int, QuadLightData,
	 * boolean)} but with the check for a depth of approximately 0 removed. If the quad is parallel but not
     * aligned, all of its vertices will have the same depth and this depth must be approximately greater than 0,
     * meaning the check for 0 will always return false.
     * Flags: !IS_ALIGNED, IS_PARALLEL
     */
    private void applyParallelFace(AoNeighborInfo neighborInfo, Quad quad, Vector3i pos, int dir, QuadLightData out) {
        for (int i = 0; i < 4; i++) {
            // Clamp the vertex positions to the block's boundaries to prevent weird errors in lighting
			float cx = clamp(getBlockRelX(quad, pos, i));
			float cy = clamp(getBlockRelY(quad, pos, i));
			float cz = clamp(getBlockRelZ(quad, pos, i));

            float[] weights = this.weights;
            neighborInfo.calculateCornerWeights(cx, cy, cz, weights);

            float depth = neighborInfo.getDepth(cx, cy, cz);

            // If the quad is approximately grid-aligned (not inset) to the other side of the block, avoid unnecessary
            // computation by treating it is as aligned
            if (equals(depth, 1.0F)) {
                this.applyAlignedPartialFaceVertex(pos, dir, weights, i, out, false);
            } else {
                // Blend the occlusion factor between the blocks directly beside this face and the blocks above it
                // based on how inset the face is. This fixes a few issues with blocks such as farmland and paths.
                this.applyInsetPartialFaceVertex(pos, dir, depth, 1.0f - depth, weights, i, out);
            }
        }
    }

    /**
     * Flags: !IS_ALIGNED, !IS_PARALLEL
     */
    private void applyNonParallelFace(AoNeighborInfo neighborInfo, Quad quad, Vector3i pos, int dir, QuadLightData out) {
        for (int i = 0; i < 4; i++) {
            // Clamp the vertex positions to the block's boundaries to prevent weird errors in lighting
			float cx = clamp(getBlockRelX(quad, pos, i));
			float cy = clamp(getBlockRelY(quad, pos, i));
			float cz = clamp(getBlockRelZ(quad, pos, i));

            float[] weights = this.weights;
            neighborInfo.calculateCornerWeights(cx, cy, cz, weights);

            float depth = neighborInfo.getDepth(cx, cy, cz);

            // If the quad is approximately grid-aligned (not inset), avoid unnecessary computation by treating it is as aligned
            if (equals(depth, 0.0F)) {
                this.applyAlignedPartialFaceVertex(pos, dir, weights, i, out, true);
            } else if (equals(depth, 1.0F)) {
                this.applyAlignedPartialFaceVertex(pos, dir, weights, i, out, false);
            } else {
                // Blend the occlusion factor between the blocks directly beside this face and the blocks above it
                // based on how inset the face is. This fixes a few issues with blocks such as farmland and paths.
                this.applyInsetPartialFaceVertex(pos, dir, depth, 1.0f - depth, weights, i, out);
            }
        }
    }

    private void applyAlignedPartialFaceVertex(Vector3i pos, int dir, float[] w, int i, QuadLightData out, boolean offset) {
        int faceIndex = this.getCachedFaceData(pos, dir, offset);

		float ao = this.facesData.getBlendedShade(w, faceIndex);
		float sl = this.facesData.getBlendedSkyLight(w, faceIndex);
		float bl = this.facesData.getBlendedBlockLight(w, faceIndex);

        out.br[i] = ao;
        out.lm[i] = getLightMapCoord(sl, bl);
    }

    private void applyInsetPartialFaceVertex(Vector3i pos, int dir, float n1d, float n2d, float[] w, int i, QuadLightData out) {
        int n1 = this.getCachedFaceData(pos, dir, false);
		int n2 = this.getCachedFaceData(pos, dir, true);

        // Blend between the direct neighbors and above based on the passed weights
        float ao = (this.facesData.getBlendedShade(w, n1) * n1d) + (this.facesData.getBlendedShade(w, n2) * n2d);
		float sl = (this.facesData.getBlendedSkyLight(w, n1) * n1d) + (this.facesData.getBlendedSkyLight(w, n2) * n2d);
		float bl = (this.facesData.getBlendedBlockLight(w, n1) * n1d) + (this.facesData.getBlendedBlockLight(w, n2) * n2d);

        out.br[i] = ao;
        out.lm[i] = getLightMapCoord(sl, bl);
    }

    /** used exclusively in irregular face to avoid new heap allocations each call. */
    private final Vector3f vertexNormal = new Vector3f();
    private final AoFacesData tmpFace = new AoFacesData();

    private int gatherInsetFace(Quad quad, Vector3i blockPos, int vertexIndex, int lightFace, boolean shade) {
		float cx = getBlockRelX(quad, blockPos, vertexIndex);
		float cy = getBlockRelY(quad, blockPos, vertexIndex);
		float cz = getBlockRelZ(quad, blockPos, vertexIndex);

        final float w1 = AoNeighborInfo.get(lightFace).getDepth(cx, cy, cz);

        if (equals(w1, 0)) {
            return this.getCachedFaceData(blockPos, lightFace, true);
        } else if (equals(w1, 1)) {
            return this.getCachedFaceData(blockPos, lightFace, false);
        } else {
			final float w0 = 1 - w1;
			return AoFacesData.weightedMean(this.tmpFace, this.facesData, this.getCachedFaceData(blockPos, lightFace, true), w0, this.getCachedFaceData(blockPos, lightFace, false), w1, 0);
		}
    }

    private void applySidedBrightness(QuadLightData out, int face, boolean shade) {
		if (!shade || face == MeshDirection.GENERIC) {
			return;
		}

        float brightness = VoxelMesher.SIDE_LIGHT_MULTIPLIER[face];
        float[] ao = out.br;

		ao[0] *= brightness;
		ao[1] *= brightness;
		ao[2] *= brightness;
		ao[3] *= brightness;
    }

    /**
     * Returns the cached data for a given facing or calculates it if it hasn't been cached.
     */
	private int getCachedFaceData(Vector3i pos, int face, boolean offset) {
		int index = offset ? face : face + 6;

		if (!this.facesData.hasLightData(index)) {
			this.facesData.initLightData(this.lightCache, pos, face, offset, index);
		}

		return index;
	}

    private void updateCachedData(long key) {
        if (this.cachedPos != key) {
            this.facesData.reset();
        }
    }

    /**
     * Clamps the given float to the range [0.0, 1.0].
     */
    private static float clamp(float v) {
        if (v < 0.0f) {
            return 0.0f;
        } else if (v > 1.0f) {
            return 1.0f;
        }

        return v;
    }

	/**
	 * Returns the X vertex pos relative to the block.
	 */
	private static float getBlockRelX(Quad quad, Vector3i block, int index) {
		return quad.getBlockRelX(block.x, index);
	}

	/**
	 * Returns the Y vertex pos relative to the block.
	 */
	private static float getBlockRelY(Quad quad, Vector3i block, int index) {
		return quad.getBlockRelY(block.y, index);
	}

	/**
	 * Returns the Z vertex pos relative to the block.
	 */
	private static float getBlockRelZ(Quad quad, Vector3i block, int index) {
		return quad.getBlockRelZ(block.z, index);
	}

    /**
     * Returns a texture coordinate on the light map texture for the given block and sky light values.
     */
    private static int getLightMapCoord(float sl, float bl) {
        return (((int) sl & 0xFF) << 16) | ((int) bl & 0xFF);
    }

	private static int getLightMapCoord(double lm) {
		return (int) lm & 0x00FF_00FF;
	}

	private static boolean equals(float a, float b) {
		return Math.abs(a - b) < (1.0f / 256.0f);
	}
}
