package dev.safixo.client.render.gfx.vertex;

import com.google.common.collect.ImmutableList;
import dev.safixo.client.render.gfx.vertex.attribute.GlVertexAttribute;
import dev.safixo.client.render.pipelines.terrain.meshing.data.Quad;
import dev.safixo.client.render.vertex.IQuadReceiver;

public abstract class GlVertexFormat implements IQuadReceiver {
	private final ImmutableList<GlVertexAttribute> vertexProperties;
	private final int stride;

	public GlVertexFormat(ImmutableList<GlVertexAttribute> vertexProperties) {
		int stride = 0;

		for (GlVertexAttribute vertexProperty : vertexProperties) {
			stride += vertexProperty.getTotalSize();

			// align to 4-bytes.
			if ((stride & 3) > 0) {
				stride += 4 - (stride & 3);
			}
		}

		this.stride = stride;
		this.vertexProperties = vertexProperties;
	}

	public void setupBufferState() {
		int offset = 0;
		int index = 0;

		for (GlVertexAttribute vertexProperty : this.vertexProperties) {
			vertexProperty.setupAttribute(index++, this.stride, offset);
			offset += vertexProperty.getTotalSize();

			// align to 4-bytes.
			if ((offset & 3) > 0) {
				offset += 4 - (offset & 3);
			}
		}
	}

	public void cleanupBufferState() {
		int index = 0;

		for (GlVertexAttribute vertexProperty : this.vertexProperties) {
			vertexProperty.disableAttribute(index++);
		}
	}

	public final int getStride() {
		return this.stride;
	}
}
