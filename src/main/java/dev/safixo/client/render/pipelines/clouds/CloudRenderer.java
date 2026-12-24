package dev.safixo.client.render.pipelines.clouds;

import dev.safixo.client.render.gfx.buffer.GlTextureBuffer;
import dev.safixo.client.render.gfx.state.GlFogTracker;
import dev.safixo.client.render.pipelines.terrain.cull.FrustumCuller;
import dev.safixo.client.util.ColorBGR8;
import dev.safixo.client.util.Direction;
import dev.safixo.client.util.MathExt;
import dev.safixo.client.render.vertex.VertexWriter;
import dev.safixo.client.render.vertex.DefaultVertexFormats;
import dev.safixo.client.util.data.PrimitivesFlags;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.resources.ReloadableResourceManager;
import net.minecraft.client.resources.Resource;
import net.minecraft.client.resources.ResourceManager;
import net.minecraft.client.resources.ResourceManagerReloadListener;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import org.lwjgl.opengl.*;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;

import static dev.safixo.client.render.vertex.writers.CloudFormat.*;

public class CloudRenderer implements ResourceManagerReloadListener {
	protected static final float LENGTH_Y_SHRINKER = 0.25F;
	public static final int MAX_CELL_DISTANCE = 54;

	private static final int CLOUD_QUAD_STRIDE = 8;
	private static final int CLOUD_VERTEX_STRIDE = CLOUD_QUAD_STRIDE / 4;

	public static final int CLOUD_WIDTH = 12;
	public static final int CLOUD_HEIGHT = 4;

	private static final int YN_MUL_COLOR = ColorBGR8.normToFactor(0.7F);
	private static final int X_MUL_COLOR = ColorBGR8.normToFactor(0.9F);
	private static final int Z_MUL_COLOR = ColorBGR8.normToFactor(0.8F);

	protected static final float CLOUD_ALPHA = 0.7F;

	private static final int XP = Direction.EAST;
	private static final int XN = Direction.WEST;
	private static final int ZP = Direction.SOUTH;
	private static final int ZN = Direction.NORTH;

	private static final int YN = Direction.DOWN;
	private static final int YP = Direction.UP;

	private static final int EMPTY_CLOUD = 0;
	private static final short[] CELL_XY_DATA = new short[MathExt.square(MAX_CELL_DISTANCE * 2 + 1)];
	private static final int[] MAX_DISTANCE_INDEX = new int[MAX_CELL_DISTANCE + 1];

	private static CloudRenderer instance;

	private final ResourceLocation cloudTexture = new ResourceLocation("textures/environment/clouds.png");
	private final int[] cloudColors = new int[256 * 256];

	private GlTextureBuffer textureBuffer;
	private CloudProgram shader;

	private final CloudVertexCache vertexCache = new CloudVertexCache();

	// Save a sorted array of indices that we can iterate to generate the perfectly sorted clouds, also ordered
	// with distance so the fog distance check simplifies to simply stop the iteration after some index.
	static {
		Arrays.fill(MAX_DISTANCE_INDEX, Integer.MIN_VALUE);
		ArrayList<Short> indices = new ArrayList<>();

		for (int cellX = -MAX_CELL_DISTANCE; cellX <= MAX_CELL_DISTANCE; cellX++) {
			for (int cellZ = -MAX_CELL_DISTANCE; cellZ <= MAX_CELL_DISTANCE; cellZ++) {
				indices.add((short) ((cellZ + MAX_CELL_DISTANCE) << 8 | (cellX + MAX_CELL_DISTANCE) & 0xFF));
			}
		}

		Short[] cellIndicesBoxed = indices.toArray(new Short[0]);
		Arrays.sort(cellIndicesBoxed, new ShortDistanceComp());

		for (int i = 0; i < indices.size(); i++) {
			short cellData = cellIndicesBoxed[i];

			CELL_XY_DATA[i] = cellData;
			int cellX = (cellData & 0xFF) - MAX_CELL_DISTANCE;
			int cellZ = (cellData >>> 8) - MAX_CELL_DISTANCE;

			int distance = Math.min(MAX_CELL_DISTANCE, (int) (0.25D + Math.sqrt(MathExt.square(cellX) + MathExt.square(cellZ))));
			MAX_DISTANCE_INDEX[distance] = Math.max(MAX_DISTANCE_INDEX[distance], i);
		}
	}

	private void setupRender(World world, ResourceManager manager, float partialTick, int distance, boolean inLiquid) {
		Vec3 cloudColor = world.getCloudColour(partialTick);

		float r = (float) cloudColor.xCoord;
		float g = (float) cloudColor.yCoord;
		float b = (float) cloudColor.zCoord;

		if (inLiquid) {
			r *= 0.1F;
			g *= 0.1F;
			b *= 0.1F;
		}

		VertexWriter writer = VertexWriter.GLOBAL;

		writer.reset();
		writer.setQuadReceiver(DefaultVertexFormats.CLOUD_FORMAT);

		if (this.textureBuffer == null) {
			this.textureBuffer = new GlTextureBuffer(1024 * 1024, GL15.GL_STATIC_DRAW, GL30.GL_RGBA16UI);

			GL13.glActiveTexture(GL13.GL_TEXTURE0 + CloudProgram.CLOUD_BUFFER_UNIT);
			GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, this.textureBuffer.getTextureId());
			GL13.glActiveTexture(GL13.GL_TEXTURE0);
		}

		if (this.shader == null) {
			((ReloadableResourceManager) manager).registerReloadListener(this);
			this.processCloudTexture(manager);
			this.shader = new CloudProgram();
		}

		this.shader.useProgram();
		this.shader.uploadUniforms(r, g, b, inLiquid ? 0.35F : 1.0F, distance);
	}

	private void clearState(VertexWriter writer) {
		writer.reset();
		this.shader.disableProgram();
	}

	private static int getCloudTickCounter(RenderGlobal renderGlobal) {
		return renderGlobal.cloudTickCounter;
	}

	public static void renderCloudsFancy(float partialTick) {
		if (instance == null) {
			instance = new CloudRenderer();
		}

		instance.renderClouds(partialTick);
	}

	private static int getCellDistance(int renderDistance) {
		int cellDistance = Math.max((int) Math.ceil(GlFogTracker.FOG_END / CLOUD_WIDTH), (renderDistance * 16) / CLOUD_WIDTH);
		return Math.min(cellDistance + 6, MAX_CELL_DISTANCE);
	}

	public void renderClouds(float partialTick) {
		Minecraft mc = Minecraft.getMinecraft();
		WorldClient world = mc.theWorld;

		Vec3 cameraPosition = ActiveRenderInfo.projectViewFromEntity(mc.renderViewEntity, partialTick);

		int cameraBlockId = ActiveRenderInfo.getBlockIdAtEntityViewpoint(mc.theWorld, mc.renderViewEntity, partialTick);
		boolean inLiquid = PrimitivesFlags.MATERIAL[cameraBlockId].isLiquid();

		int cellDistance = getCellDistance(MathExt.getCanonicalRenderDistance(mc.gameSettings));

		// Prepare for rendering the clouds.
		this.setupRender(world, mc.getResourceManager(), partialTick, cellDistance, inLiquid);

		EntityLivingBase player = mc.renderViewEntity;
		float playerX = (float) MathExt.lerp(player.lastTickPosX, player.posX, partialTick);
		float playerY = (float) MathExt.lerp(player.lastTickPosY, player.posY, partialTick);
		float playerZ = (float) MathExt.lerp(player.lastTickPosZ, player.posZ, partialTick);

		float cloudHeight = world.provider.getCloudHeight();
		float relPlayerCloudY = cloudHeight - playerY + 0.33F;
		float relCameraCloudY = cloudHeight - (float) cameraPosition.yCoord + 0.33F;

		// Makes distance Y culling effective.
		cellDistance = (int) Math.ceil(Math.sqrt((MathExt.square(cellDistance) - MathExt.square(LENGTH_Y_SHRINKER * (relPlayerCloudY / CLOUD_WIDTH)))));

		int cloudTickCounter = getCloudTickCounter(mc.renderGlobal);
		double tickPosition = cloudTickCounter + partialTick;

		double playerCellX = MathExt.floorMod((playerX + tickPosition * 0.03F) / CLOUD_WIDTH, 2048);
		double playerCellZ = MathExt.floorMod(((playerZ + 3.96F) / CLOUD_WIDTH), 2048);
		int playerFloorX = MathExt.floor(playerCellX);
		int playerFloorZ = MathExt.floor(playerCellZ);
		float playerFracX = (float) (playerCellX - playerFloorX);
		float playerFracZ = (float) (playerCellZ - playerFloorZ);

		double cameraCellX = MathExt.floorMod((cameraPosition.xCoord + tickPosition * 0.03F) / CLOUD_WIDTH, 2048);
		double cameraCellZ = MathExt.floorMod(((cameraPosition.zCoord + 3.96F) / CLOUD_WIDTH), 2048);
		int cameraFloorX = MathExt.floor(cameraCellX);
		int cameraFloorZ = MathExt.floor(cameraCellZ);
		float cameraFracX = (float) (cameraCellX - cameraFloorX);
		float cameraFracZ = (float) (cameraCellZ - cameraFloorZ);

		VertexWriter writer = VertexWriter.GLOBAL;
		FrustumCuller.prepareCloudFrustum(cameraFracX, relCameraCloudY, cameraFracZ);

		int insideIndex = getInsideIndex(relCameraCloudY);

		this.shader.setPlayerCell(playerFloorX - MAX_CELL_DISTANCE, playerFloorZ - MAX_CELL_DISTANCE);

		if (!this.vertexCache.fillPositionInfo(cameraFracX, relCameraCloudY, cameraFracZ, playerFloorX, playerFloorZ, cameraFloorX, cameraFloorZ) ||
			!this.vertexCache.fillRenderInfo(cellDistance, insideIndex)) {

			// Generate and write the clouds' geometry.
			this.buildGeometry(writer, cellDistance, cameraFracX, cameraFracZ, playerFloorX, playerFloorZ, cameraFloorX, cameraFloorZ, relCameraCloudY, insideIndex);
			this.vertexCache.setVertices(writer.getVertices());

			// Upload the geometry.
			this.textureBuffer.bufferData(writer.getNioPtr(), 0, writer.getOffset());
		}

		// Draw the clouds.
		this.drawClouds(this.vertexCache.getVertices(), playerFracX, relPlayerCloudY, playerFracZ);

		// Clear the state.
		this.clearState(writer);
	}

	private static int getInsideIndex(float cloudCameraY) {
		boolean insideClouds = (-cloudCameraY >= -EPSILON) && (-cloudCameraY <= CLOUD_HEIGHT + EPSILON);

		if (!insideClouds) {
			return -1;
		}

		return MAX_DISTANCE_INDEX[1];
	}

	private void drawClouds(int vertices, float worldFracX, float viewY, float worldFracZ) {
		GL11.glDisable(GL11.GL_ALPHA_TEST);
		GL11.glEnable(GL11.GL_BLEND);
		GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);

		this.shader.setOffset(-worldFracX - MAX_CELL_DISTANCE, viewY, -worldFracZ - MAX_CELL_DISTANCE);
		GL11.glDrawArrays(GL11.GL_QUADS, 0, vertices);

		GL11.glDisable(GL11.GL_BLEND);
		GL11.glEnable(GL11.GL_ALPHA_TEST);
	}

	private static final float EPSILON = 2E-1F;

	// Meshes a colored voxel for each cell/texel of the cloud texture, in contrast Vanilla generates a giant
	// tessellated mesh that covers all the texture in a way that only knowing the texture size it can
	// generate a 3D model of the texture without having info of the texture data (just like item rendering).
	private void buildGeometry(VertexWriter writer, int cellDistance,
									  float cameraFracX, float cameraFracZ, int playerX, int playerZ,
									  int cameraX, int cameraZ, float relCloudY, int insideCellIndex) {
		writer.ensureCapacity(CLOUD_VERTEX_STRIDE * 32768);

		int maxIteration = MAX_DISTANCE_INDEX[cellDistance];

		// Makes visibility tests camera position dependant instead of player position based.
		int cloudDiffX = MathExt.floorDiv(cameraX - playerX, CLOUD_WIDTH);
		int cloudDiffZ = MathExt.floorDiv(cameraZ - playerZ, CLOUD_WIDTH);

		int startX = (cameraFracX < 0.5f ? 0 : 1) + MAX_CELL_DISTANCE + cloudDiffX;
		int startZ = (cameraFracZ < 0.5f ? 0 : 1) + MAX_CELL_DISTANCE + cloudDiffZ;

		playerX -= MAX_CELL_DISTANCE;
		playerZ -= MAX_CELL_DISTANCE;

		long verticalFacing = packFacing(relCloudY < -1 ? YP : YN);
		int factor = relCloudY < -1 ? 256 : YN_MUL_COLOR;

		long ptr = writer.getPtr() + writer.getOffset();

		for (int i = 0; i <= maxIteration; i++) {
			int cellData = CELL_XY_DATA[i] & 0xFFFF;

			int cellX = cellData & 0xFF;
			int cellZ = cellData >>> 8;

			int texU = (cellX + playerX) & 0xFF;
			int texV = (cellZ + playerZ) & 0xFF;

			int info = this.getCloudInfo(texU, texV);

			// If the cloud texture is empty or is outside the frustum bounds, skip cell.
			if (info == EMPTY_CLOUD) {
				continue;
			}

			int visibleMask = info >>> 24;
			long cellVertex = packCell(cellX, cellZ);
			long color = packColor(info);

			if (cellX < startX) { // back-face cull check
				if ((visibleMask & (1 << XP)) != 0) {
					writeCloudQuad(ptr, cellVertex | mulColor(color, X_MUL_COLOR) | packFacing(XP)); ptr += CLOUD_QUAD_STRIDE;
				}
			} else if ((visibleMask & (1 << XN)) != 0) {
				writeCloudQuad(ptr, cellVertex | mulColor(color, X_MUL_COLOR) | packFacing(XN)); ptr += CLOUD_QUAD_STRIDE;
			}

			if (cellZ < startZ) { // back-face cull check
				if ((visibleMask & (1 << ZP)) != 0) {
					writeCloudQuad(ptr, cellVertex | mulColor(color, Z_MUL_COLOR) | packFacing(ZP)); ptr += CLOUD_QUAD_STRIDE;
				}
			} else if ((visibleMask & (1 << ZN)) != 0) {
				writeCloudQuad(ptr, cellVertex | mulColor(color, Z_MUL_COLOR) | packFacing(ZN)); ptr += CLOUD_QUAD_STRIDE;
			}

			// Treat as either over or below the clouds.
			writeCloudQuad(ptr, cellVertex | mulColor(color, factor) | verticalFacing); ptr += CLOUD_QUAD_STRIDE;

			// If were inside a cloud, build its interior geometry.
//			if (i <= insideCellIndex) {
//				ptr += buildCenterCells(ptr, playerX, playerZ, relCloudY, i);
//			}
		}

		writer.offset = (int) (ptr - writer.getPtr());
		writer.vertices = writer.offset / CLOUD_VERTEX_STRIDE;
	}

	// Generates all inside faces in a way that they don't get discarded by gl back-face culling, also some extra bottom
	// and top faces for the inside cells.
	private long buildCenterCells(long ptr, int worldFloorX, int worldFloorZ, float viewY, int index) {
		int cellData = CELL_XY_DATA[index];

		int cellX = cellData >>> 8;
		int cellZ = cellData & 0xFF;

		int width = (cellX + worldFloorX) & 0xFF;
		int height = (cellZ + worldFloorZ) & 0xFF;
		int color = this.getCloudInfo(width, height);

		if (color == EMPTY_CLOUD) {
			return 0L;
		}

		long cellVertex = formatPosition(cellX, 0, cellZ);
		color &= 0xFFFFFF;

		// +Y Face.
		long vertexYP = cellVertex | packColor(color);
		writeCloudVertex(ptr, vertexYP + formatPosition(0, 1, 0)); ptr += CLOUD_VERTEX_STRIDE;
		writeCloudVertex(ptr, vertexYP + formatPosition(1, 1, 0)); ptr += CLOUD_VERTEX_STRIDE;
		writeCloudVertex(ptr, vertexYP + formatPosition(1, 1, 1)); ptr += CLOUD_VERTEX_STRIDE;
		writeCloudVertex(ptr, vertexYP + formatPosition(0, 1, 1)); ptr += CLOUD_VERTEX_STRIDE;
		// -Y Face.
		long vertexYN = cellVertex | packColor(ColorBGR8.mulColor(color, YN_MUL_COLOR));
		writeCloudVertex(ptr, vertexYN + formatPosition(0, 0, 1)); ptr += CLOUD_VERTEX_STRIDE;
		writeCloudVertex(ptr, vertexYN + formatPosition(1, 0, 1)); ptr += CLOUD_VERTEX_STRIDE;
		writeCloudVertex(ptr, vertexYN + formatPosition(1, 0, 0)); ptr += CLOUD_VERTEX_STRIDE;
		writeCloudVertex(ptr, vertexYN + formatPosition(0, 0, 0)); ptr += CLOUD_VERTEX_STRIDE;

		long vertexZ = cellVertex | packColor(ColorBGR8.mulColor(color, Z_MUL_COLOR));
		// -Z Face
		writeCloudVertex(ptr, vertexZ + formatPosition(0, 0, 0)); ptr += CLOUD_VERTEX_STRIDE;
		writeCloudVertex(ptr, vertexZ + formatPosition(1, 0, 0)); ptr += CLOUD_VERTEX_STRIDE;
		writeCloudVertex(ptr, vertexZ + formatPosition(1, 1, 0)); ptr += CLOUD_VERTEX_STRIDE;
		writeCloudVertex(ptr, vertexZ + formatPosition(0, 1, 0)); ptr += CLOUD_VERTEX_STRIDE;
		// +Z Face
		writeCloudVertex(ptr, vertexZ + formatPosition(0, 1, 1)); ptr += CLOUD_VERTEX_STRIDE;
		writeCloudVertex(ptr, vertexZ + formatPosition(1, 1, 1)); ptr += CLOUD_VERTEX_STRIDE;
		writeCloudVertex(ptr, vertexZ + formatPosition(1, 0, 1)); ptr += CLOUD_VERTEX_STRIDE;
		writeCloudVertex(ptr, vertexZ + formatPosition(0, 0, 1)); ptr += CLOUD_VERTEX_STRIDE;

		long vertexX = cellVertex | packColor(ColorBGR8.mulColor(color, X_MUL_COLOR));
		// +X Face
		writeCloudVertex(ptr, vertexX + formatPosition(1, 0, 1)); ptr += CLOUD_VERTEX_STRIDE;
		writeCloudVertex(ptr, vertexX + formatPosition(1, 1, 1)); ptr += CLOUD_VERTEX_STRIDE;
		writeCloudVertex(ptr, vertexX + formatPosition(1, 1, 0)); ptr += CLOUD_VERTEX_STRIDE;
		writeCloudVertex(ptr, vertexX + formatPosition(1, 0, 0)); ptr += CLOUD_VERTEX_STRIDE;
		// -X Face
		writeCloudVertex(ptr, vertexX + formatPosition(0, 0, 0)); ptr += CLOUD_VERTEX_STRIDE;
		writeCloudVertex(ptr, vertexX + formatPosition(0, 1, 0)); ptr += CLOUD_VERTEX_STRIDE;
		writeCloudVertex(ptr, vertexX + formatPosition(0, 1, 1)); ptr += CLOUD_VERTEX_STRIDE;
		writeCloudVertex(ptr, vertexX + formatPosition(0, 0, 1)); ptr += CLOUD_VERTEX_STRIDE;

		if (!(viewY < -1)) {
			long vertex = cellVertex | packColor(color);
			writeCloudVertex(ptr, vertex + formatPosition(0, 1, 1)); ptr += CLOUD_VERTEX_STRIDE;
			writeCloudVertex(ptr, vertex + formatPosition(1, 1, 1)); ptr += CLOUD_VERTEX_STRIDE;
			writeCloudVertex(ptr, vertex + formatPosition(1, 1, 0)); ptr += CLOUD_VERTEX_STRIDE;
			writeCloudVertex(ptr, vertex + formatPosition(0, 1, 0));
		} else {
			long vertex = cellVertex | packColor(ColorBGR8.mulColor(color, YN_MUL_COLOR));
			writeCloudVertex(ptr, vertex); ptr += CLOUD_VERTEX_STRIDE;
			writeCloudVertex(ptr, vertex + formatPosition(1, 0, 0)); ptr += CLOUD_VERTEX_STRIDE;
			writeCloudVertex(ptr, vertex + formatPosition(1, 0, 1)); ptr += CLOUD_VERTEX_STRIDE;
			writeCloudVertex(ptr, vertex + formatPosition(0, 0, 1));
		}

		return (CLOUD_VERTEX_STRIDE * 4L) * 7L;
	}

	private static int getCloudIndex(int x, int y) {
		return x << 8 | y;
	}

	private int getCloudInfo(int x, int y) {
		return this.cloudColors[getCloudIndex(x, y)];
	}

	private void processCloudTexture(ResourceManager manager) {
		Resource resource = manager.getResource(this.cloudTexture);
		InputStream inputStream = resource.getInputStream();
		BufferedImage texture;

		try {
			texture = ImageIO.read(inputStream);
		} catch (IOException e) {
			throw new RuntimeException(e);
		}

		if (texture.getWidth() != 256 || texture.getHeight() != 256) {
			throw new RuntimeException("Cloud texture isn't 256x256!, width: " + texture.getWidth() + ", height: " + texture.getHeight());
		}

		int alphaThreshold = 100;

		for (int w = 0; w < 256; w++) {
			for (int h = 0; h < 256; h++) {
				int index = getCloudIndex(w, h);

				int color = texture.getRGB(w, h);
				int alpha = color >>> 24;

				if (alpha < alphaThreshold) {
					this.cloudColors[index] = EMPTY_CLOUD;
					continue;
				}

				int visibleBits = Direction.UP_BIT | Direction.DOWN_BIT;

				for (int dir = Direction.NORTH; dir < Direction.COUNT; dir++) {
					int x = Direction.x(dir) + w;
					int z = Direction.z(dir) + h;

					int neighborColor = texture.getRGB(x & 0xFF, z & 0xFF);
					int neighborAlpha = neighborColor >>> 24;

					visibleBits |= neighborAlpha < alphaThreshold ? (1 << dir) : 0;
				}

				this.cloudColors[index] = color & 0xFFFFFF | visibleBits << 24;
			}
		}
	}

	@Override
	public void onResourceManagerReload(ResourceManager manager) {
		this.processCloudTexture(manager);
	}

	private static class ShortDistanceComp implements Comparator<Short> {
		@Override
		public int compare(Short o0, Short o1) {
			int cellX0 = (o0 & 0xFF) - MAX_CELL_DISTANCE;
			int cellZ0 = (o0 >>> 8) - MAX_CELL_DISTANCE;

			int cellX1 = (o1 & 0xFF) - MAX_CELL_DISTANCE;
			int cellZ1 = (o1 >>> 8) - MAX_CELL_DISTANCE;

			return Double.compare((MathExt.square(cellX0) + MathExt.square(cellZ0)), (MathExt.square(cellX1) + MathExt.square(cellZ1)));
		}
	}

	private static class CloudVertexCache {
		private float fracX, viewY, fracZ;

		private int cloudX, cloudZ;
		private int cloudCamX, cloudCamZ;

		private int cellDistance, insideIndex;
		private int vertices;

		public CloudVertexCache() {}

		public boolean fillPositionInfo(float fracX, float viewY, float fracZ, int cloudX, int cloudZ, int cloudCamX, int cloudCamZ) {
			if (this.fracX < 0.5 && !(fracX < 0.5) || this.fracZ < 0.5 && !(fracZ < 0.5)) {
				this.fracX = fracX;
				this.fracZ = fracZ;
				return false;
			}

			if (cloudCamX != this.cloudCamX || cloudCamZ != this.cloudCamZ) {
				this.cloudCamX = cloudCamX;
				this.cloudCamZ = cloudCamZ;
				return false;
			}

			if (cloudX != this.cloudX || cloudZ != this.cloudZ) {
				this.cloudX = cloudX;
				this.cloudZ = cloudZ;
				return false;
			}

			if (!(this.viewY < 1.0) && viewY < 1.0) {
				this.viewY = viewY;
				return false;
			}

			return true;
		}

		public boolean fillRenderInfo(int cellDistance, int insideIndex) {
			if (this.cellDistance == 0 || this.cellDistance != cellDistance) {
				this.cellDistance = cellDistance;
				return false;
			}

			if (this.insideIndex != insideIndex) {
				this.insideIndex = insideIndex;
				return false;
			}

			return true;
		}

		public void setVertices(int vertices) {
			this.vertices = vertices;
		}

		public int getVertices() {
			return this.vertices;
		}
	}
}
