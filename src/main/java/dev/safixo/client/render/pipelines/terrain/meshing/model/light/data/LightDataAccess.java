package dev.safixo.client.render.pipelines.terrain.meshing.model.light.data;

import dev.safixo.client.render.pipelines.terrain.meshing.data.SectionCache;
import dev.safixo.client.util.Direction;
import dev.safixo.client.util.MathExt;
import dev.safixo.client.util.data.PrimitivesFlags;
import net.minecraft.block.Block;
import net.minecraft.world.IBlockAccess;
import org.joml.Vector3i;

/**
 * The light data cache is used to make accessing the light data and occlusion properties of blocks cheaper. The data
 * for each block is stored as an integer with packed fields in order to work around the lack of value types in Java.
 * <p>
 * This code is not very pretty, but it does perform significantly faster than the vanilla implementation and has
 * good cache locality.
 * <p>
 * Each integer contains the following fields:
 * - BL: World block light, encoded as a 4-bit unsigned integer
 * - SL: World sky light, encoded as a 4-bit unsigned integer
 * - LU: Block luminance, encoded as a 4-bit unsigned integer
 * - AO: Ambient occlusion, floating point value in the range of 0.0..1.0 encoded as a 16-bit unsigned integer with 12-bit precision
 * - EM: Emissive test, true if block uses emissive lighting
 * - OP: Block opacity test, true if opaque
 * - FO: Full cube opacity test, true if opaque full cube
 * - FC: Full cube test, true if full cube
 * <p>
 * You can use the various static pack/unpack methods to extract these values in a usable format.
 */
public abstract class LightDataAccess {
	private static final boolean USE_NEIGHBOR_LIGHTING = true;

    protected SectionCache level;
	protected Block block;

    public int get(int x, int y, int z, int d1, int d2) {
        return this.get(x + Direction.x(d1) + Direction.x(d2),
                y + Direction.y(d1) + Direction.y(d2),
                z + Direction.z(d1) + Direction.z(d2));
    }

    public int get(int x, int y, int z, int dir) {
        return this.get(x + Direction.x(dir),
                y + Direction.y(dir),
                z + Direction.z(dir));
    }

    public int get(Vector3i pos, int dir) {
        return this.get(pos.x, pos.y, pos.z, dir);
    }

    public int get(Vector3i pos) {
        return this.get(pos.x, pos.y, pos.z);
    }

	public void setCurrentBlock(Block block) {
		this.block = block;
	}

    /**
     * Returns the light data for the block at the given position. The property fields can then be accessed using
     * the various unpack methods below.
     */
    public abstract int get(int x, int y, int z);

    protected int compute(int x, int y, int z) {
        IBlockAccess level = this.level;

        int blockId = level.getBlockId(x, y, z);

		boolean fo = PrimitivesFlags.isFullBlock(blockId);
		boolean op = PrimitivesFlags.isLightSolid(blockId);

        int lu = Block.lightValue[blockId];
		boolean em = lu != 0;

        int light = MathExt.getLightmapCoord(0, lu);

		if (!fo) {
			light = this.getCorrectedLighting(blockId, x, y, z, lu);
		}

        float ao;

        if (PrimitivesFlags.hasDefaultAmbient(this.block.blockID)) {
			float factor = PrimitivesFlags.isLightSolid(this.block.blockID) ? 0.2F : 0.5F;
            ao = PrimitivesFlags.isNormalBlock(blockId) ? factor : 1.0F;
        } else {
			ao = this.block.getAmbientOcclusionLightValue(level, x, y, z);
		}

        return packFO(fo) | packOP(op) | packEM(em) | packAO(ao) | packSBL(light);
    }

	public int getCorrectedLighting(int blockId, int x, int y, int z, int lu) {
		if (USE_NEIGHBOR_LIGHTING && Block.useNeighborBrightness[blockId]) {
			return this.getAllNeighborLights(x, y, z, lu);
		}

		return this.level.getLightBrightnessForSkyBlocks(x, y, z, lu);
	}

	// Someone should have realized that the lighting system was bums, and instead of trying to fix something
	// as slow and sensible as that, they simply hacked a solution into the meshing light by simulating
	// the light coming from all directions.
	public int getAllNeighborLights(int x, int y, int z, int lu) {
		int lXN = this.level.getLightBrightnessForSkyBlocks(x - 1, y, z, lu);
		int lXP = this.level.getLightBrightnessForSkyBlocks(x + 1, y, z, lu);
		int lZN = this.level.getLightBrightnessForSkyBlocks(x, y, z - 1, lu);
		int lZP = this.level.getLightBrightnessForSkyBlocks(x, y, z + 1, lu);
		int lYP = this.level.getLightBrightnessForSkyBlocks(x, y + 1, z, lu);

		return Math.max(lXN, Math.max(lXP, Math.max(lZP, Math.max(lYP, lZN))));
	}

	public static int packSBL(int light) {
		return light;
	}

	public static int packBL(int blockLight) {
		return (blockLight & 0xF) << 4;
	}

	public static int unpackBL(int word) {
		return (word >>> 4) & 0xF;
	}

	public static int packSL(int skyLight) {
		return (skyLight & 0xF) << 20;
	}

	public static int unpackSL(int word) {
		return (word >>> 20) & 0xF;
	}

	public static int unpackSBL(int word) {
		return word & 0x00F0_00F0;
	}

	public static int packAO(float ao) {
		int aoi = (int) (ao * 2048.0f);
		return (aoi & 0xFFF) << 8;
	}

	public static float unpackUNormAO(int word) {
		return word & 0xFFF00;
	}

    public static int packEM(boolean emissive) {
        return (emissive ? 1 : 0) << 28;
    }

	public static boolean unpackEM(int word) {
		return (word & (1 << 28)) != 0;
	}

    public static int packOP(boolean opaque) {
        return (opaque ? 1 : 0) << 29;
    }

	public static boolean unpackOP(int word) {
		return (word & (1 << 29)) != 0;
	}

    public static int packFO(boolean opaque) {
        return (opaque ? 1 : 0) << 30;
    }

	public static boolean unpackFO(int word) {
		return (word & (1 << 30)) != 0;
	}

    public static int getLightmap(int word) {
        return unpackSBL(word);
    }

    public static int getEmissiveLightmap(int word) {
        if (unpackEM(word)) {
            return MathExt.getLightmapCoord(15, 15);
        } else {
            return getLightmap(word);
        }
    }

    public IBlockAccess getLevel() {
        return this.level;
    }
}
