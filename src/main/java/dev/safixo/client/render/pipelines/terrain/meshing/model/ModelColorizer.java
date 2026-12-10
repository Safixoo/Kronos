package dev.safixo.client.render.pipelines.terrain.meshing.model;

import dev.safixo.client.render.pipelines.terrain.meshing.data.BiomeCache;
import dev.safixo.client.render.pipelines.terrain.meshing.data.SectionCache;
import dev.safixo.client.util.MathExt;
import dev.safixo.client.util.data.PrimitivesFlags;
import net.minecraft.block.Block;
import net.minecraft.world.ColorizerFoliage;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.IWorldAccess;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.terraingen.BiomeEvent;

public class ModelColorizer {
	public static final int GRASS_COLOR = 0;
	public static final int FOLIAGE_COLOR = 1;
	public static final int WATER_COLOR = 2;
	public static final int DEFAULT_COLOR = 3;
	public static final int DYNAMIC_COLOR = 4;

	public static final int MAX_COLOR_TYPES = 5;
	public static final int[] TINTABLE_TYPES = new int[]{GRASS_COLOR, FOLIAGE_COLOR, WATER_COLOR};

	private final BiomeEvent.GetGrassColor grassEvent = new BiomeEvent.GetGrassColor(null, 0);
	private final BiomeEvent.GetWaterColor waterEvent = new BiomeEvent.GetWaterColor(null, 0);
	private final BiomeEvent.GetFoliageColor foliageEvent = new BiomeEvent.GetFoliageColor(null, 0);

	private static final ThreadLocal<ModelColorizer> COLORIZERS = new ThreadLocal<>();

	public static void populateEvent(BiomeEvent.BiomeColor event, BiomeGenBase biome, int color) {
		event.biome = biome;
		event.newColor = color;
		event.originalColor = color;
	}

	public static void setColorizer(ModelColorizer colorizer) {
		COLORIZERS.set(colorizer);
	}

	public static boolean shouldRedirectTinting(IBlockAccess access) {
		if (!(access instanceof SectionCache)) {
			return false;
		}

		return COLORIZERS.get() != null;
	}

	// PRE: shouldRedirectTinting
	public static int getColorGlobal(Block block, IBlockAccess access, int x, int y, int z) {
		return COLORIZERS.get().getColor((SectionCache) access, x, y, z, block);
	}

	public int getColor(SectionCache cache, int x, int y, int z, Block block) {
		int colorizeType = PrimitivesFlags.COLOR_MODULATOR[block.blockID];

		if (colorizeType == DEFAULT_COLOR) {
			return 0xFFFFFF;
		}

		if (colorizeType == DYNAMIC_COLOR) {
			return block.colorMultiplier(cache, x, y, z);
		}

		if (colorizeType == FOLIAGE_COLOR) {
			int meta = cache.getBlockMetadataCenter(SectionCache.makeBlockIndex(x & 15, y & 15, z & 15)) & 0b11;

			if (meta == 0b01) {
				return ColorizerFoliage.getFoliageColorPine();
			}
			if (meta == 0b10) {
				return ColorizerFoliage.getFoliageColorBirch();
			}
		}

		return cache.getCachedColor(x, y, z, colorizeType);
	}

	public int getBiomeGrassColor(BiomeGenBase biome) {
		return this.getGrassColorEvent(biome, PrimitivesFlags.GRASS_COLOR[biome.biomeID]);
	}

	public int getBiomeFoliageColor(BiomeGenBase biome) {
		return this.getFoliageColorEvent(biome, PrimitivesFlags.LEAVES_COLOR[biome.biomeID]);
	}

	public int getWaterColorEvent(BiomeGenBase biome) {
		if (biome != this.waterEvent.biome) {
			populateEvent(this.waterEvent, biome, biome.waterColorMultiplier);
			MinecraftForge.EVENT_BUS.post(this.waterEvent);
		}

		return this.waterEvent.newColor;
	}

	private int getGrassColorEvent(BiomeGenBase biome, int original) {
		if (biome != this.grassEvent.biome || original != this.grassEvent.originalColor) {
			populateEvent(this.grassEvent, biome, original);
			MinecraftForge.EVENT_BUS.post(this.grassEvent);
		}

		return this.grassEvent.newColor;
	}

	private int getFoliageColorEvent(BiomeGenBase biome, int original) {
		if (biome != this.foliageEvent.biome || original != this.foliageEvent.originalColor) {
			populateEvent(this.foliageEvent, biome, original);
			MinecraftForge.EVENT_BUS.post(this.foliageEvent);
		}

		return this.foliageEvent.newColor;
	}
}
