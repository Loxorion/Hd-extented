package rs117.hd.api;

/** A GPU effect applied to the resolved 117 HD scene before RuneLite's interface. */
public interface ScenePresentationEffect {
	void initialize();

	/** Called with the modern scene draw framebuffer bound, after clearing the sky. */
	void prepareScene(int sceneFramebuffer, int[] resolution, int samples, boolean perspective,
		int originX, int originZ, float time, float[] lightDirection);

	/** Only invoked for frames containing a water draw. */
	void captureBeforeWater(int sceneFramebuffer, int colorFormat, int[] resolution);
	void destroyShader();
	void destroyTarget();

	/** Only a live, focused scene may get an intermediate UI + swap callback. */
	boolean wantsIntermediateFrames();

	boolean draw(int sceneFramebuffer, int colorFormat, int[] resolution, int[] viewport,
		int targetFramebuffer, int fullscreenVao, int filter, boolean hasSceneDepth,
		float[] inverseViewProjection, float[] viewProjection, float[] cameraPosition, Runnable presentIntermediate);
}
