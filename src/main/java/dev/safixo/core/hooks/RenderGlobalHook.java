package dev.safixo.core.hooks;

import dev.safixo.KronosCoreMod;
import dev.safixo.client.render.gfx.util.GpuFlags;
import dev.safixo.client.render.pipelines.clouds.CloudRenderer;
import dev.safixo.client.render.pipelines.terrain.WorldManager;
import dev.safixo.client.render.pipelines.terrain.region.RegionConstants;
import dev.safixo.client.util.MathExt;
import dev.safixo.client.util.data.CameraData;
import dev.safixo.client.util.data.PrimitivesFlags;
import dev.safixo.core.HookUtils;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.world.World;
import org.joml.Vector3d;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

// Wires the new terrain renderer to the main calls
@SuppressWarnings("unused")
public class RenderGlobalHook {
	public static WorldManager MANAGER;

	public static boolean SHOULD_RELOAD;
	public static boolean OPTIFINE_CHECKED = false;
	public static boolean OPTIFINE_ACTIVE = false;

	public static void loadRenderers(RenderGlobal renderGlobal) {
		// Check capabilities (TODO: This check is probably implemented too late)
		GpuFlags.checkModSupport();
		PrimitivesFlags.checkLeavesSolid();

		if (!OPTIFINE_CHECKED) {
			checkOptifineExistence();
			OPTIFINE_CHECKED = true;
		}

		if (MANAGER != null) {
			WorldManager.freeInstance();
		}

		GameSettings gameSettings = Minecraft.getMinecraft().gameSettings;

		Block.leaves.setGraphicsLevel(gameSettings.fancyGraphics);
		int renderDistance = gameSettings.renderDistance;

		renderGlobal.tileEntities.clear();
		renderGlobal.renderEntitiesStartupCounter = 2;
		renderGlobal.renderDistance = renderDistance;

		SHOULD_RELOAD = true;
	}

	private static void checkOptifineExistence() {
		OPTIFINE_ACTIVE = HookUtils.existsField(Minecraft.getMinecraft().gameSettings, "ofRenderDistanceFine");
	}

	public static boolean updateRenderers(RenderGlobal renderGlobal, EntityLivingBase player, boolean idk) {
		return true;
	}

	public static void clipRenderersByFrustum(RenderGlobal renderGlobal, ICamera frustum, float partialTick) {
		Minecraft minecraft = Minecraft.getMinecraft();
		EntityLivingBase player = minecraft.renderViewEntity;

		if (renderGlobal.theWorld == null || minecraft.skipRenderWorld) {
			return;
		}

		double cameraX = MathExt.lerp(player.lastTickPosX, player.posX, partialTick);
		double cameraY = MathExt.lerp(player.lastTickPosY, player.posY, partialTick);
		double cameraZ = MathExt.lerp(player.lastTickPosZ, player.posZ, partialTick);

		MinecraftHook.MAIN_THREAD = Thread.currentThread();

		int realRenderDistance = MathExt.getCanonicalRenderDistance(minecraft.gameSettings);

		if (KronosCoreMod.IN_DEV) {
			minecraft.thePlayer.capabilities.setFlySpeed(0.25f);
		}

		CameraData camera = new CameraData(
			new Vector3d(player.lastTickPosX, player.lastTickPosY, player.lastTickPosZ),
			new Vector3d(player.posX, player.posY, player.posZ),
			partialTick,
			realRenderDistance
		);

		WorldManager.getCurrentInstance().update(camera, minecraft.theWorld, SHOULD_RELOAD, partialTick);
		SHOULD_RELOAD = false;
	}

	public static void renderCloudsFancy(RenderGlobal renderGlobal, float partialTick) {
		CloudRenderer.renderCloudsFancy(partialTick);
	}

	public static int sortAndRender(RenderGlobal renderGlobal, EntityLivingBase player, int pass, double tick) {
		Minecraft minecraft = Minecraft.getMinecraft();
		RenderHelper.disableStandardItemLighting();

		if (renderGlobal.theWorld == null || minecraft.skipRenderWorld) {
			return 0;
		}

		GL13.glActiveTexture(GL13.GL_TEXTURE0);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST_MIPMAP_NEAREST);

		GL11.glEnable(GL11.GL_CULL_FACE);
		minecraft.entityRenderer.enableLightmap(tick);

		WorldManager manager = WorldManager.getCurrentInstance();

		if (pass == RegionConstants.SOLID_PASS) {
			GL11.glDisable(GL11.GL_BLEND);
			manager.drawRenderPass(RegionConstants.SOLID_PASS);
			renderGlobal.renderersBeingRendered = manager.drawnSolidRenderers;
		} else {
			GL11.glColorMask(true, true, true, true);
			GL11.glEnable(GL11.GL_BLEND);
			GL11.glBlendFunc(770, 771);
			GL11.glDisable(GL11.GL_ALPHA_TEST);
			manager.drawRenderPass(RegionConstants.TRANSLUCENT_PASS);
			GL11.glEnable(GL11.GL_ALPHA_TEST);
		}
		manager.drawnSolidRenderers = 0;

		minecraft.entityRenderer.disableLightmap(tick);
		GL11.glDisable(GL11.GL_CULL_FACE);

		return 0;
	}

	public static void renderAllRenderLists(RenderGlobal renderGlobal, int pass, double tick) {}

	// OptiFine method.
	public static int renderAllSortedRenderers(RenderGlobal renderGlobal, int pass, double tick) {
		if (pass == RegionConstants.TRANSLUCENT_PASS) {
			sortAndRender(renderGlobal, renderGlobal.mc.thePlayer, pass, tick);
		}

		return 0;
	}
}
