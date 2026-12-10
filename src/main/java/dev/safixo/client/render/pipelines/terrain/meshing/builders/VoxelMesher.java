package dev.safixo.client.render.pipelines.terrain.meshing.builders;

import dev.safixo.client.render.pipelines.terrain.meshing.task.SectionTask;
import dev.safixo.client.render.pipelines.terrain.meshing.data.FacingData;
import dev.safixo.client.render.pipelines.terrain.meshing.data.SectionCache;
import dev.safixo.client.render.pipelines.terrain.meshing.model.ModelColorizer;
import dev.safixo.client.render.pipelines.terrain.region.RegionConstants;
import net.minecraft.block.Block;
import net.minecraft.block.BlockGrass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.util.Icon;
import dev.safixo.client.util.data.PrimitivesFlags;
import dev.safixo.client.util.ColorBGR8;
import dev.safixo.client.util.Direction;
import dev.safixo.client.render.vertex.VertexWriter;
import dev.safixo.client.render.vertex.writers.TerrainFormat;
import org.joml.Vector3i;

import static dev.safixo.client.render.pipelines.terrain.meshing.data.SectionCache.makeBlockIndex;
import static dev.safixo.client.render.pipelines.terrain.meshing.data.SectionCache.sectionIndex;
import static dev.safixo.client.render.pipelines.terrain.meshing.model.ModelHelper.*;
import static dev.safixo.client.util.Direction.*;

public class VoxelMesher {
	public static final float[] SIDE_LIGHT_MULTIPLIER = new float[] { 0.5F, 1.0F, 0.8F, 0.8F, 0.6F, 0.6F };
	public static final int[] SHADE_FULL_COLOR = new int[Direction.COUNT];
	public static final int[] SHADE_FULL_FACTOR = new int[Direction.COUNT];

	protected final ModelColorizer modelColorizer;
	protected final int[] overlayUvs = new int[4];
	protected final int[] texUvs = new int[4];
	protected final int[] colors = new int[4];

	protected boolean ambient;
	protected boolean fancy;

	protected Icon sideGrassNonOverlay;
	protected Icon bottomGrass;
	protected Icon missing;

	public VoxelMesher(ModelColorizer modelColorizer) {
		this.modelColorizer = modelColorizer;
		this.reloadGameState();
	}

	protected void setupUvs(Icon tex) {
		int minU = TerrainFormat.deNormalizeTexCoordinate(tex.getMinU());
		int minV = TerrainFormat.deNormalizeTexCoordinate(tex.getMinV());
		int maxU = TerrainFormat.deNormalizeTexCoordinate(tex.getMaxU());
		int maxV = TerrainFormat.deNormalizeTexCoordinate(tex.getMaxV());

		this.texUvs[0] = TerrainFormat.joinUv(minU, minV);
		this.texUvs[1] = TerrainFormat.joinUv(minU, maxV);
		this.texUvs[2] = TerrainFormat.joinUv(maxU, maxV);
		this.texUvs[3] = TerrainFormat.joinUv(maxU, minV);
	}

	public void reloadGameState() {
		Minecraft mc = Minecraft.getMinecraft();

		this.missing = ((TextureMap) mc.getTextureManager().getTexture(TextureMap.locationBlocksTexture)).getAtlasSprite("missingno");
		this.ambient = mc.gameSettings.ambientOcclusion > 0;
		this.fancy = mc.gameSettings.fancyGraphics;

		this.sideGrassNonOverlay = Block.grass.blockIcon;
		this.bottomGrass = Block.dirt.blockIcon;
		Icon sideOverlay = BlockGrass.getIconSideOverlay();

		int minU = TerrainFormat.deNormalizeTexCoordinate(sideOverlay.getMinU());
		int minV = TerrainFormat.deNormalizeTexCoordinate(sideOverlay.getMinV());
		int maxU = TerrainFormat.deNormalizeTexCoordinate(sideOverlay.getMaxU());
		int maxV = TerrainFormat.deNormalizeTexCoordinate(sideOverlay.getMaxV());

		this.overlayUvs[0] = TerrainFormat.joinUv(minU, minV);
		this.overlayUvs[1] = TerrainFormat.joinUv(minU, maxV);
		this.overlayUvs[2] = TerrainFormat.joinUv(maxU, maxV);
		this.overlayUvs[3] = TerrainFormat.joinUv(maxU, minV);
	}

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

			FacingData render = FACE_RENDER[dir];
			VertexWriter writer = task.getSolidWriter(dir);

			writer.ensureCapacity(TerrainFormat.STRIDE * 8);

			if (this.ambient) {
				this.renderFace(writer, render, cache, vertPos, x, y, z, blockColor, overlayColor, sideGrass);
			} else {
				this.renderFaceNoSmooth(writer, render, cache, vertPos, x, y, z, blockColor, overlayColor, sideGrass);
			}
		}
	}

	static long getRegionEncodedPosition(int x, int y, int z) {
		x &= RegionConstants.BLOCK_BITS_X;
		y &= RegionConstants.BLOCK_BITS_Y;
		z &= RegionConstants.BLOCK_BITS_Z;

		return TerrainFormat.transformPosition(x, y, z);
	}

	protected Icon getIconSafe(Icon texture) {
		return texture == null ? this.missing : texture;
	}

	public void renderFace(VertexWriter writer, FacingData face, SectionCache cache, long vertPos, int x, int y, int z, int blockColor, int overlayColor, boolean sideGrass) {
		x += face.dirX - cache.blockX;
		y += face.dirY - cache.blockY;
		z += face.dirZ - cache.blockZ;

		int posZ = getBlockCachedLocal(cache, x + face.aoX1, y + face.aoY1, z + face.aoZ1);
		int negZ = getBlockCachedLocal(cache, x - face.aoX1, y - face.aoY1, z - face.aoZ1);
		int posX = getBlockCachedLocal(cache, x + face.aoX0, y + face.aoY0, z + face.aoZ0);
		int negX = getBlockCachedLocal(cache, x - face.aoX0, y - face.aoY0, z - face.aoZ0);

		int p12X = face.aoX0 + face.aoX1;
		int p12Y = face.aoY0 + face.aoY1;
		int p12Z = face.aoZ0 + face.aoZ1;

		int cornerPP = isOpaque(posZ & posX) ? SOLID_SIGNAL : getBlockCachedLocal(cache, x + p12X, y + p12Y, z + p12Z);
		int cornerNN = isOpaque(negZ & negX) ? SOLID_SIGNAL : getBlockCachedLocal(cache, x - p12X, y - p12Y, z - p12Z);

		int pd12X = face.aoX0 - face.aoX1;
		int pd12Y = face.aoY0 - face.aoY1;
		int pd12Z = face.aoZ0 - face.aoZ1;

		int cornerPN = isOpaque(negZ & posX) ? SOLID_SIGNAL : getBlockCachedLocal(cache, x + pd12X, y + pd12Y, z + pd12Z);
		int cornerNP = isOpaque(posZ & negX) ? SOLID_SIGNAL : getBlockCachedLocal(cache, x - pd12X, y - pd12Y, z - pd12Z);

		int ao0 = ao(posZ, posX, cornerPP);
		int ao1 = ao(negZ, posX, cornerPN);
		int ao2 = ao(negZ, negX, cornerNN);
		int ao3 = ao(posZ, negX, cornerNP);

		int color0 = ColorBGR8.mulColor(blockColor, ao0);
		int color1 = ColorBGR8.mulColor(blockColor, ao1);
		int color2 = ColorBGR8.mulColor(blockColor, ao2);
		int color3 = ColorBGR8.mulColor(blockColor, ao3);

		int lightMap = cache.getLightmap(sectionIndex(x >> 4, y >> 4, z >> 4), makeBlockIndex(x & 15, y & 15, z & 15)) | LIGHTMAP_SIGNAL;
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

	public void renderFaceNoSmooth(VertexWriter writer, FacingData face, SectionCache cache, long vertPos, int x, int y, int z, int blockColor, int overlayColor, boolean sideGrass) {
		int lightMap = cache.getLightmap(x + face.dirX, y + face.dirY, z + face.dirZ);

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

	public long addVertex(long ptr, long pos, int[] texUvs, int uvData, int color, int lightMap) {
		TerrainFormat.writeTerrainVertex(ptr, pos, texUvs[uvData], color, lightMap);
		return ptr + TerrainFormat.STRIDE;
	}

	protected static Vector3i createVec3i(int x, int y, int z) {
		return new Vector3i(x, y, z);
	}

	public static final FacingData NEG_Y = new FacingData();
	public static final FacingData POS_Y = new FacingData();

	public static final FacingData NEG_X = new FacingData();
	public static final FacingData POS_X = new FacingData();

	public static final FacingData NEG_Z = new FacingData();
	public static final FacingData POS_Z = new FacingData();

	public static final FacingData[] FACE_RENDER = new FacingData[]{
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

		for (int i = 0; i < Direction.COUNT; i++) {
			SHADE_FULL_COLOR[i] = ColorBGR8.mulColor(0xFF_FF_FF, SIDE_LIGHT_MULTIPLIER[i]);
			SHADE_FULL_FACTOR[i] = ColorBGR8.normToFactor(SIDE_LIGHT_MULTIPLIER[i]);
		}
	}
}
