package dev.safixo.client.render.gfx.display_list;

import dev.safixo.client.render.gfx.util.RenderBuffer;
import dev.safixo.client.render.pipelines.terrain.region.GlAllocator;
import org.lwjgl.opengl.GL15;

// It is assumed that the display list is only saving vertices and nothing more, or else
// we are cooked.
public class DisplayListRecorder {
	private static GlAllocator<RenderBuffer> displayListAllocs;
	private static boolean IS_RECORDING;

	private static void prepareAllocator() {
		if (displayListAllocs != null) {
			return;
		}

		displayListAllocs = new GlAllocator<>(new RenderBuffer(1024, GL15.GL_STATIC_DRAW), 1024, false);
	}

	public static void setRecordState(boolean state) {
		IS_RECORDING = state;
	}

	public static boolean isRecordingList() {
		return IS_RECORDING;
	}

	public static void newList() {
		prepareAllocator();
		setRecordState(true);
	}

	public static void endList() {
		setRecordState(false);
	}

	public static void deleteLists(int list, int range) {
		if (displayListAllocs == null) {
			return;
		}

		for (int i = list; i < range + list; i++) {
			displayListAllocs.remove(i);
		}
	}

}
