package dev.safixo.client.render.pipelines.terrain.meshing.data;

import dev.safixo.client.render.vertex.writers.TerrainFormat;
import dev.safixo.client.util.Direction;
import org.joml.Vector3i;

public class FacingData {
	public byte dirX, dirY, dirZ;
	public byte aoX0, aoY0, aoZ0;
	public byte aoX1, aoY1, aoZ1;

	public long v0, v1, v2, v3;
	public int uv0, uv1, uv2, uv3;

	public FacingData() {}

	public void setQuadVerts(int ind, Vector3i verts) {
		if (ind == 0) {
			this.v0 = TerrainFormat.transformAddedPosition(verts.x, verts.y, verts.z);
		} else if (ind == 1) {
			this.v1 = TerrainFormat.transformAddedPosition(verts.x, verts.y, verts.z);
		} else if (ind == 2) {
			this.v2 = TerrainFormat.transformAddedPosition(verts.x, verts.y, verts.z);
		} else {
			this.v3 = TerrainFormat.transformAddedPosition(verts.x, verts.y, verts.z);
		}
	}

	public void processCornersDir(int aoCorner0, int aoCorner1, int dir) {
		this.aoX0 = Direction.x(aoCorner0);
		this.aoY0 = Direction.y(aoCorner0);
		this.aoZ0 = Direction.z(aoCorner0);

		this.aoX1 = Direction.x(aoCorner1);
		this.aoY1 = Direction.y(aoCorner1);
		this.aoZ1 = Direction.z(aoCorner1);

		this.dirX = Direction.x(dir);
		this.dirY = Direction.y(dir);
		this.dirZ = Direction.z(dir);
	}

	public void setTexInd(int x, int y, int z, int w) {
		this.uv0 = x;
		this.uv1 = y;
		this.uv2 = z;
		this.uv3 = w;
	}
}
