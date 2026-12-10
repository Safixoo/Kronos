package dev.safixo.client.render.pipelines.terrain;

import dev.safixo.client.render.gfx.state.GlFogTracker;
import dev.safixo.client.render.gfx.util.StagingBuffer;
import dev.safixo.client.render.pipelines.terrain.meshing.MesherManager;
import dev.safixo.client.render.pipelines.terrain.shader.ExpFogProgram;
import dev.safixo.client.render.pipelines.terrain.shader.LinearFogProgram;
import dev.safixo.client.render.pipelines.terrain.shader.TerrainProgram;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.item.Item;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import org.lwjgl.input.Keyboard;
import dev.safixo.client.render.pipelines.terrain.cull.GraphCuller;
import dev.safixo.client.render.pipelines.terrain.cull.FrustumCuller;
import dev.safixo.client.util.data.CameraData;
import dev.safixo.client.render.pipelines.terrain.region.RegionManager;
import dev.safixo.client.render.pipelines.terrain.region.RegionRender;
import org.lwjgl.opengl.GL11;

import java.util.List;

public class WorldManager {
	private static final boolean DELETE_SHADERS = false;

	public static final int MAX_FULL_UPDATES = 7;
	public static final int MAX_UPDATES_TRIES = 64;
	public static final int MAX_TASK_CONCURRENTLY = 7;

	private static final Item DEBUG_ITEM = null;

	private LinearFogProgram linearFogProgram;
	private ExpFogProgram expFogProgram;

	private final MesherManager mesherManager = new MesherManager();
	private final SectionSet sectionSet = new SectionSet();
	private final RegionManager regionManager = new RegionManager();
	private final GraphCuller graphCuller = new GraphCuller();

	private World worldObj;
	private CameraData camera;

	private int renderDistance;
	private boolean graphUpdated;

	public int drawnSolidRenderers;

	private boolean terrainDirty;

	private static WorldManager INSTANCE;

	private WorldManager(WorldClient world) {
		INSTANCE = this;
		this.worldObj = world;
	}

	public static WorldManager getCurrentInstance() {
		if (INSTANCE == null) {
			INSTANCE = new WorldManager(Minecraft.getMinecraft().theWorld);
		}

		return INSTANCE;
	}

	public World getWorld() {
		return this.worldObj;
	}

	public CameraData getCamera() {
		return this.camera;
	}

	public GraphCuller getGraphCuller() {
		return this.graphCuller;
	}

	public static RegionManager getRegionManager() {
		return getCurrentInstance().regionManager;
	}

	public RegionRender getRegion(int sectionX, int sectionY, int sectionZ) {
		return this.regionManager.getRegion(sectionX, sectionY, sectionZ);
	}

	public int getRegionCount() {
		return this.regionManager.regionMap.getSize();
	}

	public long getVertexMemoryUsed() {
		return this.regionManager.getVertexMemoryUsed();
	}

	public long getVertexMemoryTotal() {
		return this.regionManager.getVertexMemoryTotal();
	}

	public long getIndexMemoryUsed() {
		return this.regionManager.getIndexMemoryUsed();
	}

	public long getIndexMemoryTotal() {
		return this.regionManager.getIndexMemoryTotal();
	}

	public void markDirty(int sectionX, int sectionY, int sectionZ) {
		if (sectionY < 0 || sectionY >= 16) {
			return;
		}

		this.sectionSet.markDirty(sectionX, sectionY, sectionZ);
		this.markDirty();
	}

	public void loadChunk(int sectionX, int sectionZ) {
		this.sectionSet.loadChunk(sectionX, sectionZ);
		this.markDirty();
	}

	public void unloadChunk(int sectionX, int sectionZ) {
		this.sectionSet.unloadChunk(sectionX, sectionZ);
		this.markDirty();
	}

	public static void freeInstance() {
		if (INSTANCE == null) {
			return;
		}
		INSTANCE.clearInstance();
	}

	private void clearInstance() {
		if (DELETE_SHADERS) {
			if (this.expFogProgram != null) {
				this.expFogProgram.delete();
				this.expFogProgram = null;
			}
			if (this.linearFogProgram != null) {
				this.linearFogProgram.delete();
				this.linearFogProgram = null;
			}
		}

		StagingBuffer.deleteInstance();

		this.terrainDirty = true;
		this.mesherManager.clear();
		this.regionManager.clear();
	}

	public boolean hasGraphUpdated() {
		return this.graphUpdated;
	}

	public void update(WorldClient world, int renderDistance, double cameraX, double cameraY, double cameraZ, boolean worldChanged, float partialTick) {
		CameraData camera = new CameraData(cameraX, cameraY, cameraZ, renderDistance);

		boolean shouldUpdateGraph = !camera.equals(this.camera) || this.terrainDirty;
		this.camera = camera;

		FrustumCuller.addFractToCamera(this.camera.fractX, this.camera.fractY, this.camera.fractZ);
		Profiler profiler = Minecraft.getMinecraft().mcProfiler;

		if (this.worldObj != world || this.renderDistance != renderDistance || worldChanged) {
			this.renderDistance = renderDistance;
			this.worldObj = world;
			worldChanged = true;
		}

		profiler.endStartSection("setup_sections");
		this.sectionSet.updateSet(this, camera, worldChanged);
		profiler.endStartSection("culling");

		this.graphCuller.clearTaskedIndices();
		Item playerItem = this.getHeldItem();

		// For debugging occ culling.
		//noinspection ConstantValue
		if ((playerItem != DEBUG_ITEM || DEBUG_ITEM == null) && shouldUpdateGraph) {
			this.sectionSet.clearVisibilityState(this.graphCuller.getCullerQueue());
			this.graphCuller.clearGraphIndices();

			this.graphCuller.resetRegionCounters(this.regionManager);
			this.graphCuller.updateRenderList(this, this.camera);
			this.graphCuller.iterateVisibleSections(this.sectionSet, this.camera);

			this.graphUpdated = true;
		} else {
			this.graphUpdated = false;
		}

		this.graphCuller.updateSectionsDynamically(this, this.sectionSet, camera);

		profiler.endStartSection("updatechunks");

		// If there isn't any chunk geometry updated and in the next frame there wasn't any
		// section/state update we can conserve the last terrain state.
		this.terrainDirty = false;

		this.regionManager.update(profiler, this.sectionSet, this.camera, renderDistance, worldChanged);
		this.mesherManager.queueRebuilds(profiler, this.graphCuller.getCullerQueue(), this, partialTick);

		profiler.endStartSection("translucency");

		this.regionManager.updateTranslucency(camera);

		profiler.endStartSection("ticking");
		@SuppressWarnings("unchecked")
		List<TileEntity> tileEntities = (List<TileEntity>) Minecraft.getMinecraft().renderGlobal.tileEntities;
		this.regionManager.iterateAllTileEntities(this.sectionSet, tileEntities);
		profiler.endStartSection("updatechunks");
	}

	private Item getHeldItem() {
		EntityClientPlayerMP playerLocal = Minecraft.getMinecraft().thePlayer;
		InventoryPlayer inventory = playerLocal.inventory;

		if (inventory != null && inventory.getCurrentItem() != null) {
			return inventory.getCurrentItem().getItem();
		}

		return null;
	}

	public void tryToUploadResults() {
		if (this.mesherManager.areImportantResultsScheduled()) {
			this.mesherManager.readAsyncResults(this);
		}
	}

	public SectionSet getSectionSet() {
		return this.sectionSet;
	}

	public void markDirty() {
		this.terrainDirty = true;
	}

	public void drawRenderPass(int renderPass) {
		// Disables fog when option is active.
		boolean noFog = false;
		boolean expFog = GlFogTracker.FOG_MODE == GL11.GL_EXP;
		boolean linearFog = GlFogTracker.FOG_MODE == GL11.GL_LINEAR;

		this.tryToUploadResults();

		TerrainProgram terrainShader;

		if (expFog && this.expFogProgram == null) {
			this.expFogProgram = new ExpFogProgram();
		} else if (linearFog && this.linearFogProgram == null) {
			this.linearFogProgram = new LinearFogProgram();
		}

		terrainShader = expFog ? this.expFogProgram : this.linearFogProgram;

		if (!this.lastEvent && Keyboard.getEventKey() == Keyboard.KEY_ADD) {
			terrainShader.compile();
		}

		this.lastEvent = Keyboard.getEventKey() == Keyboard.KEY_ADD;

		terrainShader.useProgram();
		terrainShader.setupUniforms(noFog);

		this.regionManager.drawAllRegions(this, terrainShader, this.camera, renderPass);
		terrainShader.disableProgram();
	}

	boolean lastEvent = false;

	static { // free 10mb
		Minecraft.memoryReserve = null;
	}
}
