package dev.safixo.client.util;

import it.unimi.dsi.fastutil.objects.Reference2ReferenceOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.StitcherException;
import net.minecraft.client.renderer.texture.Stitcher;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.ResourceManager;
import net.minecraft.client.resources.data.AnimationMetadataSection;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.ForgeHooksClient;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;

import java.io.IOException;
import java.nio.Buffer;
import java.util.List;
import java.util.Map;

public class AtlasManager {
	public static final AtlasManager INSTANCE = new AtlasManager();
	private static final int MAX_MIP = 2;

	public void updateAnimations(TextureMap atlas) {
		TextureUtil.bindTexture(atlas.getGlTextureId());
		List<TextureAtlasSprite> animatedSprites = (List<TextureAtlasSprite>) atlas.listAnimatedSprites;

		for (TextureAtlasSprite sprite : animatedSprites) {
			updateSpriteAnimation(sprite);
		}
	}

	public static void updateSpriteAnimation(TextureAtlasSprite sprite) {
		AnimationMetadataSection metadata = sprite.animationMetadata;

		if (sprite.tickCounter++ >= metadata.getFrameTimeSingle(sprite.frameCounter)) {
			int oldFrameIndex = metadata.getFrameIndex(sprite.frameCounter);
			int animations = metadata.getFrameCount() == 0 ? sprite.framesTextureData.size() : metadata.getFrameCount();

			sprite.frameCounter = (sprite.frameCounter + 1) % animations;
			sprite.tickCounter = 0;

			int newFrameIndex = metadata.getFrameIndex(sprite.frameCounter);

			if (oldFrameIndex == newFrameIndex) {
				return;
			}

			if (newFrameIndex >= 0 && newFrameIndex < sprite.framesTextureData.size()) {
				reuploadAnimatedSprite(sprite, newFrameIndex);
			}
		}
	}

	private static void updateSpriteAnimationCorrect(TextureAtlasSprite sprite) {
		sprite.tickCounter++;
		if (sprite.tickCounter >= sprite.animationMetadata.getFrameTimeSingle(sprite.frameCounter)) {
			int i = sprite.animationMetadata.getFrameIndex(sprite.frameCounter);
			int j = sprite.animationMetadata.getFrameCount() == 0 ? sprite.framesTextureData.size() : sprite.animationMetadata.getFrameCount();
			sprite.frameCounter = (sprite.frameCounter + 1) % j;
			sprite.tickCounter = 0;
			int k = sprite.animationMetadata.getFrameIndex(sprite.frameCounter);
			if (i != k && k >= 0 && k < sprite.framesTextureData.size()) {
				reuploadAnimatedSprite(sprite, k);
			}
		}
	}

	private static void reuploadAnimatedSprite(TextureAtlasSprite sprite, int frameIndex) {
		int[] spriteData = (int[]) sprite.framesTextureData.get(frameIndex);
		int[][] mippedData = new int[MAX_MIP + 1][];

		for (int mip = 0; mip <= MAX_MIP; mip++) {
			// Each mip makes the texture 4-times smaller.
			mippedData[mip] = new int[spriteData.length >> (mip * 2)];
		}

		fillAllMipmaps(sprite, spriteData, mippedData, 0, 0, sprite.getIconWidth());

		for (int mip = 0; mip <= MAX_MIP; mip++) {
			reuploadImage(mippedData[mip], sprite.width >> mip, sprite.height >> mip, sprite.originX >> mip, sprite.originY >> mip, mip);
		}
	}

	public void loadTextureAtlas(TextureMap atlas, ResourceManager resourceManager) {
		int maxTexSize = Minecraft.getGLMaximumTextureSize();
		Stitcher stitcher = new Stitcher(maxTexSize, maxTexSize, true);

		atlas.registerIcons();

		Map<String, TextureAtlasSprite> uploadedSprites = (Map<String, TextureAtlasSprite>) atlas.mapUploadedSprites;
		Map<String, TextureAtlasSprite> registeredSprites = (Map<String, TextureAtlasSprite>) atlas.mapRegisteredSprites;
		List<TextureAtlasSprite> animatedSprites = (List<TextureAtlasSprite>) atlas.listAnimatedSprites;

		uploadedSprites.clear();
		animatedSprites.clear();

		ForgeHooksClient.onTextureStitchedPre(atlas);

		for (Map.Entry<String, TextureAtlasSprite> entry : registeredSprites.entrySet()) {
			ResourceLocation entryPath = new ResourceLocation(entry.getKey());
			TextureAtlasSprite sprite = entry.getValue();
			ResourceLocation spritePath = new ResourceLocation(entryPath.getResourceDomain(), String.format("%s/%s%s", atlas.basePath, entryPath.getResourcePath(), ".png"));

			try {
				if (!sprite.load(resourceManager, spritePath)) {
					continue;
				}
			} catch (RuntimeException exception) {
				Minecraft.getMinecraft().getLogAgent().logSevere(String.format("Unable to parse animation metadata from %s: %s", spritePath, exception.getMessage()));
				continue;
			} catch (IOException exception) {
				Minecraft.getMinecraft().getLogAgent().logSevere("Using missing texture, unable to load: " + spritePath);
				continue;
			}

			stitcher.addSprite(sprite);
		}

		stitcher.addSprite(atlas.missingImage);
		try {
			stitcher.doStitch();
		} catch (StitcherException exception) {
			throw exception;
		}

		Map<String, TextureAtlasSprite> hashMap = new Reference2ReferenceOpenHashMap<>(registeredSprites);
		uploadAllSprites(stitcher, atlas, hashMap);

		for (TextureAtlasSprite sprite : hashMap.values()) {
			sprite.copyFrom(atlas.missingImage);
		}

		ForgeHooksClient.onTextureStitchedPost(atlas);
	}

	private void uploadAllSprites(Stitcher stitcher, TextureMap atlas, Map<String, TextureAtlasSprite> map) {
		int aHeight = stitcher.getCurrentHeight(), aWidth = stitcher.getCurrentWidth();

		int[][] atlasData = new int[MAX_MIP + 1][];
		for (int mip = 0; mip <= MAX_MIP; mip++) {
			atlasData[mip] = new int[(aWidth >> mip) * (aHeight >> mip)];
		}

		for (TextureAtlasSprite sprite : (List<TextureAtlasSprite>) stitcher.getStichSlots()) {
			fillAllMipmaps(sprite, sprite.getFrameTextureData(0), atlasData, sprite.getOriginX(), sprite.getOriginY(), aWidth);
		}

		GL11.glBindTexture(GL11.GL_TEXTURE_2D, atlas.getGlTextureId());
		uploadAllAtlasImages(atlasData, aWidth, aHeight, MAX_MIP);

		for (TextureAtlasSprite sprite : (List<TextureAtlasSprite>) stitcher.getStichSlots()) {
			String spriteName = sprite.getIconName();

			map.remove(spriteName);
			atlas.mapUploadedSprites.put(spriteName, sprite);

			if (sprite.hasAnimationMetadata()) {
				atlas.listAnimatedSprites.add(sprite);
			} else {
				sprite.clearFramesTextureData();
			}
		}
	}

	private static void fillAllMipmaps(TextureAtlasSprite sprite, int[] src, int[][] dst, int dstX, int dstY, int dstWidth) {
		int width = sprite.getIconWidth(), height = sprite.getIconHeight();

		for (int texelX = 0; texelX < width; texelX++) {
			for (int texelY = 0; texelY < height; texelY++) {
				int atlasX = texelX + dstX;
				int atlasY = texelY + dstY;

				setColor(dst[0], atlasX, atlasY, dstWidth, getColor(src, texelX, texelY, width));
			}
		}

		for (int mip = 1; mip <= MAX_MIP; mip++) {
			mipTextureBy(dst, dstX, dstY, width, height, dstWidth, mip);
		}
	}

	private static int getColor(int[] colors, int x, int y, int width) {
		return colors[x + y * width];
	}

	private static void setColor(int[] colors, int x, int y, int width, int value) {
		colors[x + y * width] = value;
	}

	private static void uploadImage(int[] tex, int width, int height, int mip) {
		((Buffer) TextureUtil.dataBuffer).clear();
		TextureUtil.dataBuffer.put(tex);
		((Buffer) TextureUtil.dataBuffer).limit(width * height);
		((Buffer) TextureUtil.dataBuffer).flip();

		GL11.glTexImage2D(GL11.GL_TEXTURE_2D, mip, GL12.GL_BGRA, width, height, 0, GL12.GL_BGRA, GL11.GL_UNSIGNED_BYTE, TextureUtil.dataBuffer);
	}

	private static void reuploadImage(int[] tex, int width, int height, int x, int y, int mip) {
		((Buffer) TextureUtil.dataBuffer).clear();
		TextureUtil.dataBuffer.put(tex);
		((Buffer) TextureUtil.dataBuffer).limit(width * height);
		((Buffer) TextureUtil.dataBuffer).flip();

		GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, mip, x, y, width, height, GL12.GL_BGRA, GL11.GL_UNSIGNED_BYTE, TextureUtil.dataBuffer);
	}

	private static void mipTextureBy(int[][] texture, int x, int y, int width, int height, int atlasWidth, int mip) {
		for (int wm = x >> mip; wm < (x + width) >> mip; wm++) {
			for (int hm = y >> mip; hm < (y + height) >> mip; hm++) {
				int w = wm << 1, h = hm << 1;

				int one   = getColor(texture[mip - 1], w + 0, h + 0, atlasWidth >> (mip - 1));
				int two   = getColor(texture[mip - 1], w + 1, h + 0, atlasWidth >> (mip - 1));
				int three = getColor(texture[mip - 1], w + 0, h + 1, atlasWidth >> (mip - 1));
				int four  = getColor(texture[mip - 1], w + 1, h + 1, atlasWidth >> (mip - 1));

				setColor(texture[mip], wm, hm, atlasWidth >> mip, MipmapUtil.blend(one, two, three, four));
			}
		}
	}

	private static void uploadAllAtlasImages(int[][] atlas, int aWidth, int aHeight, int maxMipmap) {
		for (int mip = 0; mip <= maxMipmap; mip++) {
			uploadImage(atlas[mip], aWidth >> mip, aHeight >> mip, mip);
		}

		GL11.glTexParameterf(GL11.GL_TEXTURE_2D, GL14.GL_TEXTURE_LOD_BIAS, -1.25F);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_BASE_LEVEL, 0);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, maxMipmap);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
	}
}
