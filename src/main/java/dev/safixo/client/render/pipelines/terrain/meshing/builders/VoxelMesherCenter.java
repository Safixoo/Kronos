package dev.safixo.client.render.pipelines.terrain.meshing.builders;

import dev.safixo.client.render.pipelines.terrain.meshing.data.CenterFacingData;
import dev.safixo.client.render.pipelines.terrain.meshing.model.ModelColorizer;
import dev.safixo.client.render.pipelines.terrain.meshing.task.SectionTask;
import dev.safixo.client.render.pipelines.terrain.meshing.data.SectionCache;
import dev.safixo.client.render.vertex.VertexWriter;
import dev.safixo.client.render.vertex.writers.TerrainFormat;
import dev.safixo.client.util.ColorBGR8;
import dev.safixo.client.util.Direction;
import dev.safixo.client.util.data.PrimitivesFlags;
import net.minecraft.block.Block;
import net.minecraft.util.Icon;

import static dev.safixo.client.render.pipelines.terrain.meshing.data.SectionCache.makeBlockIndex;
import static dev.safixo.client.render.pipelines.terrain.meshing.model.ModelHelper.*;
import static dev.safixo.client.util.Direction.*;

public class VoxelMesherCenter extends VoxelMesher {
	public VoxelMesherCenter(ModelColorizer modelColorizer) {
		super(modelColorizer);
	}

	@Override
	public void meshVoxel(SectionTask task, Block block, int x, int y, int z, int drawSet) {
		SectionCache cache = task.cache;

		if (!PrimitivesFlags.hasDefaultCulling(block.blockID)) {
			drawSet |= block.shouldSideBeRendered(cache, x, y - 1, z, 0) ? 1 << DOWN : 0;
			drawSet |= block.shouldSideBeRendered(cache, x, y + 1, z, 1) ? 1 << UP : 0;
			drawSet |= block.shouldSideBeRendered(cache, x, y, z - 1, 2) ? 1 << NORTH : 0;

			drawSet |= block.shouldSideBeRendered(cache, x, y, z + 1, 3) ? 1 << SOUTH : 0;
			drawSet |= block.shouldSideBeRendered(cache, x - 1, y, z, 4) ? 1 << WEST : 0;
			drawSet |= block.shouldSideBeRendered(cache, x + 1, y, z, 5) ? 1 << EAST : 0;
		}

		int blockIndex = makeBlockIndex(x & 15, y & 15, z & 15);
		int modelColor = ColorBGR8.rgbToBgr(this.modelColorizer.getColor(cache, x, y, z, block));

		long vertPos = getRegionEncodedPosition(x, y, z);

		for (int dir = 0; dir < Direction.COUNT; dir++) {
			if ((drawSet & (1 << dir)) == 0) {
				continue;
			}

			Icon tex = this.getIconSafe(block.getBlockTexture(cache, x, y, z, dir));

			// replace by the getIconName equals in RenderBlocks.
			boolean sideGrass = tex == this.sideGrassNonOverlay && this.fancy;

			int blockColor = SHADE_FULL_COLOR[dir];
			int overlayColor = blockColor;

			if (modelColor != 0xFFFFFF) {
				overlayColor = ColorBGR8.mulColor(modelColor, SHADE_FULL_FACTOR[dir]);

				if (block != Block.grass || dir == UP) {
					blockColor = overlayColor;
				}
			}

			this.setupUvs(tex);

			CenterFacingData render = FACE_RENDER[dir];
			VertexWriter writer = task.getSolidWriter(dir);

			writer.ensureCapacity(TerrainFormat.STRIDE * 8);

			if (this.ambient) {
				this.renderFace(writer, render, cache, vertPos, blockIndex, blockColor, overlayColor, sideGrass);
			} else {
				this.renderFaceNoSmooth(writer, render, cache, vertPos, blockIndex, blockColor, overlayColor, sideGrass);
			}
		}
	}

	public void renderFace(VertexWriter writer, CenterFacingData face, SectionCache cache, long vertPos, int blockIndex, int blockColor, int overlayColor, boolean sideGrass) {
		int p1 = face.aoCorner0Packed;
		int p2 = face.aoCorner1Packed;

		blockIndex += face.dirPacked;

		int posZ = getBlockCachedLocal(cache, blockIndex + p2);
		int negZ = getBlockCachedLocal(cache, blockIndex - p2);
		int posX = getBlockCachedLocal(cache, blockIndex + p1);
		int negX = getBlockCachedLocal(cache, blockIndex - p1);

		int p12 = p1 + p2;
		int pd12 = p1 - p2;

		int cornerPP = isOpaque(posZ & posX) ? SOLID_SIGNAL : getBlockCachedLocal(cache, blockIndex + p12);
		int cornerPN = isOpaque(negZ & posX) ? SOLID_SIGNAL : getBlockCachedLocal(cache, blockIndex + pd12);
		int cornerNP = isOpaque(posZ & negX) ? SOLID_SIGNAL : getBlockCachedLocal(cache, blockIndex - pd12);
		int cornerNN = isOpaque(negZ & negX) ? SOLID_SIGNAL : getBlockCachedLocal(cache, blockIndex - p12);

		int ao0 = ao(posZ, posX, cornerPP);
		int ao1 = ao(negZ, posX, cornerPN);
		int ao2 = ao(negZ, negX, cornerNN);
		int ao3 = ao(posZ, negX, cornerNP);

		int color0 = ColorBGR8.mulColor(blockColor, ao0);
		int color1 = ColorBGR8.mulColor(blockColor, ao1);
		int color2 = ColorBGR8.mulColor(blockColor, ao2);
		int color3 = ColorBGR8.mulColor(blockColor, ao3);

		int lightMap = cache.getLightmapCenter(blockIndex) | LIGHTMAP_SIGNAL;
		posZ = Math.max(posZ, lightMap);
		negZ = Math.max(negZ, lightMap);

		int light0 = max(cornerPP, posX, posZ); // 0 vertex
		int light1 = max(cornerPN, posX, negZ); // 1 vertex
		int light2 = max(cornerNN, negX, negZ); // 2 vertex
		int light3 = max(cornerNP, negX, posZ); // 3 vertex

		long ptr = writer.getPtr() + writer.getOffset();
		boolean flip = ao0 > ao3 || ao2 > ao1 || light0 + light2 < light3 + light1;

		if (flip) {
			ptr = addVertex(ptr, vertPos + face.v3, this.texUvs, face.uv3, color3, light3);
			ptr = addVertex(ptr, vertPos + face.v0, this.texUvs, face.uv0, color0, light0);
			ptr = addVertex(ptr, vertPos + face.v1, this.texUvs, face.uv1, color1, light1);
			ptr = addVertex(ptr, vertPos + face.v2, this.texUvs, face.uv2, color2, light2);
		} else {
			ptr = addVertex(ptr, vertPos + face.v0, this.texUvs, face.uv0, color0, light0);
			ptr = addVertex(ptr, vertPos + face.v1, this.texUvs, face.uv1, color1, light1);
			ptr = addVertex(ptr, vertPos + face.v2, this.texUvs, face.uv2, color2, light2);
			ptr = addVertex(ptr, vertPos + face.v3, this.texUvs, face.uv3, color3, light3);
		}

		writer.offset += TerrainFormat.STRIDE * 4;
		writer.vertices += 4;

		if (sideGrass) {
			color0 = ColorBGR8.mulColor(overlayColor, ao0);
			color1 = ColorBGR8.mulColor(overlayColor, ao1);
			color2 = ColorBGR8.mulColor(overlayColor, ao2);
			color3 = ColorBGR8.mulColor(overlayColor, ao3);

			if (flip) {
				ptr = addVertex(ptr, vertPos + face.v3, this.overlayUvs, face.uv3, color3, light3);
				ptr = addVertex(ptr, vertPos + face.v0, this.overlayUvs, face.uv0, color0, light0);
				ptr = addVertex(ptr, vertPos + face.v1, this.overlayUvs, face.uv1, color1, light1);
				ptr = addVertex(ptr, vertPos + face.v2, this.overlayUvs, face.uv2, color2, light2);
			} else {
				ptr = addVertex(ptr, vertPos + face.v0, this.overlayUvs, face.uv0, color0, light0);
				ptr = addVertex(ptr, vertPos + face.v1, this.overlayUvs, face.uv1, color1, light1);
				ptr = addVertex(ptr, vertPos + face.v2, this.overlayUvs, face.uv2, color2, light2);
				ptr = addVertex(ptr, vertPos + face.v3, this.overlayUvs, face.uv3, color3, light3);
			}
			writer.offset += TerrainFormat.STRIDE * 4;
			writer.vertices += 4;
		}
	}

	protected void renderFaceNoSmooth(VertexWriter writer, CenterFacingData face, SectionCache cache, long vertPos, int blockIndex, int blockColor, int overlayColor, boolean sideGrass) {
		int lightMap = cache.getLightmapCenter(blockIndex + face.dirPacked);
		long ptr = writer.getPtr() + writer.getOffset();

		ptr = addVertex(ptr, vertPos + face.v0, this.texUvs, face.uv0, blockColor, lightMap);
		ptr = addVertex(ptr, vertPos + face.v1, this.texUvs, face.uv1, blockColor, lightMap);
		ptr = addVertex(ptr, vertPos + face.v2, this.texUvs, face.uv2, blockColor, lightMap);
		ptr = addVertex(ptr, vertPos + face.v3, this.texUvs, face.uv3, blockColor, lightMap);

		writer.vertices += 4;
		writer.offset += TerrainFormat.STRIDE * 4;

		if (sideGrass) {
			ptr = addVertex(ptr, vertPos + face.v0, this.overlayUvs, face.uv0, overlayColor, lightMap);
			ptr = addVertex(ptr, vertPos + face.v1, this.overlayUvs, face.uv1, overlayColor, lightMap);
			ptr = addVertex(ptr, vertPos + face.v2, this.overlayUvs, face.uv2, overlayColor, lightMap);
			ptr = addVertex(ptr, vertPos + face.v3, this.overlayUvs, face.uv3, overlayColor, lightMap);

			writer.offset += TerrainFormat.STRIDE * 4;
			writer.vertices += 4;
		}
	}

	public static final CenterFacingData NEG_Y = new CenterFacingData();
	public static final CenterFacingData POS_Y = new CenterFacingData();

	public static final CenterFacingData NEG_X = new CenterFacingData();
	public static final CenterFacingData POS_X = new CenterFacingData();

	public static final CenterFacingData NEG_Z = new CenterFacingData();
	public static final CenterFacingData POS_Z = new CenterFacingData();

	public static final CenterFacingData[] FACE_RENDER = new CenterFacingData[]{
		NEG_Y,
		POS_Y,

		NEG_Z,
		POS_Z,

		NEG_X,
		POS_X
	};

	public static final int YN = Direction.DOWN;
	public static final int YP = Direction.UP;

	public static final int XN = Direction.WEST;
	public static final int XP = Direction.EAST;

	public static final int ZN = Direction.NORTH;
	public static final int ZP = Direction.SOUTH;

	// minU - 0, minV - 1, maxU - 2, maxV - 3.
	static {
		NEG_Y.setQuadVerts(0, createVec3i(0, 0, 1));
		NEG_Y.setQuadVerts(1, createVec3i(0, 0, 0));
		NEG_Y.setQuadVerts(2, createVec3i(1, 0, 0));
		NEG_Y.setQuadVerts(3, createVec3i(1, 0, 1));
		NEG_Y.setTexInd(1, 0, 3, 2);

		POS_Y.setQuadVerts(0, createVec3i(1, 1, 1));
		POS_Y.setQuadVerts(1, createVec3i(1, 1, 0));
		POS_Y.setQuadVerts(2, createVec3i(0, 1, 0));
		POS_Y.setQuadVerts(3, createVec3i(0, 1, 1));
		POS_Y.setTexInd(2, 3, 0, 1);

		POS_X.setQuadVerts(0, createVec3i(1, 0, 1));
		POS_X.setQuadVerts(1, createVec3i(1, 0, 0));
		POS_X.setQuadVerts(2, createVec3i(1, 1, 0));
		POS_X.setQuadVerts(3, createVec3i(1, 1, 1));
		POS_X.setTexInd(1, 2, 3, 0);

		NEG_X.setQuadVerts(0, createVec3i(0, 1, 1));
		NEG_X.setQuadVerts(1, createVec3i(0, 1, 0));
		NEG_X.setQuadVerts(2, createVec3i(0, 0, 0));
		NEG_X.setQuadVerts(3, createVec3i(0, 0, 1));
		NEG_X.setTexInd(3, 0, 1, 2);

		POS_Z.setQuadVerts(0, createVec3i(0, 1, 1));
		POS_Z.setQuadVerts(1, createVec3i(0, 0, 1));
		POS_Z.setQuadVerts(2, createVec3i(1, 0, 1));
		POS_Z.setQuadVerts(3, createVec3i(1, 1, 1));
		POS_Z.setTexInd(0, 1, 2, 3);

		NEG_Z.setQuadVerts(0, createVec3i(0, 1, 0));
		NEG_Z.setQuadVerts(1, createVec3i(1, 1, 0));
		NEG_Z.setQuadVerts(2, createVec3i(1, 0, 0));
		NEG_Z.setQuadVerts(3, createVec3i(0, 0, 0));
		NEG_Z.setTexInd(3, 0, 1, 2);

		NEG_X.processCornersDir(YP, ZP, WEST);
		POS_X.processCornersDir(YN, ZP, EAST);

		NEG_Z.processCornersDir(YP, XN, NORTH);
		POS_Z.processCornersDir(XN, YP, SOUTH);

		NEG_Y.processCornersDir(XN, ZP, DOWN);
		POS_Y.processCornersDir(XP, ZP, UP);
	}
}
