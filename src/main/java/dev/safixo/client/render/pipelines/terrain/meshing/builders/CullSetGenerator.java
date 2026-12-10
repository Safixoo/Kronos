package dev.safixo.client.render.pipelines.terrain.meshing.builders;

import dev.safixo.client.render.pipelines.terrain.SectionRender;
import dev.safixo.client.render.pipelines.terrain.meshing.data.SectionCache;
import dev.safixo.client.util.Direction;
import dev.safixo.client.util.MeshDirection;
import dev.safixo.client.util.data.CameraData;
import dev.safixo.client.util.data.PrimitivesFlags;
import it.unimi.dsi.fastutil.shorts.ShortArrayList;

import java.util.Arrays;
import java.util.BitSet;

import static dev.safixo.client.util.Direction.*;

public class CullSetGenerator {
	private static final int RADIUS = 1;
	private static final int SIZE = 16 + (RADIUS * 2);

	private static final byte[] EDGES = new byte[16 * 16 * 16];

	private final short[] queue = new short[16 * 16 * 16];

	private final int[] visitable = new int[SIZE * SIZE];
	private final short[] checked = new short[16 * 16];

	private static final int X_MASK = 0xF;
	private static final int Z_MASK = 0xF << 4;
	private static final int Y_MASK = 0xF << 8;

	private int writeIndex;
	private int cullInfo;

	static {
		for (int x = 0; x < 16; x++) {
			for (int y = 0; y < 16; y++) {
				for (int z = 0; z < 16; z++) {
					int openFaces = 0;

					if (x == 0) {
						openFaces |= 1 << WEST;
					}
					if (x == 15) {
						openFaces |= 1 << EAST;
					}

					if (y == 0) {
						openFaces |= 1 << DOWN;
					}
					if (y == 15) {
						openFaces |= 1 << UP;
					}

					if (z == 0) {
						openFaces |= 1 << NORTH;
					}
					if (z == 15) {
						openFaces |= 1 << SOUTH;
					}

					EDGES[pack(x, y, z)] = (byte) openFaces;
				}
			}
		}
	}

	private void handlePlayerPosition(SectionCache cache, SectionRender section, CameraData camera) {
		int cameraChunkX = camera.intX >> 4, cameraChunkY = camera.intY >> 4, cameraChunkZ = camera.intZ >> 4;
		int sectionX = section.blockX >> 4, sectionY = section.blockY >> 4, sectionZ = section.blockZ >> 4;
		boolean inside = cameraChunkX == sectionX && cameraChunkY == sectionY && cameraChunkZ == sectionZ;

		if (inside && !isChecked(this.checked, camera.intX & 15, camera.intY & 15, camera.intZ & 15) && !isSolid(cache, pack(camera.intX & 15, camera.intY & 15, camera.intZ & 15))) {
			short packed = pack(camera.intX & 15, camera.intY & 15, camera.intZ & 15);

			this.queue[this.writeIndex++] = packed;
			setChecked(this.checked, packed);
			setVisited(this.visitable, camera.intX & 15, camera.intY & 15, camera.intZ & 15);
		}
	}

	public void floodFillSection(SectionCache cache, SectionRender section, CameraData camera) {
		this.writeIndex = 0;

		Arrays.fill(this.checked, (short) 0b0);
		Arrays.fill(this.visitable, (short) 0b0);

		this.handlePlayerPosition(cache, section, camera);
		this.visitStartingEdges(cache, section);

		int readIndex = 0;
		int openFaces = 0;

		final short[] queue = this.queue;
		final short[] checked = this.checked;

		while (readIndex < this.writeIndex) {
			int curPos = queue[readIndex++];

			int x = (curPos >>> 0) & 0xF;
			int z = (curPos >>> 4) & 0xF;
			int y = (curPos >>> 8);
			setVisited(this.visitable, x, y, z);

			if ((curPos & X_MASK) == X_MASK) {
				openFaces |= 1 << EAST;
			} else {
				this.tryToVisit(cache, queue, checked, curPos + pack(1, 0, 0));
			}

			if ((curPos & X_MASK) == 0) {
				openFaces |= 1 << WEST;
			} else {
				this.tryToVisit(cache, queue, checked, curPos - pack(1, 0, 0));
			}

			if ((curPos & Y_MASK) == Y_MASK) {
				openFaces |= 1 << UP;
			} else {
				this.tryToVisit(cache, queue, checked, curPos + pack(0, 1, 0));
			}

			if ((curPos & Y_MASK) == 0) {
				openFaces |= 1 << DOWN;
			} else {
				this.tryToVisit(cache, queue, checked, curPos - pack(0, 1, 0));
			}

			if ((curPos & Z_MASK) == Z_MASK) {
				openFaces |= 1 << SOUTH;
			} else {
				this.tryToVisit(cache, queue, checked, curPos + pack(0, 0, 1));
			}

			if ((curPos & Z_MASK) == 0) {
				openFaces |= 1 << NORTH;
			} else {
				this.tryToVisit(cache, queue, checked, curPos - pack(0, 0, 1));
			}
		}

		this.cullInfo = openFaces ^ 0x3F;
	}

	public int getSectionCullMask() {
		return this.cullInfo;
	}

	public int getBlockCullMask(int localX, int localY, int localZ) {
		int cullMask = 0;

		if ((this.checked[localY << 4 | localZ] & (1 << localX)) == 0) {
			return 0b0;
		}

		int x = localX + RADIUS;
		int y = localY + RADIUS;
		int z = localZ + RADIUS;

		int arrayIndex = arrayIndex(x, y, z);
		int bitIndex = 1 << bitIndex(x, y, z);

		int[] visited = this.visitable;

		cullMask |= (visited[arrayIndex + SIZE] & bitIndex) != 0 ? 1 << MeshDirection.YP : 0;
		cullMask |= (visited[arrayIndex - SIZE] & bitIndex) != 0 ? 1 << MeshDirection.YN : 0;

		cullMask |= (visited[arrayIndex + 1] & bitIndex) != 0 ? 1 << MeshDirection.ZP : 0;
		cullMask |= (visited[arrayIndex - 1] & bitIndex) != 0 ? 1 << MeshDirection.ZN : 0;

		cullMask |= (visited[arrayIndex] & (bitIndex << 1)) != 0 ? 1 << MeshDirection.XP : 0;
		cullMask |= (visited[arrayIndex] & (bitIndex >> 1)) != 0 ? 1 << MeshDirection.XN : 0;

		return cullMask;
	}

	public void visitStartingEdges(SectionCache cache, SectionRender section) {
		int bX = section.blockX;
		int bY = section.blockY;
		int bZ = section.blockZ;

		int[] visited = this.visitable;
		short[] checked = this.checked;
		short[] queue = this.queue;

		// +Y -Y
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				boolean solidYP = isSolid(cache, bX + x, bY + 16, bZ + z);
				boolean solidYN = isSolid(cache, bX + x, bY - 1, bZ + z);

				if (!isVisited(visited, x, 15, z) && !solidYP) {
					if (!isSolid(cache, bX + x, bY + 15, bZ + z)) {
						queue[this.writeIndex++] = pack(x, 15, z);
						setVisited(visited, x, 15, z);
					}
					setChecked(checked, pack(x, 15, z));
				}

				if (!isVisited(visited, x, 0, z) && !solidYN) {
					if (!isSolid(cache, bX + x, bY + 0, bZ + z)) {
						queue[this.writeIndex++] = pack(x, 0, z);
						setVisited(visited, x, 0, z);
					}
					setChecked(checked, pack(x, 0, z));
				}

				if (!solidYP) setVisited(visited, x, 16, z);
				if (!solidYN) setVisited(visited, x, -1, z);
			}
		}

		// +X -X
		for (int y = 0; y < 16; y++) {
			for (int z = 0; z < 16; z++) {
				boolean solidXP = isSolid(cache, bX + 16, bY + y, bZ + z);
				boolean solidXN = isSolid(cache, bX - 1, bY + y, bZ + z);

				if (!isVisited(visited, 15, y, z) && !solidXP) {
					if (!isSolid(cache, bX + 15, bY + y, bZ + z)) {
						queue[this.writeIndex++] = pack(15, y, z);
						setVisited(visited, 15, y, z);
					}
					setChecked(checked, pack(15, y, z));
				}

				if (!isVisited(visited, 0, y, z) && !solidXN) {
					if (!isSolid(cache, bX + 0, bY + y, bZ + z)) {
						queue[this.writeIndex++] = pack(0, y, z);
						setVisited(visited, 0, y, z);
					}
					setChecked(checked, pack(0, y, z));
				}

				if (!solidXP) setVisited(visited, 16, y, z);
				if (!solidXN) setVisited(visited, -1, y, z);
			}
		}

		// +Z -Z
		for (int y = 0; y < 16; y++) {
			for (int x = 0; x < 16; x++) {
				boolean solidZP = isSolid(cache, bX + x, bY + y, bZ + 16);
				boolean solidZN = isSolid(cache, bX + x, bY + y, bZ - 1);

				if (!isVisited(visited, x, y, 15) && !solidZP) {
					if (!isSolid(cache, bX + x, bY + y, bZ + 15)) {
						queue[this.writeIndex++] = pack(x, y, 15);
						setVisited(visited, x, y, 15);
					}
					setChecked(checked, pack(x, y, 15));
				}

				if (!isVisited(visited, x, y, 0) && !solidZN) {
					if (!isSolid(cache, bX + x, bY + y, bZ + 0)) {
						queue[this.writeIndex++] = pack(x, y, 0);
						setVisited(visited, x, y, 0);
					}
					setChecked(checked, pack(x, y, 0));
				}

				if (!solidZP) setVisited(visited, x, y, 16);
				if (!solidZN) setVisited(visited, x, y, -1);
			}
		}
	}

	private void tryToVisit(SectionCache cache, short[] queue, short[] checked, int packed) {
		if (isOrSetChecked(checked, packed)) {
			return;
		}
		if (!isSolid(cache, packed)) {
			queue[this.writeIndex++] = (short) packed;
		}
	}

	private static boolean isSolid(SectionCache cache, int blockX, int blockY, int blockZ) {
		return PrimitivesFlags.isFullBlock(cache.getBlockId(blockX, blockY, blockZ));
	}

	private static boolean isSolid(SectionCache cache, int position) {
		return PrimitivesFlags.isFullBlock(cache.getBlockIdCenter(position));
	}

	private static boolean isChecked(short[] array, int packed) {
		return (array[packed >>> 4] & (1 << (packed & 0xF))) != 0;
	}

	private static boolean isOrSetChecked(short[] array, int packed) {
		short bitIndex = (short) (1 << (packed & 0xF));
		int arrayIndex = packed >>> 4;

		if ((array[arrayIndex] & bitIndex) != 0) {
			return true;
		}

		array[arrayIndex] |= bitIndex;
		return false;
	}

	private static boolean isChecked(short[] array, int x, int y, int z) {
		return isChecked(array, pack(x, y, z));
	}

	private static void setChecked(short[] array, int packed) {
		array[packed >>> 4] |= (short) (1 << (packed & 0xF));
	}

	private static boolean isVisited(int[] array, int x, int y, int z) {
		x += RADIUS;
		y += RADIUS;
		z += RADIUS;

		return (array[arrayIndex(x, y, z)] & (1 << bitIndex(x, y, z))) != 0;
	}

	private static void setVisited(int[] array, int x, int y, int z) {
		array[arrayIndex(x, y, z) + arrayIndex(RADIUS, RADIUS, RADIUS)] |= 1 << (bitIndex(x, y, z) + RADIUS);
	}

	private static int arrayIndex(int x, int y, int z) {
		return z + y * SIZE;
	}

	private static int bitIndex(int x, int y, int z) {
		return x;
	}

	private static short pack(int x, int y, int z) {
		return (short) SectionCache.makeBlockIndex(x, y, z);
	}
}
