package hdextended;

import java.awt.Frame;
import java.io.InputStream;
import java.util.Properties;
import javax.swing.SwingUtilities;
import lombok.extern.slf4j.Slf4j;
import net.runelite.client.RuneLite;
import net.runelite.client.RuneLiteProperties;
import net.runelite.client.externalplugins.ExternalPluginManager;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.jagexauth.JagexAuthPlugin;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.NavigationButton;
import rs117.hd.HdPlugin;
import rs117.hd.utils.Props;

@Slf4j
@SuppressWarnings("unchecked")
public class HdPluginTest
{
	public static void main(String[] args) throws Exception
	{
		log.warn(
			"If this is your first time using the HdPluginTest run configuration, " +
			"this window will filter on WARN-level logging by default"
		);

		Props.DEVELOPMENT = true;
		Props.set("rlhd.resource-path", "src/main/resources");
		ClassLoader.getSystemClassLoader().setDefaultAssertionStatus(true);
		useLatestPluginHub();
		ExternalPluginManager.loadBuiltin(HdPlugin.class, HdExtendedPlugin.class);
		RuneLite.main(args);
		showTestClient();
	}

	private static void showTestClient()
	{
		if (RuneLite.getInjector() == null)
		{
			log.error("RuneLite development client failed to initialize.");
			return;
		}

		var injector = RuneLite.getInjector();
		var manager = injector.getInstance(PluginManager.class);
		var hd = manager.getPlugins().stream().filter(HdPlugin.class::isInstance).findFirst();
		var extended = manager.getPlugins().stream().filter(HdExtendedPlugin.class::isInstance).findFirst();
		var auth = manager.getPlugins().stream().filter(JagexAuthPlugin.class::isInstance).findFirst();
		log.info("117 HD loaded: {}", hd.isPresent());
		log.info("HD Extended loaded: {}", extended.isPresent());
		log.info("Plugin Hub entries in the test profile: {}", injector.getInstance(ExternalPluginManager.class).getInstalledExternalPlugins().size());
		log.info("Jagex Accounts panel active: {}", auth.map(manager::isPluginActive).orElse(false));
		boolean useExistingSession = System.getProperty("runelite.credentials.path") != null;
		if (useExistingSession)
			log.info("Development launch is using the existing RuneLite credentials file in place.");

		SwingUtilities.invokeLater(() -> {
			for (Frame frame : Frame.getFrames())
			{
				if (frame.isVisible() && frame.getTitle().startsWith("RuneLite"))
					frame.setTitle("RuneLite - " + HdExtendedConfig.DISPLAY_NAME + " (TESTE)");
			}

			if (!useExistingSession && auth.map(manager::isPluginActive).orElse(false))
			{
				// Open the existing RuneLite authentication panel by its registered panel ID.
				var accounts = NavigationButton.builder()
					.id("net.runelite.client.plugins.jagexauth.JagexAuthPanel")
					.build();
				injector.getInstance(ClientToolbar.class).openPanel(accounts);
				log.info("Opened official Jagex Accounts panel for HD Extended development.");
			}
		});
	}

	private static void useLatestPluginHub()
	{
		if (System.getProperty("runelite.pluginhub.version") == null)
		{
			try
			{
				Properties props = new Properties();
				try (InputStream in = RuneLiteProperties.class.getResourceAsStream("runelite.properties"))
				{
					props.load(in);
				}

				String version = props.getProperty("runelite.pluginhub.version");
				String[] parts = version.split("[.-]");
				if (parts.length > 3 && parts[3].equals("SNAPSHOT"))
				{
					int patch = Integer.parseInt(parts[2]) - 1;
					version = parts[0] + "." + parts[1] + "." + patch;
					log.info("Detected SNAPSHOT version with no manually specified plugin-hub version. " +
							"Setting runelite.pluginhub.version to {}", version);
					System.setProperty("runelite.pluginhub.version", version);
				}
			}
			catch (Exception ex)
			{
				log.error("Failed to automatically use latest plugin-hub version", ex);
			}
		}
	}
}
