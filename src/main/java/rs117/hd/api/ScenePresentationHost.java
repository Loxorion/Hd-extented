package rs117.hd.api;

/** Registers an optional presentation effect with the 117 HD renderer. */
public interface ScenePresentationHost {
	void registerScenePresentationEffect(ScenePresentationEffect effect);
	void refreshFrameRate();
	void unregisterScenePresentationEffect(ScenePresentationEffect effect);
}
