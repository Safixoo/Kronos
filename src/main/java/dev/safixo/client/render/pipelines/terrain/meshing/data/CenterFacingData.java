package dev.safixo.client.render.pipelines.terrain.meshing.data;

import dev.safixo.client.render.vertex.writers.TerrainFormat;
import org.joml.Vector3i;

import static dev.safixo.client.util.Direction.*;

public class CenterFacingData {
	public int dirPacked;
	public int aoCorner0Packed, aoCorner1Packed;

	public long v0, v1, v2, v3;
	public int uv0, uv1, uv2, uv3;

	public CenterFacingData() {}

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
		this.aoCorner0Packed = SectionCache.makeBlockIndex(x(aoCorner0), y(aoCorner0), z(aoCorner0));
		this.aoCorner1Packed = SectionCache.makeBlockIndex(x(aoCorner1), y(aoCorner1), z(aoCorner1));

		this.dirPacked = SectionCache.makeBlockIndex(x(dir), y(dir), z(dir));
	}

	public void setTexInd(int x, int y, int z, int w) {
		this.uv0 = x;
		this.uv1 = y;
		this.uv2 = z;
		this.uv3 = w;
	}
}
