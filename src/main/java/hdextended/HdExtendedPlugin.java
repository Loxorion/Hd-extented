package hdextended;

import com.google.gson.Gson;
import com.google.inject.Provides;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.events.PluginChanged;
import net.runelite.client.plugins.PluginInstantiationException;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.fps.FpsPlugin;
import net.runelite.client.ui.overlay.OverlayManager;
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

@Slf4j
@PluginDescriptor(
	name = HdExtendedConfig.DISPLAY_NAME,
	configName = "hdextended",
	description = "v" + HdExtendedConfig.VERSION + " • Requires active 117 HD. Water, lighting, FSR 1 and frame interpolation.",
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
	@Inject private Gson gson;
	@Inject private PluginManager plugins;
	@Inject private OverlayManager overlays;
	private OutputCounter counter;
	private GraphicsPanel panel;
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
		if (!baseActive()) {
			// RuneLite registers the plugin on the event bus after startUp returns.
			SwingUtilities.invokeLater(this::disableCompanion);
			return;
		}
		counter = new OutputCounter(client, overlays);
		counter.start();
		panel = new GraphicsPanel(gson, config, settings);
		var root = SwingUtilities.getRootPane(client.getCanvas());
		panel.start(root == null ? null : root.getContentPane());
		display = new ExternalController(this::onDisplayEvent);
		presentation = new ScenePresentation(config, panel::resolution, display);
		try {
			presentation.fireSources(FireSources.existing((HdPlugin) host));
		} catch (RuntimeException ex) {
			log.warn("HD Extended fire source access unavailable.", ex);
		}
		host.registerScenePresentationEffect(presentation);
		loggedIn = client.getGameState() == GameState.LOGGED_IN;
		applyProfile();
	}

	private boolean baseActive() {
		return host instanceof HdPlugin && plugins.isPluginActive((HdPlugin) host)
			&& plugins.isPluginEnabled((HdPlugin) host);
	}

	private void disableCompanion() {
		if (!plugins.isPluginActive(this)) return;
		plugins.setPluginEnabled(this, false);
		try {
			plugins.stopPlugin(this);
		} catch (PluginInstantiationException e) {
			log.warn("Failed to stop HD Extended", e);
		}
		notifier.notify(pt() ? "Ative o 117 HD antes do 117hd Extended." : "Enable 117 HD before 117hd Extended.");
	}

	private boolean pt() {
		return config.language() == HdExtendedConfig.Language.PORTUGUESE;
	}

	@Subscribe
	public void onPluginChanged(PluginChanged event) {
		if (event.getPlugin() == host && !event.isLoaded()) disableCompanion();
		if (event.getPlugin() instanceof FpsPlugin && counter != null) counter.nativeChanged(event.isLoaded());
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
		if (controller == null) return;
		controller.update(config, loggedIn);
		if (!loggedIn || !config.externalEnabled() || config.colorMode() == HdExtendedConfig.ColorMode.NORMAL)
			SwingUtilities.invokeLater(() -> { if (panel != null) panel.colorStatus(null); });
		if (!showOutput()) SwingUtilities.invokeLater(() -> {
			if (counter != null && !showOutput()) counter.clear();
		});
	}

	private boolean showOutput() {
		return loggedIn && config.externalEnabled()
			&& config.frameGeneration() != HdExtendedConfig.FrameGeneration.OFF;
	}

	@Subscribe
	public void onProfileChanged(ProfileChanged event) {
		if (panel != null) panel.refresh();
		if (presentation != null) host.refreshFrameRate();
		applyProfile();
	}

	@Subscribe
	public void onConfigChanged(ConfigChanged event) {
		if (!GROUP.equals(event.getGroup())) return;
		if (presentation != null && ("frameMode".equals(event.getKey()) || "fpsLimit".equals(event.getKey())))
			host.refreshFrameRate();
		GraphicsPanel current = panel;
		if (current != null) {
			if ("language".equals(event.getKey())) current.refresh();
			else if ("colorMode".equals(event.getKey())) { SwingUtilities.invokeLater(() -> current.colorStatus(null)); current.settingsChanged(event.getKey()); }
			else current.settingsChanged(event.getKey());
		}
		refresh();
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged event) {
		loggedIn = event.getGameState() == GameState.LOGGED_IN;
		refresh();
	}

	private void onDisplayEvent(String message) {
		if (message.startsWith("COLOR ")) {
			if (panel != null && loggedIn) panel.colorStatus(message.substring(6));
			if ("COLOR SDR_FALLBACK".equals(message))
				notifier.notify(pt() ? "HDR indisponível neste monitor. Verifique se o HDR está ativo no Windows."
					: "HDR unavailable on this monitor. Check that Windows HDR is active.");
			return;
		}
		if (message.startsWith("TIMING ")) {
			if (panel != null && loggedIn && config.externalEnabled()) panel.timing(message.substring(7));
			return;
		}
		if (message.startsWith("FPS ")) {
			if (counter != null && showOutput()) counter.sample(message.substring(4));
			return;
		}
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
			case "BORDER_REQUIRED":
				settings.setConfiguration(GROUP, "externalEnabled", false);
				notifier.notify(pt() ? "O Windows não autorizou a captura sem borda. Processamento externo desligado."
					: "Windows did not allow borderless capture. External processing disabled.");
				break;
			case "ERROR":
			case "EXIT":
				settings.setConfiguration(GROUP, "externalEnabled", false);
				if ("ERROR".equals(message))
					notifier.notify(pt() ? "117hd Extended desativou o processamento externo. Confira o log do DEV."
						: "117hd Extended disabled external processing. Check the DEV log.");
				break;
			default:
				if (message.startsWith("KEY_BUSY "))
					notifier.notify((pt() ? "Atalho em uso. " : "Shortcut already in use. ") + "Ctrl+Alt+F" + message.substring(9));
		}
	}

	@Override
	protected void shutDown() {
		ExternalController controller = display;
		display = null;
		if (controller != null) controller.close();
		if (counter != null) counter.close();
		counter = null;
		if (panel != null) panel.close();
		panel = null;
		if (presentation != null) {
			host.unregisterScenePresentationEffect(presentation);
			presentation = null;
		}
	}
}
