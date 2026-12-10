package dev.safixo.client.render.pipelines.terrain.meshing.model.light.smooth;

import dev.safixo.client.render.pipelines.terrain.meshing.model.light.data.LightDataAccess;
import dev.safixo.client.util.Direction;
import org.joml.Vector3i;

import static dev.safixo.client.render.pipelines.terrain.meshing.model.ModelHelper.*;
import static dev.safixo.client.render.pipelines.terrain.meshing.model.light.data.ArrayLightDataCache.*;

class AoFacesData {
	private int flags = 0;

	public final int[] lm = new int[4 * 6 * 2];
	public final float[] ao = new float[4 * 6 * 2];

	public void reset() {
		this.flags = 0;
	}

	public boolean hasLightData(int index) {
		return (this.flags & (1 << index)) != 0;
	}

    public void initLightData(LightDataAccess cache, Vector3i pos, int direction, boolean offset, int index) {
        final int x = pos.x;
        final int y = pos.y;
        final int z = pos.z;

        final int adjX;
        final int adjY;
        final int adjZ;

        if (offset) {
            adjX = x + Direction.x(direction);
            adjY = y + Direction.y(direction);
            adjZ = z + Direction.z(direction);
        } else {
            adjX = x;
            adjY = y;
            adjZ = z;
        }

        final int adjWord = cache.get(adjX, adjY, adjZ);

        final int calm;

        if (offset && unpackFO(adjWord)) {
            final int originWord = cache.get(x, y, z);
            calm = getLightmap(originWord);
        } else {
            calm = getLightmap(adjWord);
        }

        final float caao = unpackUNormAO(adjWord);

		AoNeighborInfo ni = AoNeighborInfo.get(direction);

		final int e0 = cache.get(adjX + ni.f0x, adjY + ni.f0y, adjZ + ni.f0z);
        final int e0lm = Math.max(calm, getLightmap(e0));
        final float e0ao = unpackUNormAO(e0);
        final boolean e0op = unpackOP(e0);

		final int e1 = cache.get(adjX - ni.f0x, adjY - ni.f0y, adjZ - ni.f0z);
        final int e1lm = Math.max(calm, getLightmap(e1));
        final float e1ao = unpackUNormAO(e1);
        final boolean e1op = unpackOP(e1);

		final int e2 = cache.get(adjX + ni.f2x, adjY + ni.f2y, adjZ + ni.f2z);
        final int e2lm = getLightmap(e2);
        final float e2ao = unpackUNormAO(e2);
        final boolean e2op = unpackOP(e2);

		final int e3 = cache.get(adjX - ni.f2x, adjY - ni.f2y, adjZ - ni.f2z);
        final int e3lm = getLightmap(e3);
        final float e3ao = unpackUNormAO(e3);
        final boolean e3op = unpackOP(e3);

        // If neither edge of a corner is occluded, then use the light
        final int c0lm;
        final float c0ao;

        if (e2op && e0op) {
            c0lm = e0lm;
            c0ao = e0ao;
        } else {
			int d0 = cache.get(adjX + ni.f0x + ni.f2x, adjY + ni.f0y + ni.f2y, adjZ + ni.f0z + ni.f2z);
            c0lm = getLightmap(d0);
            c0ao = unpackUNormAO(d0);
        }

        final int c1lm;
        final float c1ao;

        if (e3op && e0op) {
            c1lm = e0lm;
            c1ao = e0ao;
        } else {
			int d1 = cache.get(adjX + ni.f0x - ni.f2x, adjY + ni.f0y - ni.f2y, adjZ + ni.f0z - ni.f2z);
            c1lm = getLightmap(d1);
            c1ao = unpackUNormAO(d1);
        }

        final int c2lm;
        final float c2ao;

        if (e2op && e1op) {
            // FIX: Use e1 instead of e0 to fix lighting errors in some directions
            c2lm = e1lm;
            c2ao = e1ao;
        } else {
			int d2 = cache.get(adjX - ni.f0x + ni.f2x, adjY - ni.f0y + ni.f2y, adjZ - ni.f0z + ni.f2z);
            c2lm = getLightmap(d2);
            c2ao = unpackUNormAO(d2);
        }

        final int c3lm;
        final float c3ao;

        if (e3op && e1op) {
            // FIX: Use e1 instead of e0 to fix lighting errors in some directions
            c3lm = e1lm;
            c3ao = e1ao;
        } else {
			int d3 = cache.get(adjX - ni.f0x - ni.f2x, adjY - ni.f0y - ni.f2y, adjZ - ni.f0z - ni.f2z);
            c3lm = getLightmap(d3);
            c3ao = unpackUNormAO(d3);
        }

        float[] ao = this.ao;
		ao[index + 0] = (e3ao + e0ao + c1ao + caao) * (0.25f / 2048.0f / 256.0f);
		ao[index + 1] = (e2ao + e0ao + c0ao + caao) * (0.25f / 2048.0f / 256.0f);
		ao[index + 2] = (e2ao + e1ao + c2ao + caao) * (0.25f / 2048.0f / 256.0f);
		ao[index + 3] = (e3ao + e1ao + c3ao + caao) * (0.25f / 2048.0f / 256.0f);

        int[] cb = this.lm;
        cb[index + 0] = max(e3lm, e0lm, c1lm);
        cb[index + 1] = max(e2lm, e0lm, c0lm);
        cb[index + 2] = max(e2lm, e1lm, c2lm);
        cb[index + 3] = max(e3lm, e1lm, c3lm);

        this.flags |= 1 << index;
    }

	public static int weightedMean(AoFacesData outFace, AoFacesData in, int in0, float w0, int in1, float w1, int out) {
		outFace.ao[out + 0] = in.ao[in0 + 0] * w0 + in.ao[in1 + 0] * w1;
		outFace.ao[out + 1] = in.ao[in0 + 1] * w0 + in.ao[in1 + 1] * w1;
		outFace.ao[out + 2] = in.ao[in0 + 2] * w0 + in.ao[in1 + 2] * w1;
		outFace.ao[out + 3] = in.ao[in0 + 3] * w0 + in.ao[in1 + 3] * w1;

		int w0u = quanitize(w0), w1u = quanitize(w1);

		outFace.lm[out + 0] = ((in.lm[in0 + 0] * w0u + in.lm[in1 + 0] * w1u) >>> 8) & 0x00FF_00FF;
		outFace.lm[out + 1] = ((in.lm[in0 + 1] * w0u + in.lm[in1 + 1] * w1u) >>> 8) & 0x00FF_00FF;
		outFace.lm[out + 2] = ((in.lm[in0 + 2] * w0u + in.lm[in1 + 2] * w1u) >>> 8) & 0x00FF_00FF;
		outFace.lm[out + 3] = ((in.lm[in0 + 3] * w0u + in.lm[in1 + 3] * w1u) >>> 8) & 0x00FF_00FF;

		return out;
	}

	private static int quanitize(float w) {
		return (int) (w * 256.0F);
	}

	public double getBlendedLightMap(float[] w, int index) {
		double t0 = this.lm[index + 0] * w[0];
		double t1 = this.lm[index + 1] * w[1];
		double t2 = this.lm[index + 2] * w[2];
		double t3 = this.lm[index + 3] * w[3];

		return t0 + t1 + t2 + t3;
	}

	public float getBlendedSkyLight(float[] w, int index) {
		float t0 = (this.lm[index + 0] >>> 16) * w[0];
		float t1 = (this.lm[index + 1] >>> 16) * w[1];
		float t2 = (this.lm[index + 2] >>> 16) * w[2];
		float t3 = (this.lm[index + 3] >>> 16) * w[3];

		return t0 + t1 + t2 + t3;
	}

	public float getBlendedBlockLight(float[] w, int index) {
		float t0 = (this.lm[index + 0] & 0xFF) * w[0];
		float t1 = (this.lm[index + 1] & 0xFF) * w[1];
		float t2 = (this.lm[index + 2] & 0xFF) * w[2];
		float t3 = (this.lm[index + 3] & 0xFF) * w[3];

		return t0 + t1 + t2 + t3;
	}

	public float getBlendedShade(float[] w, int index) {
		float t0 = this.ao[index + 0] * w[0];
		float t1 = this.ao[index + 1] * w[1];
		float t2 = this.ao[index + 2] * w[2];
		float t3 = this.ao[index + 3] * w[3];

		return t0 + t1 + t2 + t3;
	}
}
