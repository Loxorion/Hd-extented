package rs117.hd.api;

/** A GPU effect applied to the resolved 117 HD scene before RuneLite's interface. */
public interface ScenePresentationEffect {
	void initialize();

	/** Called with the modern scene draw framebuffer bound, after clearing the sky. */
	void prepareScene(int sceneFramebuffer, int[] resolution, int samples, boolean perspective);
	void destroyShader();
	void destroyTarget();

	boolean draw(int sceneFramebuffer, int colorFormat, int[] resolution, int[] viewport,
		int targetFramebuffer, int fullscreenVao, int filter, boolean hasSceneDepth,
		float[] inverseViewProjection, float[] viewProjection, float[] cameraPosition);
}
