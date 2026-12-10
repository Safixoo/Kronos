package dev.safixo.client.util.data;

import dev.safixo.client.render.pipelines.terrain.meshing.model.ModelColorizer;
import dev.safixo.client.render.pipelines.terrain.region.RegionConstants;
import dev.safixo.client.util.MathExt;
import dev.safixo.core.hooks.AsyncBlockHook;
import net.minecraft.block.*;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.world.ColorizerFoliage;
import net.minecraft.world.ColorizerGrass;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.biome.BiomeGenSwamp;

import java.lang.reflect.Method;
import java.util.Arrays;

/**
 * Uses some compacted arrays to pre-compute important flags, avoid extra indirection in hot code, skip
 * dynamic dispatch when possible, and probably helps to make reads more coherent in memory.
 */
public class PrimitivesFlags {
	public static boolean DEV_ENVIRONMENT;
	public static boolean DETECTED = false;

	public static final Material[] MATERIAL = new Material[4096];

	public static final byte[] COLOR_MODULATOR = new byte[4096];

	public static final int[] LEAVES_COLOR = new int[256];
	public static final int[] GRASS_COLOR = new int[256];

	// 1 bit - SOLID FULL BLOCK
	// 1 bit - LIGHT SOLID
	// 1 bit - TILE ENTITY
	// 1 bit - DEFAULT CULLING
	// 1 bit - SOLID PASS
	// 1 bit - VOXEL RENDERABLE
	// 1 bit - NORMAL BLOCK
	// 1 bit - DEFAULT AMBIENT
	private static final byte[] BLOCK_FLAGS = new byte[4096];

	private static final int FULL_BLOCK_BIT      = 0b0000_0001;
	private static final int LIGHT_SOLID_BIT     = 0b0000_0010;
	private static final int TILE_ENTITY_BIT     = 0b0000_0100;
	private static final int DEFAULT_CULL_BIT    = 0b0000_1000;
	private static final int SOLID_PASS_BIT      = 0b0001_0000;
	private static final int VOXEL_RENDER_BIT    = 0b0010_0000;
	private static final int NORMAL_BLOCK_BIT    = 0b0100_0000;
	private static final int DEFAULT_AMBIENT_BIT = 0b1000_0000;

	static {
		Arrays.fill(MATERIAL, Material.air);
	}

	private static void computeAllInfo() {
		// Vanilla supports only up to 8-bit ids, but Forge does up to 12-bit
		for (int blockId = 0; blockId < Block.blocksList.length; blockId++) {
			Block block = Block.blocksList[blockId];

			processBlockInfo(block, blockId);
			processBlockModelInfo(block, blockId);

			processAmbientValueMethod(block, blockId);
			processTileEntityMethod(block, blockId);
		}

		processBiomeColors();
	}

	private static void processBlockInfo(Block block, int id) {
		if (block == null) {
			return;
		}

		int blockFlags = 0;

		boolean fullSolidBlock = block.isOpaqueCube() || block instanceof BlockLeaves;

		blockFlags |= fullSolidBlock ? FULL_BLOCK_BIT : 0;
		blockFlags |= (block.getRenderType() == 0 && (fullSolidBlock && Block.lightValue[id] == 0) || block instanceof BlockLeaves) ? VOXEL_RENDER_BIT : 0;
		blockFlags |= (block.blockMaterial.isOpaque() && block.renderAsNormalBlock() && !block.canProvidePower()) ? NORMAL_BLOCK_BIT : 0;
		blockFlags |= (((block.isOpaqueCube() || Block.lightOpacity[id] >= 14) && Block.lightValue[id] == 0) || block instanceof BlockLeaves) ? LIGHT_SOLID_BIT : 0;
		blockFlags |= block.getRenderBlockPass() == RegionConstants.SOLID_PASS ? SOLID_PASS_BIT : 0;

		BLOCK_FLAGS[id] |= (byte) blockFlags;
		MATERIAL[id] = block.blockMaterial;

	}

	private static void processBiomeColors() {
		for (int i = 0; i < 256; i++) {
			BiomeGenBase biome = BiomeGenBase.biomeList[i];

			if (biome == null) {
				continue;
			}

			double temp = MathExt.clamp(biome.getFloatTemperature(), 0.0F, 1.0F);
			double rainFall = MathExt.clamp(biome.getFloatRainfall(), 0.0F, 1.0F);

			int grassColor;

			if (biome.getClass() == BiomeGenSwamp.class) {
				grassColor = ((ColorizerGrass.getGrassColor(temp, rainFall) & 0xFEFEFE) + 0x4E0E4E) >> 1;
			} else {
				grassColor = ColorizerGrass.getGrassColor(temp, rainFall);
			}

			int foliageColor;

			if (biome.getClass() == BiomeGenSwamp.class) {
				foliageColor = ((ColorizerFoliage.getFoliageColor(temp, rainFall) & 0xFEFEFE) + 0x4E0E4E) >> 1;
			} else {
				foliageColor = ColorizerFoliage.getFoliageColor(temp, rainFall);
			}

			GRASS_COLOR[i] = grassColor;
			LEAVES_COLOR[i] = foliageColor;
		}
	}

	private static void processTileEntityMethod(Block block, int id) {
		if (block == null) {
			return;
		}

		Method tileEntityState;
		String hasTileEntity = DEV_ENVIRONMENT ? "hasTileEntity" : "func_71887_s";

		try {
			tileEntityState = block.getClass().getMethod(hasTileEntity, int.class);
		} catch (NoSuchMethodException e) {
			throw new RuntimeException(e);
		}

		boolean possibleTileEntityProvider;

		if (tileEntityState.getDeclaringClass() == Block.class) {
			possibleTileEntityProvider = block instanceof ITileEntityProvider;
		} else {
			possibleTileEntityProvider = true;
		}

		BLOCK_FLAGS[id] |= (byte) (possibleTileEntityProvider ? TILE_ENTITY_BIT : 0);
	}


	private static void processAmbientValueMethod(Block block, int id) {
		if (block == null) {
			return;
		}

		Method ambientValueGetter;
		String getAmbientOcclusionLightValue = DEV_ENVIRONMENT ? "getAmbientOcclusionLightValue" : "func_71888_h";

		try {
			ambientValueGetter = block.getClass().getMethod(getAmbientOcclusionLightValue, IBlockAccess.class, int.class, int.class, int.class);
		} catch (NoSuchMethodException e) {
			throw new RuntimeException(e);
		}

		BLOCK_FLAGS[id] |= (byte) (ambientValueGetter.getDeclaringClass() == Block.class ? DEFAULT_AMBIENT_BIT : 0);
	}

	// Process which methods use default model implementation and based on that avoid the dynamic dispatch and the
	// original method overhead with a more direct call.
	private static void processBlockModelInfo(Block block, int id) {
		if (block == null) {
			return;
		}

		Method sideCull;
		String shouldSideBeRendered = DEV_ENVIRONMENT ? "shouldSideBeRendered" : "func_71877_c";

		try {
			sideCull = block.getClass().getMethod(shouldSideBeRendered, IBlockAccess.class, int.class, int.class, int.class, int.class);
		} catch (NoSuchMethodException e) {
			throw new RuntimeException(e);
		}

		// what a man does to avoid dynamic dispatch.
		BLOCK_FLAGS[id] |= (byte) (sideCull.getDeclaringClass() == Block.class || sideCull.getDeclaringClass() == BlockLeavesBase.class ? DEFAULT_CULL_BIT : 0);

		Method colorized;
		String colorMultiplier = DEV_ENVIRONMENT ? "colorMultiplier" : "func_71920_b";

		try {
			colorized = block.getClass().getMethod(colorMultiplier, IBlockAccess.class, int.class, int.class, int.class);
		} catch (NoSuchMethodException e) {
			throw new RuntimeException(e);
		}

		if (colorized.getDeclaringClass() == Block.class || (colorized.getDeclaringClass() == BlockFluid.class && block.blockMaterial != Material.water)) {
			COLOR_MODULATOR[id] = ModelColorizer.DEFAULT_COLOR;
		} else if (colorized.getDeclaringClass() == BlockFluid.class) {
			COLOR_MODULATOR[id] = ModelColorizer.WATER_COLOR;
		} else if (colorized.getDeclaringClass() == BlockGrass.class || block.blockMaterial == Material.vine || block.blockMaterial == Material.grass) {
			COLOR_MODULATOR[id] = ModelColorizer.GRASS_COLOR;
		} else if (colorized.getDeclaringClass() == BlockLeaves.class) {
			COLOR_MODULATOR[id] = ModelColorizer.FOLIAGE_COLOR;
		} else {
			COLOR_MODULATOR[id] = ModelColorizer.DYNAMIC_COLOR;
		}

		AsyncBlockHook.setupAsyncBounds(block);
	}

	// Minecraft instead of changing leaves properties changes a bool for shouldSideBeRendered of
	// the leaves block, but because I don't use that method of culling for leaves and is safe to
	// change my properties of blocks cause they only reflect in rendering, I simply do that.
	public static void checkLeavesSolid() {
		boolean fastGraphics = !Minecraft.getMinecraft().gameSettings.fancyGraphics;

		for (int id = 0; id < Block.blocksList.length; id++) {
			Block block = Block.blocksList[id];

			if (!(block instanceof BlockLeaves)) {
				continue;
			}

			BLOCK_FLAGS[id] = (byte) ((BLOCK_FLAGS[id] & ~FULL_BLOCK_BIT) | (fastGraphics ? FULL_BLOCK_BIT : 0));
		}
	}

	public static void processDevInfo() {
		if (PrimitivesFlags.DETECTED) {
			return;
		}

		try {
			RenderGlobal.class.getDeclaredMethod("renderStars");
			PrimitivesFlags.DEV_ENVIRONMENT = true;
		} catch (NoSuchMethodException e) {
			PrimitivesFlags.DEV_ENVIRONMENT = false;
		}

		PrimitivesFlags.computeAllInfo();
		PrimitivesFlags.DETECTED = true;
	}

	public static int getFullBlockBit(int blockId) {
		return BLOCK_FLAGS[blockId] & FULL_BLOCK_BIT;
	}

	public static boolean isFullBlock(int blockId) {
		return (BLOCK_FLAGS[blockId] & FULL_BLOCK_BIT) != 0;
	}

	public static boolean isLightSolid(int blockId) {
		return (BLOCK_FLAGS[blockId] & LIGHT_SOLID_BIT) != 0;
	}

	public static boolean isTileEntity(int blockId) {
		return (BLOCK_FLAGS[blockId] & TILE_ENTITY_BIT) != 0;
	}

	public static boolean hasDefaultCulling(int blockId) {
		return (BLOCK_FLAGS[blockId] & DEFAULT_CULL_BIT) != 0;
	}

	public static int getRenderPass(int blockId) {
		return (BLOCK_FLAGS[blockId] & SOLID_PASS_BIT) != 0 ? RegionConstants.SOLID_PASS : RegionConstants.TRANSLUCENT_PASS;
	}

	public static boolean isVoxelLike(int blockId) {
		return (BLOCK_FLAGS[blockId] & VOXEL_RENDER_BIT) != 0;
	}

	public static boolean isNormalBlock(int blockId) {
		return (BLOCK_FLAGS[blockId] & NORMAL_BLOCK_BIT) != 0;
	}

	public static boolean hasDefaultAmbient(int blockId) {
		return (BLOCK_FLAGS[blockId] & DEFAULT_AMBIENT_BIT) != 0;
	}
}
