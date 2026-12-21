package hdextended;

import com.google.inject.Provides;
import javax.inject.Inject;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.events.GameStateChanged;
import net.runelite.client.Notifier;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.events.ProfileChanged;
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

	@Inject private Client client;
	@Inject private Notifier notifier;
	@Inject private ConfigManager settings;
	private static final String GROUP = "hdextended";
	private volatile ExternalController display;
	private volatile boolean loggedIn;
	private ScenePresentation presentation;

	@Provides
	HdExtendedConfig provideConfig(ConfigManager configManager) {
		return configManager.getConfig(HdExtendedConfig.class);
	}

	@Override
	protected void startUp() {
		presentation = new ScenePresentation(config);
		host.registerScenePresentationEffect(presentation);
		loggedIn = client.getGameState() == GameState.LOGGED_IN;
		display = new ExternalController(this::onDisplayEvent);
		applyProfile();
	}

	private void applyProfile() {
		String old = settings.getConfiguration(GROUP, "preview");
		if (old != null && !"SPLIT".equals(old) && !"NORMAL".equals(old))
			settings.setConfiguration(GROUP, "preview", HdExtendedConfig.Preview.NORMAL);
		if (!config.externalAutoStart() && config.externalEnabled())
			settings.setConfiguration(GROUP, "externalEnabled", false);
		refresh();
	}

	private void refresh() {
		ExternalController controller = display;
		if (controller != null) controller.update(config, loggedIn);
	}

	@Subscribe
	public void onProfileChanged(ProfileChanged event) {
		applyProfile();
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event) {
		if (GROUP.equals(event.getGroup())) refresh();
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event) {
		loggedIn = event.getGameState() == GameState.LOGGED_IN;
		refresh();
	}

	private void onDisplayEvent(String message) {
		switch (message) {
			case "KEY 8":
				settings.setConfiguration(GROUP, "externalEnabled", !config.externalEnabled());
				break;
			case "KEY 9":
				var factors = HdExtendedConfig.FrameGeneration.values();
				int i = config.frameGeneration().ordinal();
				settings.setConfiguration(GROUP, "frameGeneration", factors[(i + factors.length - 1) % factors.length]);
				break;
			case "KEY 10":
				settings.setConfiguration(GROUP, "externalNeural", !config.externalNeural());
				break;
			case "KEY 11":
				settings.setConfiguration(GROUP, "externalFps", !config.externalFps());
				break;
			case "ERROR":
			case "EXIT":
				settings.setConfiguration(GROUP, "externalEnabled", false);
				if ("ERROR".equals(message))
					notifier.notify("HD Extended desativou o processamento externo. Confira o log do DEV.");
				break;
			default:
				if (message.startsWith("KEY_BUSY "))
					notifier.notify("HD Extended encontrou um atalho em uso. Ctrl+Alt+F" + message.substring(9));
		}
	}

	@Override
	protected void shutDown() {
		ExternalController controller = display;
		display = null;
		if (controller != null) controller.close();
		if (presentation != null) {
			host.unregisterScenePresentationEffect(presentation);
			presentation = null;
		}
	}
}
