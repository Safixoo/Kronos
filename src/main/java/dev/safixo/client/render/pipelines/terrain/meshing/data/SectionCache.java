package dev.safixo.client.render.pipelines.terrain.meshing.data;

import dev.safixo.client.render.pipelines.terrain.meshing.SectionMesher;
import dev.safixo.client.render.pipelines.terrain.meshing.builders.CullSetGenerator;
import dev.safixo.client.render.pipelines.terrain.meshing.builders.VoxelMesher;
import dev.safixo.client.render.pipelines.terrain.meshing.model.ModelColorizer;
import dev.safixo.client.util.Direction;
import dev.safixo.client.util.MathExt;
import dev.safixo.client.util.NibbleUtil;
import net.minecraft.block.*;
import net.minecraft.block.material.Material;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.Vec3Pool;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraftforge.common.ForgeDirection;
import dev.safixo.client.util.data.PrimitivesFlags;

import java.util.Arrays;

public class SectionCache implements IBlockAccess {
	public static final byte[] BYTE_ARRAY = new byte[16 * 16 * 16];
	public static final byte[] FULL_BYTE_ARRAY = new byte[16 * 16 * 16];

	static {
		Arrays.fill(FULL_BYTE_ARRAY, (byte) 0xFF);
	}

	private final Chunk[] chunks = new Chunk[3 * 3];

	private final ModelColorizer colorizer;
	private final Vec3Pool pool;

	private World world;
	private final BiomeCache biomeCache;

	public int blockX, blockY, blockZ;

	private final byte[][] sectionBlocksLsb = new byte[3 * 3 * 3][];
	private final byte[][] sectionBlocksMsb = new byte[3 * 3 * 3][];
	private final byte[][] sectionMetadata = new byte[3 * 3 * 3][];

	private final byte[][] skyLight = new byte[3 * 3 * 3][];
	private final byte[][] blockLight = new byte[3 * 3 * 3][];

	private byte[] centerMetadata;
	private byte[] centerBlocksLsb, centerBlocksMsb;
	private byte[] centerSkylight, centerBlocklight;

	private boolean centerSectEmpty;

	private SectionMesher sectionMesher;
	private CullSetGenerator cullSet;

	public SectionCache(ModelColorizer colorizer, FakeInlinedBiome inlinedBiome, Vec3Pool pool) {
		this.clearReferences();

		this.colorizer = colorizer;
		this.pool = pool;
		this.biomeCache = new BiomeCache(colorizer, inlinedBiome);
	}

	public void setupCache(World world, int blockX, int blockY, int blockZ) {
		this.world = world;

		this.blockX = blockX - 16;
		this.blockY = blockY - 16;
		this.blockZ = blockZ - 16;

		int centerX = blockX >> 4, centerY = blockY >> 4, centerZ = blockZ >> 4;

		int minSectionX = centerX - 1;
		int minSectionY = centerY - 1;
		int minSectionZ = centerZ - 1;

		int maxSectionX = centerX + 1;
		int maxSectionY = centerY + 1;
		int maxSectionZ = centerZ + 1;

		Chunk centerChunk = world.getChunkFromChunkCoords(centerX, centerZ);
		ExtendedBlockStorage centerSection = centerChunk.getBlockStorageArray()[centerY];
		this.centerSectEmpty = centerSection == null || centerSection.isEmpty();

		Arrays.fill(this.skyLight, BYTE_ARRAY);
		Arrays.fill(this.blockLight, BYTE_ARRAY);

		for (int x = minSectionX; x <= maxSectionX; x++) {
			for (int z = minSectionZ; z <= maxSectionZ; z++) {
				int relX = x - minSectionX;
				int relZ = z - minSectionZ;

				Chunk chunk = centerX == x && centerZ == z ? centerChunk : world.getChunkFromChunkCoords(x, z);
				this.chunks[sectionIndex(relX, 0, relZ)] = chunk;

				for (int y = minSectionY; y <= maxSectionY; y++) {
					if (y < 0 || y > 15) {
						continue;
					}
					ExtendedBlockStorage section = chunk.getBlockStorageArray()[y];

					int relY = y - minSectionY;
					int sectionIndex = sectionIndex(relX, relY, relZ);

					if (section != null) {
						if (!section.isEmpty()) {
							this.sectionBlocksLsb[sectionIndex] = section.getBlockLSBArray();
							this.sectionMetadata[sectionIndex] = section.getMetadataArray().data;

							if (section.getBlockMSBArray() != null) {
								this.sectionBlocksMsb[sectionIndex] = section.getBlockMSBArray().data;
							} else {
								this.sectionBlocksMsb[sectionIndex] = null;
							}
						} else {
							this.sectionBlocksMsb[sectionIndex] = null;
							this.sectionBlocksLsb[sectionIndex] = BYTE_ARRAY;
							this.sectionMetadata[sectionIndex] = BYTE_ARRAY;
						}

						if (world.provider.hasNoSky) {
							this.skyLight[sectionIndex] = BYTE_ARRAY;
						} else {
							this.skyLight[sectionIndex] = section.getSkylightArray().data;
						}
						this.blockLight[sectionIndex] = section.getBlocklightArray().data;
					} else {
						// Probably don't totally correct but enough for most cases.
						if (world.provider.hasNoSky) {
							this.skyLight[sectionIndex] = BYTE_ARRAY;
						} else {
							this.skyLight[sectionIndex] = FULL_BYTE_ARRAY;
						}
						this.blockLight[sectionIndex] = BYTE_ARRAY;
					}
				}
			}
		}

		this.biomeCache.copyBiomes(this, blockX, blockZ, world);

		this.centerSkylight = this.skyLight[sectionIndex(1, 1, 1)];
		this.centerBlocklight = this.blockLight[sectionIndex(1, 1, 1)];

		this.centerMetadata = this.sectionMetadata[sectionIndex(1, 1, 1)];

		this.centerBlocksMsb = this.sectionBlocksMsb[sectionIndex(1, 1, 1)];
		this.centerBlocksLsb = this.sectionBlocksLsb[sectionIndex(1, 1, 1)];
	}

	public void setCurrentMesher(SectionMesher mesher) {
		this.sectionMesher = mesher;
	}

	public boolean sendVoxelToMesher(Block block, int x, int y, int z) {
		return this.sectionMesher.meshVoxel(block, x, y, z);
	}

	public void clearReferences() {
		for (int i = 0; i < 27; i++) {
			this.skyLight[i] = BYTE_ARRAY;
			this.blockLight[i] = BYTE_ARRAY;
			this.sectionBlocksLsb[i] = BYTE_ARRAY;
			this.sectionBlocksMsb[i] = BYTE_ARRAY;
			this.sectionMetadata[i] = BYTE_ARRAY;
		}

		this.centerBlocklight = BYTE_ARRAY;
		this.centerSkylight = BYTE_ARRAY;

		Arrays.fill(this.chunks, null);
		this.world = null;
	}

	public Chunk getChunk(int blockX, int blockZ) {
		int relBlockX = blockX - this.blockX;
		int relBlockZ = blockZ - this.blockZ;

		return this.chunks[sectionIndex(relBlockX >> 4, 0, relBlockZ >> 4)];
	}

	public int getCachedColor(int x, int y, int z, int colorizeType) {
		return this.biomeCache.getCachedColor(x, z, colorizeType);
	}

	public void prepareBiomeCache() {
		this.biomeCache.prepareBiomeCache();
	}

	public ModelColorizer getColorizer() {
		return this.colorizer;
	}

	public static int sectionIndex(int x, int y, int z) {
		return x + (z * 3) + (y * 9);
	}

	public static int makeBlockIndex(int x, int y, int z) {
		return y << 8 | z << 4 | x;
	}

	@Override
	public int getBlockId(int x, int y, int z) {
		int blockX = x - this.blockX;
		int blockY = y - this.blockY;
		int blockZ = z - this.blockZ;

		int sectionIndex = sectionIndex(blockX >> 4, blockY >> 4, blockZ >> 4);
		int blockIndex = makeBlockIndex(blockX & 15, blockY & 15, blockZ & 15);

		return composeId(this.sectionBlocksLsb[sectionIndex], this.sectionBlocksMsb[sectionIndex], blockIndex);
	}

	public int getBlockId(int sectionIndex, int blockIndex) {
		return composeId(this.sectionBlocksLsb[sectionIndex], this.sectionBlocksMsb[sectionIndex], blockIndex);
	}

	public int getBlockIdCenter(int blockIndex) {
		return composeId(this.centerBlocksLsb, this.centerBlocksMsb, blockIndex);
	}

	private static int composeId(byte[] sectionLsb, byte[] sectionMsb, int blockIndex) {
		int id = sectionLsb[blockIndex] & 0xFF;

		if (sectionMsb != null) {
			id |= NibbleUtil.getNibble(sectionMsb, blockIndex) << 8;
		}

		return id;
	}

	@Override
	public TileEntity getBlockTileEntity(int x, int y, int z) {
		int chunkX = x - this.blockX;
		int chunkZ = z - this.blockZ;

		return this.chunks[sectionIndex(chunkX >> 4, 0, chunkZ >> 4)].getChunkBlockTileEntity(x & 15, y, z & 15);
	}

	@Override
	public int getLightBrightnessForSkyBlocks(int x, int y, int z, int defBlockLight) {
		return this.getLightmap(x, y, z, defBlockLight);
	}

	public int getLightmap(int x, int y, int z, int minBlockLight) {
		int blockX = x - this.blockX;
		int blockY = y - this.blockY;
		int blockZ = z - this.blockZ;

		int blockIndex = makeBlockIndex(blockX & 15, blockY & 15, blockZ & 15);
		int sectionIndex = sectionIndex(blockX >> 4, blockY >> 4, blockZ >> 4);

		return NibbleUtil.getLightNibble(this.skyLight[sectionIndex], this.blockLight[sectionIndex], blockIndex, minBlockLight);
	}

	public int getLightmap(int sectionIndex, int blockIndex) {
		return NibbleUtil.getLightNibble(this.skyLight[sectionIndex], this.blockLight[sectionIndex], blockIndex);
	}

	public int getLightmap(int x, int y, int z) {
		int blockX = x - this.blockX;
		int blockY = y - this.blockY;
		int blockZ = z - this.blockZ;

		int blockIndex = makeBlockIndex(x & 15, y & 15, z & 15);
		int sectionIndex = sectionIndex(blockX >> 4, blockY >> 4, blockZ >> 4);

		return NibbleUtil.getLightNibble(this.skyLight[sectionIndex], this.blockLight[sectionIndex], blockIndex);
	}

	public int getLightmapCenter(int blockIndex) {
		return NibbleUtil.getLightNibble(this.centerSkylight, this.centerBlocklight, blockIndex);
	}

	// AFAIK, not used for rendering.
	public float getBrightness(int x, int y, int z, int min) {
		return 0;
	}

	@Override
	public float getLightBrightness(int x, int y, int z) {
		return this.world.provider.lightBrightnessTable[this.getLightValue(x, y, z)];
	}

	// AFAIK, not used for rendering.
	public int getLightValue(int x, int y, int z) {
		return 0;
	}

	@Override
	public int getBlockMetadata(int x, int y, int z) {
		int blockX = x - this.blockX;
		int blockY = y - this.blockY;
		int blockZ = z - this.blockZ;

		int sectionIndex = sectionIndex(blockX >> 4, blockY >> 4, blockZ >> 4);
		int blockIndex = makeBlockIndex(blockX & 15, blockY & 15, blockZ & 15);

		return NibbleUtil.getNibble(this.sectionMetadata[sectionIndex], blockIndex);
	}

	public int getBlockMetadataCenter(int blockIndex) {
		return NibbleUtil.getNibble(this.centerMetadata, blockIndex);
	}

	@Override
	public Material getBlockMaterial(int x, int y, int z) {
		return PrimitivesFlags.MATERIAL[this.getBlockId(x, y, z)];
	}

	@Override
	public boolean isBlockOpaqueCube(int x, int y, int z) {
		return PrimitivesFlags.isFullBlock(this.getBlockId(x, y, z));
	}

	@Override
	public boolean isBlockNormalCube(int x, int y, int z) {
		return PrimitivesFlags.isNormalBlock(this.getBlockId(x, y, z));
	}

	@Override
	public boolean isAirBlock(int x, int y, int z) {
		return this.getBlockId(x, y, z) == 0;
	}

	@Override
	public BiomeGenBase getBiomeGenForCoords(int x, int z) {
		return this.biomeCache.getBiome(x, z);
	}

	@Override
	public int getHeight() {
		return 256;
	}

	@Override
	public boolean extendedLevelsInChunkCache() {
		return this.centerSectEmpty;
	}

	@Override
	public boolean doesBlockHaveSolidTopSurface(int x, int y, int z) {
		return this.isBlockSolidOnSide(x, y, z, Direction.UP, false);
	}

	// Block#isBlockSolidOnSide
	private boolean isBlockSolidOnSide(int x, int y, int z, int side, boolean defaultValue) {
		int blockId = this.getBlockId(x, y, z);

		if (blockId == 0) {
			return defaultValue;
		}

		int meta = this.getBlockMetadata(x, y, z);
		Block block = Block.blocksList[blockId];

		if (block instanceof BlockHalfSlab) {
			return (meta & 8) == 8 && side == Direction.UP || block.isOpaqueCube();
		} else if (block instanceof BlockFarmland) {
			return side != Direction.DOWN && side != Direction.UP;
		} else if (block instanceof BlockStairs) {
			boolean flipped = (meta & 4) != 0;
			return (meta & 3) + side == 5 || side == Direction.UP && flipped;
		} else if (block instanceof BlockHopper && side == Direction.UP) {
			return true;
		} else {
			return block instanceof BlockPoweredOre || PrimitivesFlags.isNormalBlock(blockId);
		}
	}

	@Override
	public Vec3Pool getWorldVec3Pool() {
		return this.pool;
	}

	@Override
	public int isBlockProvidingPowerTo(int x, int y, int z, int side) {
		int id = this.getBlockId(x, y, z);
		return id == 0 ? 0 : Block.blocksList[id].isProvidingStrongPower(this, x, y, z, side);
	}

	@Override
	public boolean isBlockSolidOnSide(int x, int y, int z, ForgeDirection side, boolean defaultValue) {
		return this.isBlockSolidOnSide(x, y, z, side.ordinal(), defaultValue);
	}
}
