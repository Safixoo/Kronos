package dev.safixo.core.hooks;

import dev.safixo.client.render.pipelines.terrain.meshing.data.SectionCache;
import dev.safixo.client.render.pipelines.terrain.region.RegionConstants;
import dev.safixo.client.util.data.PrimitivesFlags;
import net.minecraft.block.Block;
import net.minecraft.block.BlockGrass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.Icon;
import net.minecraft.world.IBlockAccess;

@SuppressWarnings("unused")
public class RenderBlocksHook {
	public static boolean renderStandardBlock(RenderBlocks render, Block block, int x, int y, int z) {
		SectionCache cache = of(render.blockAccess);
		int color = cache != null ? cache.getColorizer().getColor(cache, x, y, z, block) : block.colorMultiplier(render.blockAccess, x, y, z);

		float r = ((color >>> 16) & 0xFF) * (1.0F / 255.0F);
		float g = ((color >>> 8) & 0xFF) * (1.0F / 255.0F);
		float b = ((color >>> 0) & 0xFF) * (1.0F / 255.0F);

		if (canRenderAsVoxel(render, block, cache)) {
			return cache.sendVoxelToMesher(block, x, y, z);
		}

		if (MinecraftHook.isAmbientOcclusionEnabled() && Block.lightValue[block.blockID] == 0) {
			if (render.partialRenderBounds) {
				return render.renderStandardBlockWithAmbientOcclusionPartial(block, x, y, z, r, g, b);
			} else {
				return render.renderStandardBlockWithAmbientOcclusion(block, x, y, z, r, g, b);
			}
		}

		return render.renderStandardBlockWithColorMultiplier(block, x, y, z, r, g, b);
	}

	private static SectionCache of(IBlockAccess access) {
		if (access instanceof SectionCache) {
			return (SectionCache) access;
		}

		return null;
	}

	private static boolean canRenderAsVoxel(RenderBlocks r, Block block, SectionCache cache) {
		if (cache == null || r.partialRenderBounds || !PrimitivesFlags.isFullBlock(block.blockID)) {
			return false;
		}

		return r.uvRotateEast == 0 && r.uvRotateWest == 0 && r.uvRotateSouth == 0 && r.uvRotateNorth == 0 && r.uvRotateTop == 0 && r.uvRotateBottom == 0;
	}
}
