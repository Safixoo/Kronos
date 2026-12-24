package dev.safixo.client.render.vertex;

import dev.safixo.client.render.pipelines.terrain.meshing.data.Quad;
import dev.safixo.client.render.pipelines.terrain.meshing.data.SectionCache;
import dev.safixo.client.render.pipelines.terrain.meshing.model.ModelColorizer;
import dev.safixo.client.render.pipelines.terrain.meshing.model.light.LightPipeline;
import dev.safixo.client.render.pipelines.terrain.meshing.model.light.data.QuadLightData;
import dev.safixo.client.render.pipelines.terrain.sorting.BSPWriter;
import dev.safixo.client.util.ColorBGR8;
import dev.safixo.client.util.MeshDirection;
import net.minecraft.block.Block;
import org.joml.Vector3i;

public class TerrainQuadInterceptor implements IQuadReceiver {
	private static final boolean MODIFY_ATTRIBUTES = true;

	private final QuadLightData out = new QuadLightData();

	private LightPipeline pipeline;
	private SectionCache cache;
	private ModelColorizer colorizer;

	private VertexWriter[] solidWriters;
	private VertexWriter translucentWriter;

	private BSPWriter tree;

	private Vector3i pos;
	private int blockColor, blockId;

	public void setContext(ModelColorizer colorizer, SectionCache cache, LightPipeline pipe) {
		this.pipeline = pipe;
		this.cache = cache;
		this.colorizer = colorizer;
		this.tree = null;
	}

	public BSPWriter getTranslucencyTree() {
		return this.tree;
	}

	public void clearTree() {
		this.tree = null;
	}

	public void setCursor(Block block, Vector3i pos) {
		this.pos = pos;

		int blockColor = this.colorizer.getColor(this.cache, pos.x, pos.y, pos.z, block);
		this.blockId = block.blockID;
		this.blockColor = ColorBGR8.rgbToBgr(blockColor) & 0xFFFFFF;
	}

	public void setWriters(VertexWriter[] solidWriters, VertexWriter translucentWriter) {
		this.solidWriters = solidWriters;
		this.translucentWriter = translucentWriter;
	}

	@Override
	public int writeQuad(Quad quad, long ptr) {
		if (MODIFY_ATTRIBUTES) {
			boolean shade = false;

			for (int i = 0; i < 4; i++) {
				int color = quad.getColor(i) & 0xFFFFFF;

				if (color != 0xFFFFFF) {
					shade = true;
					break;
				}
			}

			this.pipeline.calculate(Block.blocksList[this.blockId], quad, this.pos, this.out, quad.getNormalEnum(), shade);

			for (int i = 0; i < 4; i++) {
				quad.setLight(i, this.out.lm[i]);
				quad.setColor(i, ColorBGR8.mulColor(this.blockColor, this.out.br[i]));
			}
		}

		// If the quad normal is aligned, reassign the quad to a different vertex writer for block-face culling purposes.
		if (quad.getNormalEnum() != MeshDirection.GENERIC && this.translucentWriter.getCurrentQuad() != quad) {
			VertexWriter writer = this.solidWriters[quad.getNormalEnum()];

			int stride = DefaultVertexFormats.TERRAIN_FORMAT.getStride();
			writer.ensureCapacity(stride * 4);

			float[] br = this.out.br;
			boolean flip = br[0] > br[3] || br[2] > br[1];

			DefaultVertexFormats.TERRAIN_FORMAT.writeQuad(quad, flip, writer.ptr + writer.offset);
			writer.offset += stride * 4;
			writer.vertices += 4;
			return 0;
		}

		if (this.translucentWriter.getCurrentQuad() == quad) {
			this.addTranslucentQuad(quad);
		}

		return DefaultVertexFormats.TERRAIN_FORMAT.writeQuad(quad, ptr);
	}

	public void addTranslucentQuad(Quad quad) {
		if (this.tree == null) {
			this.tree = new BSPWriter(this.pos.x >> 4, this.pos.y >> 4, this.pos.z >> 4);
		}
		this.tree.addQuad(quad);
	}

	@Override
	public void writeVertex(VertexWriter writer, float x, float y, float z, long ptr) {

	}

	@Override
	public int getStride() {
		return DefaultVertexFormats.TERRAIN_FORMAT.getStride();
	}
}
