package dev.safixo.client.render.vertex;

import dev.safixo.client.render.ImprovedTessellator;
import dev.safixo.client.render.pipelines.terrain.meshing.data.Quad;
import dev.safixo.client.util.memory.MemoryReference;
import dev.safixo.client.util.memory.NativeBuffer;
import dev.safixo.client.util.memory.UnsafeUtil;

import java.nio.ByteBuffer;

public class VertexWriter {
	public static final VertexWriter GLOBAL = new VertexWriter();
	private static final int DEFAULT_CAPACITY = 4096;

	public long ptr, capacity;
	private ByteBuffer vertexPtrNio;

	private final Quad currentQuad;
	private IQuadReceiver quadReceiver;

	public int vertices, offset;
	private boolean fromPool;
	private MemoryReference reference;

	private ImprovedTessellator tess;

	public VertexWriter(MemoryReference reference) {
		this.fromPool = true;

		this.reference = reference;
		this.ptr = reference.ptr;
		this.capacity = reference.size;
		this.vertexPtrNio = reference.ptrNio;
		this.currentQuad = null;
	}

	public VertexWriter() {
		this(DEFAULT_CAPACITY);
	}

	public VertexWriter(int capacity) {
		this.capacity = capacity;
		this.ptr = NativeBuffer.nmemAlloc(capacity);
		this.vertexPtrNio = NativeBuffer.wrap(this.ptr);
		this.currentQuad = new Quad();
	}

	public void reset() {
		this.offset = 0;
		this.vertices = 0;
		this.tess = ImprovedTessellator.getTessellator();

		this.tess.dx = 0;
		this.tess.dy = 0;
		this.tess.dz = 0;
	}

	public VertexWriter copy() {
		VertexWriter writer = new VertexWriter(this.offset);

		UnsafeUtil.memCopy(this.ptr, writer.ptr, this.offset);
		writer.offset = this.offset;
		writer.vertices = this.vertices;
		writer.quadReceiver = this.quadReceiver;

		return writer;
	}

	public VertexWriter copy(MemoryReference reference) {
		VertexWriter writer = new VertexWriter(reference);

		UnsafeUtil.memCopy(this.ptr, writer.ptr, this.offset);
		writer.vertices = this.vertices;
		writer.offset = this.offset;
		writer.quadReceiver = this.quadReceiver;

		return writer;
	}

	public void ensureCapacity(int offset) {
		if (this.fromPool) {
			throw new RuntimeException("Overflowed buffer!");
		}

		if (this.offset + offset >= this.capacity) {
			this.grow(this.offset + offset * 2L);
		}
	}

	public boolean isFromPool() {
		return this.fromPool;
	}

	public MemoryReference getNullableMemRef() {
		return this.reference;
	}

	public void addVertexToQuad(double x, double y, double z, float u, float v) {
		if (this.quadReceiver == null) {
			return;
		}

		int vertIndex = this.vertices++ & 3;

		this.currentQuad.setX(vertIndex, (float) (x + this.tess.dx));
		this.currentQuad.setY(vertIndex, (float) (y + this.tess.dy));
		this.currentQuad.setZ(vertIndex, (float) (z + this.tess.dz));

		this.currentQuad.setU(vertIndex, u);
		this.currentQuad.setV(vertIndex, v);

		this.currentQuad.setColor(vertIndex, this.tess.color);
		this.currentQuad.setLight(vertIndex, this.tess.light);
		this.currentQuad.setNormal(vertIndex, this.tess.normal);

		if ((this.vertices & 3) == 0) {
			this.currentQuad.computeNormal();
			this.writeQuad(this.currentQuad);
			this.currentQuad.reset();
		}
	}

	public void addVertexToQuad(double x, double y, double z) {
		this.addVertexToQuad(x, y, z, this.tess.u, this.tess.v);
	}

	public void writeVertex(float x, float y, float z) {
		if (this.quadReceiver == null) {
			return;
		}
		int stride = this.quadReceiver.getStride();
		this.ensureCapacity(stride * 4);

		float xf = (float) (x + this.tess.dx);
		float yf = (float) (y + this.tess.dy);
		float zf = (float) (z + this.tess.dz);

		this.quadReceiver.writeVertex(this, xf, yf, zf, this.ptr + this.offset);
		this.offset += stride;
		this.vertices++;
	}

	public Quad getCurrentQuad() {
		return this.currentQuad;
	}

	public void writeQuad(Quad quad) {
		int stride = this.quadReceiver.getStride();
		this.ensureCapacity(stride * 4);

		int offset = this.quadReceiver.writeQuad(quad, this.ptr + this.offset);

		if (offset == 0) {
			this.vertices -= 4;
		} else {
			this.offset += offset;
		}
	}

	public void delete() {
		if (!this.fromPool && this.ptr != UnsafeUtil.NULL){
			NativeBuffer.nmemFree(this.ptr);
			this.ptr = UnsafeUtil.NULL;
		}
		if (this.currentQuad != null) {
			this.currentQuad.delete();
		}

		this.vertexPtrNio = null;
		this.offset = 0;
		this.vertices = 0;
		this.capacity = 0;
	}

	private void grow(long minSize) {
		long newCapacity = Math.max(this.capacity * 2, minSize);

		long newVertexPtr = NativeBuffer.nmemAlloc(newCapacity);
		UnsafeUtil.memCopy(this.ptr, newVertexPtr, this.offset);
		NativeBuffer.nmemFree(this.ptr);

		this.capacity = newCapacity;
		this.ptr = newVertexPtr;
		this.vertexPtrNio = NativeBuffer.wrap(newVertexPtr);
	}

	public int getOffset() {
		return this.offset;
	}

	public long getPtr() {
		return this.ptr;
	}

	public ByteBuffer getNioPtr() {
		return this.vertexPtrNio;
	}

	public int getVertices() {
		return this.vertices;
	}

	public void setQuadReceiver(IQuadReceiver quadReceiver) {
		this.quadReceiver = quadReceiver;
	}

	public void setUv(float u, float v) {
		this.tess.u = u;
		this.tess.v = v;
	}

	public void setColor(int color) {
		this.tess.color = color;
	}

	public void setTranslation(double x, double y, double z) {
		this.tess.dx = x;
		this.tess.dy = y;
		this.tess.dz = z;
	}

	public int getColor() {
		return this.tess.color;
	}
}
