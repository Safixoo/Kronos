package dev.safixo.client.render.gfx.buffer;

import dev.safixo.client.util.memory.NativeBuffer;
import dev.safixo.client.util.memory.UnsafeUtil;
import org.lwjgl.opengl.*;

import java.nio.Buffer;
import java.nio.ByteBuffer;

public class GlTextureBuffer implements GlBuffer {
	private int bufferId;
	private int textureId;
	private int hint = GL15.GL_STATIC_DRAW, format;
	private int capacity;

	public GlTextureBuffer(int size, int hint, int format) {
		this.bufferId = GL15.glGenBuffers();
		this.textureId = GL11.glGenTextures();
		this.format = format;

		this.setHint(hint);
		GL15.glBindBuffer(this.getBufferTarget(), this.bufferId);
		GL15.glBufferData(this.getBufferTarget(), size, hint);
		GL15.glBindBuffer(this.getBufferTarget(), 0);

		GL11.glBindTexture(this.getBufferTarget(), this.textureId);
		GL31.glTexBuffer(this.getBufferTarget(), format, this.bufferId);
		GL11.glBindTexture(this.getBufferTarget(), 0);
	}

	@Override
	public int getHandle() {
		return this.bufferId;
	}

	@Override
	public int getBufferTarget() {
		return GL31.GL_TEXTURE_BUFFER;
	}

	@Override
	public void bufferData(long ptr, int offset, int size) {
		if (ptr == UnsafeUtil.NULL) {
			this.bufferData(null, offset, size);
			return;
		}

		this.bufferData(NativeBuffer.wrap(ptr), offset, size);
	}

	@Override
	public void bufferSubData(long ptr, int offset, int writingOffset, int size) {
		if (ptr == UnsafeUtil.NULL) {
			this.bufferSubData(null, 0, 0, size);
			return;
		}

		this.bufferSubData(NativeBuffer.wrap(ptr), offset, writingOffset, size);
	}

	@Override
	public void bufferData(ByteBuffer buffer, int position, int size) {
		this.bind();

		if (buffer == null) {
			GL15.glBufferData(this.getBufferTarget(), size, this.hint);
		} else {
			((Buffer)buffer).position(position);
			((Buffer)buffer).limit(position + size);
			GL15.glBufferData(this.getBufferTarget(), buffer, this.hint);
		}

		this.capacity = size;
		this.unbind();
	}

	@Override
	public void bufferSubData(ByteBuffer buffer, int offset, int writingOffset, int size) {
		this.bind();

		if (buffer != null) {
			((Buffer) buffer).position(offset);
			((Buffer) buffer).limit(offset + size);
			GL15.glBufferSubData(this.getBufferTarget(), writingOffset, buffer);
		}
	}

	@Override
	public int getCapacity() {
		return this.capacity;
	}

	public void draw(int vertices, int first) {
		GL11.glDrawArrays(GL11.GL_QUADS, first, vertices);
	}

	public void draw(int drawMode, int vertices, int first) {
		GL11.glDrawArrays(drawMode, first, vertices);
	}

	public void setHint(int hint) {
		this.hint = hint;
	}

	public void clear() {
		this.bind();
		this.bufferData(UnsafeUtil.NULL, 0, 0);
		this.unbind();
	}

	@Override
	public void delete() {
		this.clear();

		GL11.glDeleteTextures(this.textureId);
		GL15.glDeleteBuffers(this.bufferId);
		this.bufferId = -1;
		this.textureId = -1;
	}

	@Override
	public BufferType getBufferType() {
		return BufferType.TEXTURE_BUFFER;
	}

	@Override
	public void bind() {
		GL15.glBindBuffer(this.getBufferTarget(), this.bufferId);
	}

	@Override
	public void unbind() {
		GL15.glBindBuffer(this.getBufferTarget(), 0);
	}

	public int getTextureId() {
		return this.textureId;
	}
}
