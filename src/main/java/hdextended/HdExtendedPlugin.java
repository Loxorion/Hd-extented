package hdextended;

import com.google.inject.Provides;
import javax.inject.Inject;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDependency;
import net.runelite.client.plugins.PluginDescriptor;
import rs117.hd.HdPlugin;
import rs117.hd.api.ScenePresentationHost;

@PluginDescriptor(
	name = "HD Extended",
	configName = "hdextended",
	description = "Water, lighting, FSR 1 and local frame interpolation for 117 HD",
	tags = { "hd", "graphics", "sharpening", "ambient occlusion", "clarity", "bloom", "gtao", "ssgi", "ssr", "fsr", "interpolation" },
	enabledByDefault = false
)
@PluginDependency(HdPlugin.class)
public class HdExtendedPlugin extends Plugin {
	@Inject
	private ScenePresentationHost host;

	@Inject
	private HdExtendedConfig config;

	private ScenePresentation presentation;

	@Provides
	HdExtendedConfig provideConfig(ConfigManager configManager) {
		return configManager.getConfig(HdExtendedConfig.class);
	}

	@Override
	protected void startUp() {
		presentation = new ScenePresentation(config);
		host.registerScenePresentationEffect(presentation);
	}

	@Override
	protected void shutDown() {
		if (presentation != null) {
			host.unregisterScenePresentationEffect(presentation);
			presentation = null;
		}
	}
}
