package rs117.hd.api;

/** A GPU effect applied to the resolved 117 HD scene before RuneLite's interface. */
public interface ScenePresentationEffect {
	void initialize();

	/** Borrow the current interface buffer only for the duration of the call. */
	default void protectInterface(java.awt.Canvas canvas, int[] pixels, int width, int height) {}

	/** A temporary renderer setting. Null keeps the host's own FPS options. */
	final class FrameRate {
		public final boolean vsync;
		public final int target;

		public FrameRate(boolean vsync, int target) {
			this.vsync = vsync;
			this.target = target;
		}
	}
	default FrameRate frameRate() { return null; }

	/** Linear horizon color for this frame. Null disables atmospheric mist. */
	default void setAtmosphere(float[] horizon) {}

	/** Transient scene size override. The host still owns its buffers and UI. */
	default float renderScale(float original, int viewportHeight) { return original; }

	/** Distance fog only. Preserve ground fog, underwater materials and the scene boundary. */
	default float horizonClarity() { return 0f; }
	default boolean compareHorizon() { return false; }

	/** Called with the modern scene draw framebuffer bound, after clearing the sky. */
	void prepareScene(int sceneFramebuffer, int[] resolution, int samples, boolean perspective,
		int originX, int originZ, float time, float[] lightDirection);

	/** Only invoked for frames containing a water draw. */
	void captureBeforeWater(int sceneFramebuffer, int colorFormat, int[] resolution);
	void destroyShader();
	void destroyTarget();

	boolean draw(int sceneFramebuffer, int colorFormat, int[] resolution, int[] viewport,
		int targetFramebuffer, int fullscreenVao, int filter, boolean hasSceneDepth,
		float[] inverseViewProjection, float[] viewProjection, float[] cameraPosition);
}
