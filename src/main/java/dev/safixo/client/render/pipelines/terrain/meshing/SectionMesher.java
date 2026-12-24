package dev.safixo.client.render.pipelines.terrain.meshing;

import dev.safixo.client.render.ImprovedTessellator;
import dev.safixo.client.render.pipelines.terrain.SectionRender;
import dev.safixo.client.render.pipelines.terrain.meshing.builders.FluidMesher;
import dev.safixo.client.render.pipelines.terrain.meshing.builders.VoxelMesher;
import dev.safixo.client.render.pipelines.terrain.meshing.builders.VoxelMesherCenter;
import dev.safixo.client.render.pipelines.terrain.meshing.builders.CullSetGenerator;
import dev.safixo.client.render.pipelines.terrain.meshing.data.SectionCache;
import dev.safixo.client.render.pipelines.terrain.meshing.model.ModelColorizer;
import dev.safixo.client.render.pipelines.terrain.meshing.model.light.LightPipeline;
import dev.safixo.client.render.pipelines.terrain.meshing.model.light.data.ArrayLightDataCache;
import dev.safixo.client.render.pipelines.terrain.meshing.task.SectionResult;
import dev.safixo.client.render.pipelines.terrain.meshing.task.SectionTask;
import dev.safixo.client.render.pipelines.terrain.region.RegionConstants;
import dev.safixo.client.render.pipelines.terrain.sorting.BSPReader;
import dev.safixo.client.render.pipelines.terrain.sorting.BSPWriter;
import dev.safixo.client.render.vertex.TerrainQuadInterceptor;
import dev.safixo.client.render.vertex.VertexWriter;
import dev.safixo.client.util.Direction;
import dev.safixo.client.util.MeshDirection;
import dev.safixo.client.util.data.CameraData;
import dev.safixo.client.util.data.PrimitivesFlags;
import dev.safixo.client.util.memory.MemoryPool;
import dev.safixo.core.hooks.AsyncBlockHook;
import it.unimi.dsi.fastutil.objects.ReferenceArrayList;
import net.minecraft.block.Block;
import net.minecraft.block.BlockFluid;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.tileentity.TileEntityRenderer;
import net.minecraft.tileentity.TileEntity;
import org.joml.Vector3i;

import java.util.List;

import static dev.safixo.client.render.pipelines.terrain.meshing.data.SectionCache.makeBlockIndex;

public class SectionMesher {
	private static final int AIR = 0;
	private static final int FLUID_RENDER_TYPE = 4;

	private final List<TileEntity> tileEntities = new ReferenceArrayList<>();
	private final VoxelMesher voxelMesher;
	private final VoxelMesherCenter voxelMesherCenter;

	private final CullSetGenerator cullSet = new CullSetGenerator();
	private final FluidMesher fluidMesher = new FluidMesher();
	private RenderBlocks renderBlocks = new RenderBlocks();

	private int currentPass;
	private SectionTask currentTask;

	private final TerrainQuadInterceptor quadInterceptor;
	private LightPipeline pipeline;
	private ImprovedTessellator tessellator;

	private final Vector3i pos = new Vector3i();
	private final Vector3i crashPos = new Vector3i();

	public SectionMesher(VoxelMesher voxelMesher, VoxelMesherCenter voxelMesherCenter, TerrainQuadInterceptor quadInterceptor) {
		this.quadInterceptor = quadInterceptor;
		this.voxelMesherCenter = voxelMesherCenter;
		this.voxelMesher = voxelMesher;
	}

	public SectionResult buildMesh(ArrayLightDataCache lightCache, LightPipeline pipeline, MemoryPool pool, SectionTask task) {
		if (!AsyncBlockHook.isAsync()) {
			throw new RuntimeException("Meshing in incorrect thread!");
		}

		this.voxelMesher.reloadGameState();
		this.voxelMesherCenter.reloadGameState();

		this.renderBlocks = new RenderBlocks(task.cache);
		this.pipeline = pipeline;
		this.tessellator = ImprovedTessellator.getTessellator();
		this.currentTask = task;
		this.renderBlocks.blockAccess = task.cache;


		for (VertexWriter writer : task.getWriters()) {
			writer.reset();
			writer.setQuadReceiver(this.quadInterceptor);
		}

		this.tessellator.startDrawingQuads();
		this.quadInterceptor.setWriters(task.getWriters(), task.getTranslucentWriter());

		CameraData camera = task.camera;
		SectionRender section = task.section;
		SectionCache sectionCache = task.cache;

		this.tessellator.setTranslation(
			-(section.blockX & ~RegionConstants.BLOCK_BITS_X),
			-(section.blockY & ~RegionConstants.BLOCK_BITS_Y),
			-(section.blockZ & ~RegionConstants.BLOCK_BITS_Z)
		);

		ModelColorizer.setColorizer(sectionCache.getColorizer());

		this.quadInterceptor.setContext(sectionCache.getColorizer(), sectionCache, pipeline);
		sectionCache.prepareBiomeCache();
		sectionCache.setCurrentMesher(this);
		lightCache.reset(sectionCache, section.blockX, section.blockY, section.blockZ);

		try {
			this.cullSet.floodFillSection(sectionCache, section, camera);

			for (int blockIndex = 0; blockIndex < 16 * 16 * 16; blockIndex++) {
				this.meshBlock(task, sectionCache, blockIndex);
			}
		} catch (Exception e) {
			throw makeCrashReport(e, section, sectionCache, this.crashPos.x, this.crashPos.y, this.crashPos.z);
		}

		if (this.quadInterceptor.getTranslucencyTree() != null && this.quadInterceptor.getTranslucencyTree().isAutoSorted()) {
			this.quadInterceptor.clearTree();
		}

		BSPWriter tree = this.quadInterceptor.getTranslucencyTree();
		BSPReader readTree = null;

		if (tree != null) {
			readTree = tree.getReader();
		}

		SectionResult result = new SectionResult(readTree, pool, this.getTileEntityArray(), task.getWriters(), task, this.cullSet.getSectionCullMask());
		this.clearTileEntityList();

		this.currentTask = null;
		this.renderBlocks.blockAccess = null;

		sectionCache.clearReferences();
		return result;
	}

	public void meshBlock(SectionTask task, SectionCache cache, int blockIndex) {
		int blockId = cache.getBlockIdCenter(blockIndex);

		if (blockId == AIR) {
			return;
		}

		int x = (blockIndex >>> 0) & 0xF;
		int z = (blockIndex >>> 4) & 0xF;
		int y = (blockIndex >>> 8);

		int cullMask = this.cullSet.getBlockCullMask(x, y, z);

		if (cullMask == 0b0) {
			return;
		}

		this.crashPos.set(x, y, z);

		SectionRender section = task.section;

		int blockX = x + section.blockX;
		int blockY = y + section.blockY;
		int blockZ = z + section.blockZ;

		if (cache.getBlockId(blockX, blockY + 1, blockZ) == Block.snow.blockID) {
			cullMask &= ~Direction.UP_BIT;
		}

		if (PrimitivesFlags.isVoxelLike(blockId)) {
			if (x > 0 && x < 15 && y > 0 && y < 15 && z > 0 && z < 15) {
				this.voxelMesherCenter.meshVoxel(task, Block.blocksList[blockId], blockX, blockY, blockZ, cullMask);
			} else {
				this.voxelMesher.meshVoxel(task, Block.blocksList[blockId], blockX, blockY, blockZ, cullMask);
			}
		} else {
			if (PrimitivesFlags.isTileEntity(blockId)) {
				TileEntity tileEntity = cache.getBlockTileEntity(blockX, blockY, blockZ);

				if (TileEntityRenderer.instance.hasSpecialRenderer(tileEntity)) {
					this.addTileEntity(tileEntity);
				}
			}

			VertexWriter writer;
			int blockRenderPass = PrimitivesFlags.getRenderPass(blockId);
			this.currentPass = blockRenderPass;

			if (blockRenderPass == RegionConstants.TRANSLUCENT_PASS) {
				this.tessellator.setVertexRedirector(writer = task.getTranslucentWriter());
			} else {
				this.tessellator.setVertexRedirector(writer = task.getSolidWriter(MeshDirection.GENERIC));
			}

			this.tessellator.setTranslation(
				-(section.blockX & ~RegionConstants.BLOCK_BITS_X),
				-(section.blockY & ~RegionConstants.BLOCK_BITS_Y),
				-(section.blockZ & ~RegionConstants.BLOCK_BITS_Z)
			);
			this.tessellator.disableColor(false);

			Block block = Block.blocksList[blockId];
			this.quadInterceptor.setCursor(block, this.pos.set(blockX, blockY, blockZ));

			if (block.getRenderType() == FLUID_RENDER_TYPE) {
				this.fluidMesher.render(writer, this.pipeline, cache, (BlockFluid) block, blockX, blockY, blockZ);
			} else {
				this.renderBlocks.renderBlockByRenderType(block, blockX, blockY, blockZ);
			}
		}
	}

	public void addTileEntity(TileEntity tileEntity) {
		this.tileEntities.add(tileEntity);
	}

	public TileEntity[] getTileEntityArray() {
		return this.tileEntities.isEmpty() ? null : this.tileEntities.toArray(new TileEntity[0]);
	}

	public void clearTileEntityList() {
		this.tileEntities.clear();
	}

	private static RuntimeException makeCrashReport(Exception e, SectionRender section, SectionCache cache, int x, int y, int z) {
		StringBuilder builder = new StringBuilder();

		Block block = null;
		int metaData = 0;

		try {
			block = Block.blocksList[cache.getBlockIdCenter(makeBlockIndex(x, y, z))];
			metaData = cache.getBlockMetadataCenter(makeBlockIndex(x, y, z));
		} catch (Exception ignored) {
			builder.append(System.lineSeparator());
			builder.append("Failed to get the source block for the crash! H_H");
		}

		builder.append(System.lineSeparator());
		builder.append("------------------------------------").append(System.lineSeparator());
		builder.append("Crashed while trying to update vertices of chunk-section!").append(System.lineSeparator());
		builder.append("Last block processed before it crashed: ").append(System.lineSeparator());
		builder.append("------------------------------------").append(System.lineSeparator());

		builder.append("- Block: ").append(block == null ? "UNKNOWN" : block.getLocalizedName()).append(System.lineSeparator());
		builder.append("- Metadata: ").append("0b").append(Integer.toBinaryString(metaData)).append(System.lineSeparator());
		builder.append("------------------------------------").append(System.lineSeparator());

		builder.append("- Block X: ").append(x + section.blockX).append(System.lineSeparator());
		builder.append("- Block Y: ").append(y + section.blockY).append(System.lineSeparator());
		builder.append("- Block Z: ").append(z + section.blockZ).append(System.lineSeparator());
		builder.append("------------------------------------").append(System.lineSeparator());

		builder.append("- Local X: ").append(x).append(System.lineSeparator());
		builder.append("- Local Y: ").append(y).append(System.lineSeparator());
		builder.append("- Local Z: ").append(z).append(System.lineSeparator());
		builder.append("------------------------------------").append(System.lineSeparator());

		builder.append("::: Original Exception Stacktrace :::");

		return new RuntimeException(builder.toString(), e);
	}

    public boolean meshVoxel(Block block, int x, int y, int z) {
		int cullMask = this.cullSet.getBlockCullMask(x & 15, y & 15, z & 15);

		if (cullMask == 0b0) {
			return false;
		}

		this.voxelMesher.meshVoxel(this.currentTask, block, x, y, z, cullMask);
		return true;
    }
}
