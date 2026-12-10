package dev.safixo.client.render.pipelines.terrain.cull;

import dev.safixo.client.render.gfx.state.GlFogTracker;
import dev.safixo.client.render.pipelines.terrain.*;
import dev.safixo.client.render.pipelines.terrain.region.RegionConstants;
import dev.safixo.client.util.data.CameraData;
import dev.safixo.client.render.pipelines.terrain.region.RegionManager;
import dev.safixo.client.render.pipelines.terrain.region.RegionRender;
import dev.safixo.client.util.Direction;
import dev.safixo.client.util.MathExt;
import net.minecraft.tileentity.TileEntity;
import org.lwjgl.opengl.GL11;

import java.util.List;
import java.util.Random;

import static dev.safixo.client.render.pipelines.terrain.SectionFlags.*;

public class GraphCuller {
	private static final long[] INV_DIVS = new long[256];
	public static final int PRECISION_BITS = 28;
	public static final int MAX_PRECISION = 1 << PRECISION_BITS;

	public static final int MAX_GRID_FACTOR = 0xFFF;
	public static final int TOLERANCE = (int) (0.15f * MAX_GRID_FACTOR);

	static {
		for (int i = 0; i < 256; i++) {
			INV_DIVS[i] = (long) Math.ceil(MAX_PRECISION / (double) i);
		}
	}

	private final CullerQueue cullerQueue;
	private final Random random = new Random();

	public GraphCuller() {
		this.cullerQueue = new CullerQueue(12);
	}

	public void clearTaskedIndices() {
		this.cullerQueue.clearTasks();
	}

	public void clearGraphIndices() {
		this.cullerQueue.clearGraph();
	}

	public CullerQueue getCullerQueue() {
		return this.cullerQueue;
	}

	public void resetRegionCounters(RegionManager regionManager) {
		for (RegionRender render : regionManager.regionMap) {
			render.resetRenderIndex();
		}
	}

	/**
	 * Gets the first sections of the search, prepares the graph-search max distance and queues the first couple
	 * of sections to start the search afterward.
	 */
	public void updateRenderList(WorldManager manager, CameraData camera) {
		int cameraChunkX = camera.intX >> 4;
		int cameraChunkY = MathExt.clamp(camera.intY, 0, 255) >> 4;
		int cameraChunkZ = camera.intZ >> 4;

		SectionSet sectionSet = manager.getSectionSet();
		SectionRender origin = sectionSet.getSectionInstance(manager, cameraChunkX, cameraChunkY, cameraChunkZ);

		int radius = sectionSet.getRadius();
		int cameraIndex = sectionSet.getSectionIndex(cameraChunkX, cameraChunkY, cameraChunkZ);

		short[] visibilitySet = sectionSet.getVisibilitySet();
		visibilitySet[cameraIndex] = MAX_GRID_FACTOR;

		int diameter = radius * 2 + 1;
		this.traverseNeighbors(visibilitySet, cameraIndex, diameter, ~SectionFlags.getSolidFaces(origin.flags));

		if (SectionFlags.isDirty(origin.flags)) {
			this.cullerQueue.addToRebuildList(cameraIndex);
		}

		setupAxisVisibility(camera, sectionSet, cameraIndex, diameter);

		this.queueRenderTasks(origin, origin.flags);

		float fogDistance = getFogDistance(camera);
		int maxDistSquared = (int) MathExt.square(fogDistance + 1);

		this.cullerQueue.resize((int) Math.ceil(fogDistance / 16.0f));

		this.iterateGraph(sectionSet, camera.intX, camera.intY, camera.intZ, maxDistSquared);

		clearAxisVisibility(camera, sectionSet, cameraIndex, diameter);

		// just so the visibility info gets cleaned later.
		this.cullerQueue.addToGraph(cameraIndex);
	}

	private static void setupAxisVisibility(CameraData camera, SectionSet sectionSet, int cameraIndex, int renderDiameter) {
		int offsetX = 1;
		int offsetY = renderDiameter;
		int offsetZ = renderDiameter << 4;

		fillAxisVisibility(sectionSet, cameraIndex, offsetX, Direction.EAST, true);
		fillAxisVisibility(sectionSet, cameraIndex, offsetY, Direction.UP, true);
		fillAxisVisibility(sectionSet, cameraIndex, offsetZ, Direction.SOUTH, true);
	}

	private static void clearAxisVisibility(CameraData camera, SectionSet sectionSet, int cameraIndex, int renderDiameter) {
		int offsetX = 1;
		int offsetY = renderDiameter;
		int offsetZ = renderDiameter << 4;

		fillAxisVisibility(sectionSet, cameraIndex, offsetX, Direction.EAST, false);
		fillAxisVisibility(sectionSet, cameraIndex, offsetY, Direction.UP, false);
		fillAxisVisibility(sectionSet, cameraIndex, offsetZ, Direction.SOUTH, false);
	}

	private static void fillAxisVisibility(SectionSet sectionSet, int cameraIndex, int offset, int direction, boolean fill) {
		int radius = sectionSet.getRadius();
		short[] visSet = sectionSet.getVisibilitySet();
		byte[] cullData = sectionSet.getSections();

		int index = cameraIndex - offset;

		// Negative direction.
		for (int a = 1; a < radius; a++) {
			int faces = cullData[index];
			if (fill) {
				visSet[index] = (short) 0x8FFF;
			} else if (visSet[index] < 0) {
				visSet[index] = 0;
			}
			index -= offset;

			if (Direction.hasSet(~getSolidFaces(faces), Direction.opposite(direction))) {
				break;
			}
		}
		index = cameraIndex + offset;

		// Positive direction.
		for (int a = 1; a < radius; a++) {
			int faces = cullData[index];
			if (fill) {
				visSet[index] = (short) 0x8FFF;
			} else if (visSet[index] < 0) {
				visSet[index] = 0;
			}
			index += offset;

			if (Direction.hasSet(~getSolidFaces(faces), direction)) {
				break;
			}
		}
	}

	// Constant used for the equation to find the distance from the fog density where everything is seen
	// as occluded by the fog.
	private static final float LN_0 = (float) Math.log(1.0 / 255.0);

	public static float getFogDistance(CameraData camera) {
		float distance = 48.0F;

		if (GlFogTracker.FOG_MODE == GL11.GL_EXP) {
			distance = Math.max(distance, LN_0 / GlFogTracker.FOG_DENSITY);
		} else {
			distance = Math.max(distance, Math.min(GlFogTracker.FOG_END, camera.renderDistance << 4));
		}

		return distance;
	}

	/**
	 * Reads all the indices from the visible sections enqueued in the graph and write
	 * their relative region indices in the region to later be used for drawing.
	 */
	public void iterateVisibleSections(SectionSet sectionSet, CameraData camera) {
		RegionManager regionManager = WorldManager.getRegionManager();
		regionManager.saveIndexedRegions(sectionSet, camera);

		int radius = sectionSet.getRadius();
		int diameter = radius * 2 + 1;
		int magicConstant = (int) Math.ceil((1 << 20) / (double) diameter);

		int cameraChunkX = -radius + (camera.intX >> 4);
		int cameraChunkZ = -radius + (camera.intZ >> 4);

		for (int i = 0; i < this.cullerQueue.getRenderIndex(); i++) {
			int sectionIndex = this.cullerQueue.getRenderId(i);

			int sectionY = (sectionIndex * magicConstant) >> 20;
			int offsetX = sectionIndex - (sectionY * diameter);
			int offsetZ = sectionY >> 4;

			sectionY &= 15;

			int sectionX = offsetX + cameraChunkX;
			int sectionZ = offsetZ + cameraChunkZ;

			RegionRender region = regionManager.getRegionFromIndexed(sectionX, sectionY, sectionZ);

			if (region == null) {
				continue;
			}

			region.addToRenderList(RegionConstants.regionIndex(sectionX, sectionY, sectionZ));
		}
	}

	/**
	* To improve draw batching, some sections are marked dirty if their visible facings doesn't
	* equal the last ones, to not murder performance in a different way, only some are selected each frame.
	*/
	public void updateSectionsDynamically(WorldManager worldManager, SectionSet sectionSet, CameraData camera) {
		RegionManager regionManager = WorldManager.getRegionManager();
		regionManager.saveIndexedRegions(sectionSet, camera);

		int maxDirtyPerFrame = 1;
		int markedDirty = 0;

		int radius = sectionSet.getRadius();
		int diameter = radius * 2 + 1;
		int magicConstant = (int) Math.ceil((1 << 20) / (double) diameter);

		int cameraChunkX = -radius + (camera.intX >> 4);
		int cameraChunkZ = -radius + (camera.intZ >> 4);

		for (int i = 0; i < Math.min(this.cullerQueue.getRenderIndex(), 20); i++) {
			if (markedDirty >= maxDirtyPerFrame) { // for now max 1 section correction per frame.
				break;
			}

			int randomIndex = this.random.nextInt(this.cullerQueue.getRenderIndex());

			int sectionIndex = this.cullerQueue.getRenderId(randomIndex);
			int flags = sectionSet.getSection(sectionIndex);

			if (SectionFlags.isDirty(flags)) {
				continue;
			}

			int sectionY = (sectionIndex * magicConstant) >> 20;
			int offsetX = sectionIndex - (sectionY * diameter);
			int offsetZ = sectionY >> 4;

			sectionY &= 15;
			int sectionX = offsetX + cameraChunkX;
			int sectionZ = offsetZ + cameraChunkZ;

			RegionRender region = regionManager.getRegionFromIndexed(sectionX, sectionY, sectionZ);

			if (region == null) {
				continue;
			}

			int regionIndex = RegionConstants.regionIndex(sectionX, sectionY, sectionZ);
			int visibleFaces = RegionConstants.getSectionVisibleFaces(camera.intX, camera.intY, camera.intZ, sectionX, sectionY, sectionZ);

			if (region.getMeshedVisibleFaces(regionIndex) != visibleFaces) {
				this.cullerQueue.addToRebuildList(sectionIndex);
				markedDirty++;
			}
		}
	}

	/**
	 * Does a BFS traversal based off <a href="https://tomcc.github.io/2014/08/31/visibility-1.html">Advanced Cave Culling</a>
	 * by tomcc and the Sodium implementation, with many differences as it doesn't try to find connectivity 100% and uses some
	 * different ideas to avoid section queueing during the search.
	 */
	private void iterateGraph(SectionSet sectionSet, int playerX, int playerY, int playerZ, int maxDistSquared) {
		final byte[] sectionFlags = sectionSet.getSections();
		final short[] visSet = sectionSet.getVisibilitySet();
		final int[] graphQueue = this.cullerQueue.getGraphQueue();

		int radius = sectionSet.getRadius();
		int diameter = radius * 2 + 1;
		int readIndex = 0;

		int magicConstant = (int) Math.ceil((1 << 20) / (double) diameter);

		while (readIndex < this.cullerQueue.getGraphIndex()) {
			int sectionIndex = graphQueue[readIndex++];
			int flags = sectionFlags[sectionIndex] & 0xFF;

			// kind of ugly indexing but it works fine.
			int sectionY = (sectionIndex * magicConstant) >> 20;
			int offsetX = sectionIndex - (sectionY * diameter);
			int offsetZ = sectionY >> 4;

			sectionY &= 15;

			int diffSectX = offsetX - radius;
			int diffSectY = sectionY - (playerY >> 4);
			int diffSectZ = offsetZ - radius;

			int diffX = (diffSectX << 4) - (playerX & 15);
			int diffY = (diffSectY << 4) - (playerY & 15);
			int diffZ = (diffSectZ << 4) - (playerZ & 15);

			if (isSectionInvisible(
				visSet, flags, diffX, diffY, diffZ,
				diffSectX, diffSectY, diffSectZ,
				maxDistSquared, sectionIndex, diameter)) {
				continue;
			}

			this.queueRenderTasks(flags, sectionIndex);
			int directions = ~getSolidFaces(flags) & getOutwardDirections(diffSectX, diffSectY, diffSectZ);

			// The incoming direction isn't saved, so it can't directly use the angle to
			// restrict the direction bit-set, but in some cases like when traversable faces
			// are very narrowed down the angle trick can be useful.
			if (directions != 0b0 && (directions & getAngleVisibilityMask(diffX, diffY, diffZ)) != 0b0) {
				this.traverseNeighbors(visSet, sectionIndex, diameter, directions);
			}
		}
	}

	/**
	 * Calculates section visibility by various methods, using distance, frustum, ray-casts and
	 * grid visibility data.
	 */
	private static boolean isSectionInvisible(short[] visSet, int flags,
											  int diffX, int diffY, int diffZ,
											  int diffSectX, int diffSectY, int diffSectZ,
											  int maxDistSquared, int sectionIndex, int diameter) {
		int distance = getDistance(diffX, diffY, diffZ);

		if (distance > maxDistSquared || !FrustumCuller.withinFrustumBounds(diffX, diffY, diffZ)) {
			return true;
		}

		if (setGridFactor(visSet, sectionIndex, diameter, diffSectX, diffSectY, diffSectZ) < TOLERANCE) {
			return true;
		}

		return distance >= 70 * 70 && hasPassesNonEmpty(flags) &&
			rayNotVisible(visSet, sectionIndex, diameter, -diffX-8, -diffY-8, -diffZ-8);
	}

	/**
	 * Generates a mask to discard invariants inward directions early in the search.
	 */
	public static int getOutwardDirections(int diffSectX, int diffSectY, int diffSectZ) {
		int planes = 0;

		planes |= (diffSectX >> 31) & Direction.EAST_BIT  | (-diffSectX >> 31) & Direction.WEST_BIT;
		planes |= (diffSectY >> 31) & Direction.UP_BIT    | (-diffSectY >> 31) & Direction.DOWN_BIT;
		planes |= (diffSectZ >> 31) & Direction.SOUTH_BIT | (-diffSectZ >> 31) & Direction.NORTH_BIT;

		return planes ^ 0x3F;
	}

	/**
	 * For non-empty renderable sections that has been visited by the graph, their indices are saved in their respective
	 * region to later be rendered in order.
	 */
	private void queueRenderTasks(SectionRender section, int flags) {
		if (SectionFlags.hasPassesNonEmpty(flags)) {
			RegionRender region = section.region;
			region.addToRenderList(section.regionIndex);
		}
	}

	/**
	 * Based in the flag data and position relative to the camera, saves positions to be later
	 * retrieved and processed for region rendering and meshing.
	 */
	private void queueRenderTasks(int flags, int sectionIndex) {
		if (isDirty(flags)) {
			this.cullerQueue.addToRebuildList(sectionIndex);
		}

		if (hasPassesNonEmpty(flags)) {
			this.cullerQueue.addToRenderList(sectionIndex);
		}
	}

	/**
	 * Searches outwards from the player position for possible visitable sections, based of the occlusion from the section faces,
	 * skips visiting sections if they were already visited in the active frame.
	 */
	private void traverseNeighbors(short[] visSet, int sectionIndex, int renderDiameter, int directions) {
		int offsetX = 1;
		int offsetY = renderDiameter;
		int offsetZ = renderDiameter << 4;

		final int[] graphIndices = this.cullerQueue.getGraphQueue();

		int index = this.cullerQueue.getGraphIndex();
		short gridFactor = visSet[sectionIndex];

		if (Direction.hasSet(directions, Direction.DOWN) && visSet[sectionIndex - offsetY] <= 0) {
			graphIndices[index++] = sectionIndex - offsetY;
			visSet[sectionIndex - offsetY] = gridFactor;
		}

		if (Direction.hasSet(directions, Direction.UP) && visSet[sectionIndex + offsetY] <= 0) {
			graphIndices[index++] = sectionIndex + offsetY;
			visSet[sectionIndex + offsetY] = gridFactor;
		}

		if (Direction.hasSet(directions, Direction.NORTH) && visSet[sectionIndex - offsetZ] <= 0) {
			graphIndices[index++] = sectionIndex - offsetZ;
			visSet[sectionIndex - offsetZ] = gridFactor;
		}

		if (Direction.hasSet(directions, Direction.SOUTH) && visSet[sectionIndex + offsetZ] <= 0) {
			graphIndices[index++] = sectionIndex + offsetZ;
			visSet[sectionIndex + offsetZ] = gridFactor;
		}

		if (Direction.hasSet(directions, Direction.WEST) && visSet[sectionIndex - offsetX] <= 0) {
			graphIndices[index++] = sectionIndex - offsetX;
			visSet[sectionIndex - offsetX] = gridFactor;
		}

		if (Direction.hasSet(directions, Direction.EAST) && visSet[sectionIndex + offsetX] <= 0) {
			graphIndices[index++] = sectionIndex + offsetX;
			visSet[sectionIndex + offsetX] = gridFactor;
		}

		this.cullerQueue.setGraphIndex(index);
	}

	// Sodium 0.6 (Polyform Shield) code.
	private static int getAngleVisibilityMask(int diffX, int diffY, int diffZ) {
		int dx = Math.abs(diffX + 8);
		int dy = Math.abs(diffY + 8);
		int dz = Math.abs(diffZ + 8);

		int angleOcclusionMask = 0;
		if (dx > dy + 36 || dz > dy + 36) {
			angleOcclusionMask |= 0b000011;
		}
		if (dx > dz + 36 || dy > dz + 36) {
			angleOcclusionMask |= 0b001100;
		}
		if (dy > dx + 36 || dz > dx + 36) {
			angleOcclusionMask |= 0b110000;
		}

		return ~angleOcclusionMask;
	}

	/**
	 * Uses the key idea from the article of <a href ="https://towardsdatascience.com/a-quick-and-clear-look-at-grid-based-visibility-bf63769fbc78">Grid Based Visibility</a>
	 * to determine the factor of grid visibility in 3D for the current visited section of the graph. It might not be perfectly
	 * optimized, but it helps a ton when there's a lot of occluders.
	 * @return Grid Visibility Factor
	 */
	private static short setGridFactor(short[] visSet, int sectionIndex, int renderDiameter, int diffX, int diffY, int diffZ) {
		if (visSet[sectionIndex] < 0) {
			return visSet[sectionIndex] = (short) MAX_GRID_FACTOR;
		}

		int gradInd = 0;

		int signX = MathExt.sign(diffX);
		int signY = MathExt.mulSign(renderDiameter, diffY);
		int signZ = MathExt.mulSign(renderDiameter << 4, diffZ);

		diffX = Math.abs(diffX);
		diffY = Math.abs(diffY);
		diffZ = Math.abs(diffZ);

		gradInd += diffX * (visSet[sectionIndex - signX] & MAX_GRID_FACTOR);
		gradInd += diffY * (visSet[sectionIndex - signY] & MAX_GRID_FACTOR);
		gradInd += diffZ * (visSet[sectionIndex - signZ] & MAX_GRID_FACTOR);

		return visSet[sectionIndex] = (short) (((gradInd * INV_DIVS[diffX + diffY + diffZ]) >> PRECISION_BITS) & 0xFFFF);
	}

	/**
	 * Squared Euclidean distance to the nearest section corner, which should return
	 * the nearest point in cases where an axis is not intersecting with the player.
	 */
	private static int  getDistance(int distX, int distY, int distZ) {
		distX += ((distX + 8) >>> 27); // ... >>> 31) << 4
		distY += ((distY + 8) >>> 27); // ... >>> 31) << 4
		distZ += ((distZ + 8) >>> 27); // ... >>> 31) << 4
		return MathExt.square(distX) + MathExt.square(distY) + MathExt.square(distZ);
	}

	private static final int MAX_SCALE = (1 << 25);

	/**
	 * Traces a ray from the section to the camera and tries to find obstruction in the way using the section
	 * current frame.
	 */
	private static boolean rayNotVisible(short[] visSet, int sectionIndex, int renderDiameter, int diffX, int diffY, int diffZ) {
		int tMaxX = MAX_SCALE / (Math.abs(diffX) | 1);
		int tMaxY = MAX_SCALE / (Math.abs(diffY) | 1);
		int tMaxZ = MAX_SCALE / (Math.abs(diffZ) | 1);

		int tDeltaX = tMaxX << 1;
		int tDeltaY = tMaxY << 1;
		int tDeltaZ = tMaxZ << 1;

		int signX = MathExt.sign(diffX);
		int signY = MathExt.mulSign(renderDiameter, diffY);
		int signZ = MathExt.mulSign(renderDiameter << 4, diffZ);

		int valid = 0;

		for (int i = 0; i < 7; i++) {
			if (tMaxX > tMaxY && tMaxZ > tMaxY) {
				sectionIndex += signY;
				tMaxY += tDeltaY;
			} else if (tMaxX < tMaxZ) {
				sectionIndex += signX;
				tMaxX += tDeltaX;
			} else {
				sectionIndex += signZ;
				tMaxZ += tDeltaZ;
			}

			int visFact = visSet[sectionIndex] & MAX_GRID_FACTOR;

			if (visFact < TOLERANCE && ++valid >= 4) {
				return true;
			}
		}

		return false;
	}
}
