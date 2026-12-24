package dev.safixo.client.util.data;

import dev.safixo.client.util.MathExt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ActiveRenderInfo;
import org.joml.Vector3d;

public class CameraData {
	public final int intX, intY, intZ;
	public final float fractX, fractY, fractZ;

	public final int renderDistance;

	private final double cameraX, cameraY, cameraZ;

	public CameraData(Vector3d prevPos, Vector3d currentPos, double partialTick, int renderDistance) {
		Vector3d playerPos = prevPos.lerp(currentPos, partialTick);

		int intX = MathExt.floor(playerPos.x);
		int intY = MathExt.floor(playerPos.y);
		int intZ = MathExt.floor(playerPos.z);

		float fractX = (float) (playerPos.x - intX);
		float fractY = (float) (playerPos.y - intY);
		float fractZ = (float) (playerPos.z - intZ);

		this.fractX = fractX;
		this.fractY = fractY;
		this.fractZ = fractZ;

		this.intX = intX;
		this.intY = intY;
		this.intZ = intZ;

		this.cameraX = this.intX + (double) this.fractX + ActiveRenderInfo.objectX;
		this.cameraY = this.intY + (double) this.fractY + ActiveRenderInfo.objectY + Minecraft.getMinecraft().thePlayer.getEyeHeight();
		this.cameraZ = this.intZ + (double) this.fractZ + ActiveRenderInfo.objectZ;

		this.renderDistance = renderDistance;
	}

	public double playerX() {
		return this.intX + (double) this.fractX;
	}

	public double playerY() {
		return this.intY + (double) this.fractY;
	}

	public double playerZ() {
		return this.intZ + (double) this.fractZ;
	}

	public double cameraX() {
		return this.cameraX;
	}

	public double cameraY() {
		return this.cameraY;
	}

	public double cameraZ() {
		return this.cameraZ;
	}

	@Override
	public boolean equals(Object obj) {
		if (!(obj instanceof CameraData)) {
			return false;
		}

		CameraData other = (CameraData) obj;

		return other.cameraX() == this.cameraX() && other.cameraY() == this.cameraY() && other.cameraZ() == this.cameraZ();
	}
}
