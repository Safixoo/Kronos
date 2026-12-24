package dev.safixo.client.render.pipelines.terrain.meshing.data;

import dev.safixo.client.render.pipelines.terrain.meshing.builders.BiomeBoxBlur;
import dev.safixo.client.render.pipelines.terrain.meshing.model.ModelColorizer;
import it.unimi.dsi.fastutil.bytes.*;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.biome.WorldChunkManager;
import net.minecraft.world.chunk.Chunk;

public class BiomeCache {
	// To remember: BiomeBoxBlur is very sensible to changing the radius, too small values
	// would make the averaging factor to not work, and too big values would make the color
	// channels to overflow. Obviously the solution is to refactor BiomeBoxBlur everytime
	// the radius changes.
	public static final int BIOME_RADIUS = 6;
	private static final int BIOME_CHUNK_WIDTH = 16 + (BIOME_RADIUS * 2);

	private final byte[] biomes = new byte[BIOME_CHUNK_WIDTH * BIOME_CHUNK_WIDTH];
	private final ByteArrayList uniqueBiomes = new ByteArrayList();
	private boolean uniformBiomes;

	// Block tints cached by each color type.
	private final int[][] blockColors = new int[ModelColorizer.MAX_COLOR_TYPES][BIOME_CHUNK_WIDTH * BIOME_CHUNK_WIDTH];
	private final int[] uniformColors = new int[ModelColorizer.MAX_COLOR_TYPES];

	private int colorPopulatedMask = 0;

	private final long[] src = new long[BIOME_CHUNK_WIDTH * BIOME_CHUNK_WIDTH];
	private final long[] tmp = new long[BIOME_CHUNK_WIDTH * BIOME_CHUNK_WIDTH];

	private final ModelColorizer modelColorizer;
	private final FakeInlinedBiome inlinedBiome;

	private SectionCache cache;
	private int biomeX, biomeZ;

	public BiomeCache(ModelColorizer modelColorizer, FakeInlinedBiome inlinedBiome) {
		this.inlinedBiome = inlinedBiome;
		this.modelColorizer = modelColorizer;
	}

	public void copyBiomes(SectionCache cache, int blockX, int blockZ, World world) {
		this.cache = cache;

		this.biomeX = blockX - BIOME_RADIUS;
		this.biomeZ = blockZ - BIOME_RADIUS;

		for (int biomeX = blockX - BIOME_RADIUS; biomeX < blockX + 16 + BIOME_RADIUS; biomeX++) {
			for (int biomeZ = blockZ - BIOME_RADIUS; biomeZ < blockZ + 16 + BIOME_RADIUS; biomeZ++) {
				int relBiomeX = biomeX - (blockX - BIOME_RADIUS);
				int relBiomeZ = biomeZ - (blockZ - BIOME_RADIUS);

				Chunk chunk = cache.getChunk(biomeX, biomeZ);

				byte[] biomes = chunk.getBiomeArray();
				byte biome = biomes[biomeIndex(biomeX & 15, biomeZ & 15)];

				if (biome == -1) {
					this.copyBiomeFromLayer(world, chunk);
					biome = biomes[biomeIndex(biomeX & 15, biomeZ & 15)];
				}

				this.biomes[relBiomeX + relBiomeZ * BIOME_CHUNK_WIDTH] = biome;
			}
		}
	}

	public void prepareBiomeCache() {
		this.uniqueBiomes.clear();

		for (byte biome : this.biomes) {
			if (!this.uniqueBiomes.contains(biome)) {
				this.uniqueBiomes.add(biome);
			}
		}

		this.colorPopulatedMask = 0;
		this.uniformBiomes = this.uniqueBiomes.size() == 1;

		if (this.uniformBiomes) {
			for (int colorType : ModelColorizer.TINTABLE_TYPES) {
				this.populateUniformColors(colorType);
			}

			this.inlinedBiome.setColors(
				this.uniformColors[ModelColorizer.WATER_COLOR],
				this.uniformColors[ModelColorizer.FOLIAGE_COLOR],
				this.uniformColors[ModelColorizer.GRASS_COLOR]
			);
		}
	}

	// Populates all biomes at once, and avoids using BiomeCache or populating one biome per
	// chance.
	private void copyBiomeFromLayer(World world, Chunk chunk) {
		WorldChunkManager chunkManager = world.getWorldChunkManager();
		byte[] chunkBiomes = chunk.getBiomeArray();
		int[] layerBiomes = chunkManager.genBiomes.getInts(chunk.xPosition, chunk.zPosition, 16, 16);

		for (int i = 0; i < 16 * 16; i++) {
			chunkBiomes[i] = (byte) layerBiomes[i];
		}
	}

	public int getCachedColor(int x, int z, int colorType) {
		if (this.uniformBiomes) {
			return this.uniformColors[colorType];
		}

		if ((this.colorPopulatedMask & (1 << colorType)) == 0) {
			this.populateBiomeColors(colorType);
			this.colorPopulatedMask |= 1 << colorType;
		}

		x &= 0xF;
		z &= 0xF;

		return this.blockColors[colorType][x | z << 4];
	}

	private void populateUniformColors(int colorType) {
		int biomeId = this.uniqueBiomes.getByte(0) & 0xFF;
		BiomeGenBase biome = BiomeGenBase.biomeList[biomeId];
		int color = 0xFF_FF_FF;

		switch (colorType) {
			case ModelColorizer.GRASS_COLOR:
				color = this.modelColorizer.getBiomeGrassColor(biome);
				break;
			case ModelColorizer.FOLIAGE_COLOR:
				color = this.modelColorizer.getBiomeFoliageColor(biome);
				break;
			case ModelColorizer.WATER_COLOR:
				color = this.modelColorizer.getWaterColorEvent(biome);
				break;
		}

		this.uniformColors[colorType] = color;
	}

	private void populateBiomeColors(int colorType) {
		long[] colorPerBiome = this.tmp;

		for (int i = 0; i < this.uniqueBiomes.size(); i++) {
			byte biomeId = this.uniqueBiomes.getByte(i);
			BiomeGenBase biome = BiomeGenBase.biomeList[biomeId & 0xFF];
			int color = 0xFF_FF_FF;

			switch (colorType) {
				case ModelColorizer.GRASS_COLOR:
					color = this.modelColorizer.getBiomeGrassColor(biome);
					break;
				case ModelColorizer.FOLIAGE_COLOR:
					color = this.modelColorizer.getBiomeFoliageColor(biome);
					break;
				case ModelColorizer.WATER_COLOR:
					color = this.modelColorizer.getWaterColorEvent(biome);
					break;
			}

			colorPerBiome[biomeId & 0xFF] = BiomeBoxBlur.repackColor(color);
		}

		long[] src = this.src;
		long[] tmp = this.tmp;

		for (int z = 0; z < BIOME_CHUNK_WIDTH; z++) {
			for (int x = 0; x < BIOME_CHUNK_WIDTH; x++) {
				src[x + z * BIOME_CHUNK_WIDTH] = colorPerBiome[this.biomes[x + z * BIOME_CHUNK_WIDTH] & 0xFF];
			}
		}

		if (BIOME_RADIUS > 0) {
			//noinspection SuspiciousNameCombination
			BiomeBoxBlur.blur(src, tmp, this.blockColors[colorType], BIOME_CHUNK_WIDTH, BIOME_CHUNK_WIDTH, BIOME_RADIUS);
		}
	}

	public BiomeGenBase getBiome(int x, int z) {
		if (this.uniformBiomes) {
			return this.inlinedBiome;
		}

		return BiomeGenBase.biomeList[this.getBiomeRaw(x, z)];
	}

	private int getBiomeRaw(int x, int z) {
		x -= this.biomeX;
		z -= this.biomeZ;

		return this.biomes[x + z * BIOME_CHUNK_WIDTH] & 0xFF;
	}

	public static int biomeIndex(int x, int z) {
		return x | z << 4;
	}
}
