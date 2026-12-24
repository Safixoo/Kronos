package dev.safixo.client.render;

import dev.safixo.client.render.gfx.buffer.GlVertexBuffer;
import dev.safixo.client.render.gfx.display_list.DisplayListRecorder;
import dev.safixo.client.render.gfx.state.GlDrawTracker;
import dev.safixo.client.render.vertex.VertexWriter;
import dev.safixo.client.util.MathExt;
import dev.safixo.client.util.memory.NativeBuffer;
import dev.safixo.client.util.memory.UnsafeUtil;
import it.unimi.dsi.fastutil.objects.Reference2ReferenceArrayMap;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import org.lwjgl.opengl.*;

import java.nio.*;
import java.util.Arrays;

// TODO: Use newer LWJGL to abuse persistent mapped buffers to improve uploading overhead
//  and use u16 o i16 to compact UVs representations (idk).

// Compared to the 1.6.4 Tessellator this one has the improvements:
// - Uses direct Unsafe writes to the upload buffer improving writing performance.
// - Changes immediate mode to a naive VBO drawing/uploading technique with a cached VAO per state permutation.
// - Compacts vertex format based in the used attributes (vanilla uses 32-byte at all times).
// - Overall more optimized and clean code.
public class ImprovedTessellator extends Tessellator {
	private static final boolean INSTANT_FLUSH = false;
	private static final boolean DEBUG_THREADING = false;

	private static final Reference2ReferenceArrayMap<Thread, ImprovedTessellator> TESSELLATORS = new Reference2ReferenceArrayMap<>(64);

	protected static final byte[] STRIDES = new byte[0b1111 + 1];
	private static final int MIN_ALLOC = 512 * 1024;
	private static final int UNDEFINED_FORMAT = 12; // start position after position attribute.
	private static final int UNDEFINED_VERTEX_ARRAY = -1;

	public static final int VERTEX_UV     = 0b1000;
	public static final int VERTEX_COLOR  = 0b0010;
	public static final int VERTEX_NORMAL = 0b0001;
	public static final int VERTEX_LIGHT  = 0b0100;

	private boolean disabledColor;
	private final int[] vertexArrays = new int[0b1111 + 1];
	private int drawMode;

	private final DrawStateRecorder drawRecorder = new DrawStateRecorder();
	private GlVertexBuffer vertexBuffer;
	private VertexWriter current;

	private int capacity, lastOffset;
	private long vertexPtr;
	private ByteBuffer vertexPtrNio;

	public long headPtr, upperBoundCapacity;

	public double dx, dy, dz;
	public float u, v;
	public int flags, color, light, normal;

	static {
		Tessellator.instance = null;

		for (int flagInd = 0; flagInd <= 0b1111; flagInd++) {
			int stride = 12;

			stride += (flagInd & VERTEX_UV) != 0 ? 8 : 0;
			stride += (flagInd & VERTEX_NORMAL) != 0 ? 4 : 0;
			stride += (flagInd & VERTEX_LIGHT) != 0 ? 4 : 0;
			stride += (flagInd & VERTEX_COLOR) != 0 ? 4 : 0;

			STRIDES[flagInd] = (byte) stride;
		}
	}

	public ImprovedTessellator() {
		int newCapacity = MIN_ALLOC;
		long newVertexPtr = NativeBuffer.nmemAlloc(newCapacity);;

		this.headPtr = newVertexPtr;
		this.vertexPtr = newVertexPtr;
		this.vertexPtrNio = NativeBuffer.wrap(newVertexPtr);
		this.capacity = newCapacity;
		this.upperBoundCapacity = newCapacity + newVertexPtr - 64;

		Arrays.fill(this.vertexArrays, UNDEFINED_VERTEX_ARRAY);
	}

	// The vertex buffer is reused in cloud rendering, to avoid re-binding vertex-buffers
	public GlVertexBuffer getVertexBuffer() {
		if (this.vertexBuffer == null) {
			this.vertexBuffer = new GlVertexBuffer(MIN_ALLOC, GL15.GL_DYNAMIC_DRAW);
		}

		return this.vertexBuffer;
	}

	public static ImprovedTessellator getTessellator() {
		Thread curr = Thread.currentThread();
		ImprovedTessellator tes = TESSELLATORS.get(curr);

		if (tes == null) {
			TESSELLATORS.put(curr, tes = new ImprovedTessellator());
		}

		return tes;
	}

	public int getVertexArray(int flags) {
		int vertexArray = this.vertexArrays[flags];

		if (vertexArray != UNDEFINED_VERTEX_ARRAY) {
			return vertexArray;
		}

		vertexArray = GL30.glGenVertexArrays();
		int stride = STRIDES[flags];

		GL30.glBindVertexArray(vertexArray);

		this.vertexBuffer.bind();
		setupVertexState(flags, stride);

		GL30.glBindVertexArray(0);
		this.vertexBuffer.unbind();
		cleanupVertexState(flags);

		return this.vertexArrays[flags] = vertexArray;
	}

	protected static void setupVertexState(int flags, int stride) {
		GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY);
		GL11.glVertexPointer(3, GL11.GL_FLOAT, stride, 0);

		int offset = UNDEFINED_FORMAT;

		if ((flags & VERTEX_UV) != 0) {
			GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
			GL11.glTexCoordPointer(2, GL11.GL_FLOAT, stride, offset);
			offset += 8;
		}
		if ((flags & VERTEX_COLOR) != 0) {
			GL11.glEnableClientState(GL11.GL_COLOR_ARRAY);
			GL11.glColorPointer(4, GL11.GL_UNSIGNED_BYTE, stride, offset);
			offset += 4;
		}
		if ((flags & VERTEX_NORMAL) != 0) {
			GL11.glEnableClientState(GL11.GL_NORMAL_ARRAY);
			GL11.glNormalPointer(GL11.GL_BYTE, stride, offset);
			offset += 4;
		}
		if ((flags & VERTEX_LIGHT) != 0) {
			GL13.glClientActiveTexture(OpenGlHelper.lightmapTexUnit);
			GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
			GL11.glTexCoordPointer(2, GL11.GL_SHORT, stride, offset);
		}
	}

	protected static void cleanupVertexState(int flags) {
		GL11.glDisableClientState(GL11.GL_VERTEX_ARRAY);

		if ((flags & VERTEX_LIGHT) != 0) {
			GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
			GL13.glClientActiveTexture(OpenGlHelper.defaultTexUnit);
		}
		if ((flags & VERTEX_NORMAL) != 0) {
			GL11.glDisableClientState(GL11.GL_NORMAL_ARRAY);
		}
		if ((flags & VERTEX_COLOR) != 0) {
			GL11.glDisableClientState(GL11.GL_COLOR_ARRAY);
		}
		if ((flags & VERTEX_UV) != 0) {
			GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
		}
	}

	@Override
	public int draw() {
		int byteCount = (int) (this.headPtr - this.vertexPtr) - this.lastOffset;

		if (byteCount == 0) {
			this.flags = 0;
			return 0;
		}

		if (FrameDebug.DEBUG_DRAWS) {
			FrameDebug.DRAW_CALLS_REQUESTED++;
			FrameDebug.VERTICES += byteCount / STRIDES[this.flags];
		}

		this.drawRecorder.addDraw(GlDrawTracker.TRACKED_STATE, this.flags, byteCount);

		if (INSTANT_FLUSH || this.disabledColor) {
			this.flushState();
		} else {
			this.lastOffset += byteCount;
		}

		this.flags = 0;
		return byteCount;
	}

	public void flushState() {
		if (this.drawRecorder.getDrawCount() == 0 || DisplayListRecorder.isRecordingList()) {
			return;
		}

		if (this.vertexBuffer == null) {
			this.vertexBuffer = new GlVertexBuffer(MIN_ALLOC, GL15.GL_DYNAMIC_DRAW);
		}

		int offset = (int) (this.headPtr - this.vertexPtr);

		if (FrameDebug.DEBUG_DRAWS) {
			FrameDebug.BYTES += offset;
			FrameDebug.UPLOADS++;
		}

		this.vertexBuffer.bufferData(this.vertexPtrNio, 0, offset);
		this.drawRecorder.flushAllDraws(this, this.drawMode);

		this.headPtr = this.vertexPtr;
		this.lastOffset = 0;
	}

	public void resize() {
		int newCapacity = this.capacity * 2;
		long newVertexPtr = NativeBuffer.nmemAlloc(newCapacity);

		int currentOffset = (int) (this.headPtr - this.vertexPtr);

		UnsafeUtil.memCopy(this.vertexPtr, newVertexPtr, currentOffset);
		NativeBuffer.nmemFree(this.vertexPtr);

		this.headPtr = newVertexPtr + currentOffset;
		this.vertexPtr = newVertexPtr;
		this.vertexPtrNio = NativeBuffer.wrap(newVertexPtr);
		this.capacity = newCapacity;
		this.upperBoundCapacity = newVertexPtr + newCapacity - 64;
	}

	@Override
	public void startDrawingQuads() {
		this.startDrawing(GL11.GL_QUADS);
	}

	@Override
	public void startDrawing(int drawMode) {
		if (this.drawMode != drawMode) {
			this.flushState();
		}

		this.disabledColor = false;
		this.drawMode = drawMode;
		this.flags = 0;
	}

	@Override
	public void setTextureUV(double u, double v) {
		if (DEBUG_THREADING && this != getTessellator()) {
			throw new IllegalArgumentException("Accessing a Tessellator from the wrong thread!");
		}

		this.u = (float) u;
		this.v = (float) v;

		this.flags |= VERTEX_UV;
	}

	@Override
	public void setBrightness(int light) {
		if (DEBUG_THREADING && this != getTessellator()) {
			throw new IllegalArgumentException("Accessing a Tessellator from the wrong thread!");
		}

		this.light = light;
		this.flags |= VERTEX_LIGHT;
	}

	@Override
	public void setColorOpaque_F(float r, float g, float b) {
		this.setColorOpaque((int) (r * 255.0F), (int) (g * 255.0F), (int) (b * 255.0F));
	}

	@Override
	public void setColorRGBA_F(float r, float g, float b, float a) {
		this.setColorRGBA((int) (r * 255.0F), (int) (g * 255.0F), (int) (b * 255.0F), (int) (a * 255.0F));
	}

	@Override
	public void setColorOpaque(int r, int g, int b) {
		this.setColorRGBA(r, g, b, 0xFF);
	}

	@Override
	public void setColorRGBA(int r, int g, int b, int a) {
		if (this.disabledColor) {
			return;
		}

		if (DEBUG_THREADING && this != getTessellator()) {
			throw new IllegalArgumentException("Accessing a Tessellator from the wrong thread!");
		}

		r &= 0xFF;
		g &= 0xFF;
		b &= 0xFF;
		a &= 0xFF;

		if (ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN) {
			this.color = a << 24 | b << 16 | g << 8 | r;
		} else {
			this.color = r << 24 | g << 16 | b << 8 | a;
		}

		this.flags |= VERTEX_COLOR;
	}

	public void writeVertex(double x, double y, double z) {
		if (DEBUG_THREADING && this != getTessellator()) {
			throw new IllegalArgumentException("Accessing a Tessellator from the wrong thread!");
		}

		long ptr = this.headPtr;
		int flags = this.flags;

		float xp = (float) (x + this.dx);
		float yp = (float) (y + this.dy);
		float zp = (float) (z + this.dz);

		UnsafeUtil.memPutFloat(ptr, xp); ptr += 4;
		UnsafeUtil.memPutFloat(ptr, yp); ptr += 4;
		UnsafeUtil.memPutFloat(ptr, zp); ptr += 4;

		ptr += flags & VERTEX_UV;

		if ((flags & VERTEX_COLOR) != 0) {
			UnsafeUtil.memPutInt(ptr, this.color);
			ptr += 4;
		}
		if ((flags & VERTEX_NORMAL) != 0) {
			UnsafeUtil.memPutInt(ptr, this.normal);
			ptr += 4;
		}
		if ((flags & VERTEX_LIGHT) != 0) {
			UnsafeUtil.memPutInt(ptr, this.light);
			ptr += 4;
		}

		this.headPtr = ptr;
	}

	@Override
	public void addVertexWithUV(double x, double y, double z, double u, double v) {
		if (this.current == null) {
			if (this.headPtr >= this.upperBoundCapacity) {
				this.resize();
			}

			this.flags |= VERTEX_UV;
			UnsafeUtil.memPutFloat(this.headPtr + 12, (float) u);
			UnsafeUtil.memPutFloat(this.headPtr + 16, (float) v);

			this.writeVertex(x, y, z);
		} else {
			this.current.addVertexToQuad(x, y, z, (float) u, (float) v);
		}
	}

	@Override
	public void addVertex(double x, double y, double z) {
		if (this.current == null) {
			if (this.headPtr >= this.upperBoundCapacity) {
				this.resize();
			}

			if ((this.flags & VERTEX_UV) != 0) {
				UnsafeUtil.memPutFloat(this.headPtr + 12, this.u);
				UnsafeUtil.memPutFloat(this.headPtr + 16, this.v);
			}

			this.writeVertex(x, y, z);
		} else {
			this.current.addVertexToQuad(x, y, z, this.u, this.v);
		}
	}

	@Override
	public void setColorOpaque_I(int color) {
		int r = (color >>> 16) & 0xFF;
		int g = (color >>> 8) & 0xFF;
		int b = (color >>> 0) & 0xFF;

		this.setColorOpaque(r, g, b);
	}

	@Override
	public void setColorRGBA_I(int color, int alpha) {
		int r = (color >>> 16) & 0xFF;
		int g = (color >>> 8) & 0xFF;
		int b = (color >>> 0) & 0xFF;

		this.setColorRGBA(r, g, b, alpha);
	}

	@Override
	public void disableColor() {
		this.disableColor(true);
	}

	public void disableColor(boolean bool) {
		this.disabledColor = bool;
	}

	@Override
	public void setNormal(float normalX, float normalY, float normalZ) {
		if (DEBUG_THREADING && this != getTessellator()) {
			throw new IllegalArgumentException("Accessing a Tessellator from the wrong thread!");
		}

		this.normal = MathExt.packedNormal(normalX, normalY, normalZ);
		this.flags |= VERTEX_NORMAL;
	}

	@Override
	public void setTranslation(double offX, double offY, double offZ) {
		this.dx = offX;
		this.dy = offY;
		this.dz = offZ;
	}

	@Override
	public void addTranslation(float offX, float offY, float offZ) {
		this.dx += offX;
		this.dy += offY;
		this.dz += offZ;
	}

	public void setVertexRedirector(VertexWriter writer) {
		this.current = writer;
	}
}
