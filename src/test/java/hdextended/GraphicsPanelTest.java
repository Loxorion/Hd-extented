package hdextended;

import hdextended.HdExtendedConfig.Language;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigDescriptor;
import net.runelite.client.config.ConfigManager;
import org.junit.Test;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class GraphicsPanelTest {
	private final ConfigManager settings = mock(ConfigManager.class);
	private HdExtendedConfig.FrameMode mode = HdExtendedConfig.FrameMode.INHERIT;
	private Language language = Language.ENGLISH;
	private final HdExtendedConfig config = new HdExtendedConfig() {
		@Override public FrameMode frameMode() { return mode; }
		@Override public Language language() { return language; }
	};
	private Container nativePanel;

	// Exercise RuneLite's pinned ConfigPanel without starting a client or using a live profile.
	private Container buildPanel() throws ReflectiveOperationException {
		when(settings.getConfigDescriptor(config)).thenCallRealMethod();
		when(settings.getConfiguration("hdextended", "frameMode")).thenReturn("INHERIT");
		when(settings.getConfiguration("hdextended", "renderScale")).thenReturn("INHERIT");
		when(settings.getConfiguration("hdextended", "preview")).thenReturn("NORMAL");
		when(settings.getConfiguration("hdextended", "frameGeneration")).thenReturn("OFF");
		when(settings.getConfiguration("hdextended", "reconstruction")).thenReturn("STANDARD");
		when(settings.getConfiguration("hdextended", "colorMode")).thenReturn("NORMAL");
		when(settings.getConfiguration("hdextended", "language")).thenAnswer(i -> language.name());
		String prefix = "net.runelite.client.plugins.config.";
		Class<?> type = Class.forName(prefix + "ConfigPanel");
		var constructor = type.getDeclaredConstructors()[0];
		constructor.setAccessible(true);
		Object[] args = new Object[constructor.getParameterCount()];
		for (int i = 0; i < args.length; i++)
			if (constructor.getParameterTypes()[i] == ConfigManager.class) args[i] = settings;
		Container panel = (Container) constructor.newInstance(args);
		Class<?> descriptor = Class.forName(prefix + "PluginConfigurationDescriptor");
		var create = descriptor.getDeclaredConstructor(String.class, String.class, String[].class, Config.class, ConfigDescriptor.class);
		create.setAccessible(true);
		var init = type.getDeclaredMethod("init", descriptor);
		init.setAccessible(true);
		init.invoke(panel, create.newInstance(HdExtendedConfig.DISPLAY_NAME, "DEV", new String[0], config, settings.getConfigDescriptor(config)));
		return panel;
	}

	private void collect(Container root, List<String> strings) {
		for (Component c : root.getComponents()) {
			if (c instanceof JLabel) strings.add(((JLabel) c).getText());
			if (c instanceof JButton) strings.add(((JButton) c).getText());
			if (c instanceof Container) collect((Container) c, strings);
		}
	}

	private JComboBox<?> findLanguage(Container root) {
		for (Component c : root.getComponents()) {
			if (c instanceof JComboBox && ((JComboBox<?>) c).getSelectedItem() instanceof Language)
				return (JComboBox<?>) c;
			if (c instanceof Container) {
				var found = findLanguage((Container) c);
				if (found != null) return found;
			}
		}
		return null;
	}

	private Container findLimit(Container root) {
		for (Component c : root.getComponents()) {
			if (c instanceof JLabel && "FPS limit".equals(((JLabel) c).getText())) return root;
			if (c instanceof Container) {
				var row = findLimit((Container) c);
				if (row != null) return row;
			}
		}
		return null;
	}

	private JButton twitchButton(Container root) {
		for (Component child : root.getComponents()) {
			if (child instanceof JButton && "hdextended.twitch".equals(child.getName()))
				return (JButton) child;
			if (child instanceof Container) {
				JButton button = twitchButton((Container) child);
				if (button != null) return button;
			}
		}
		return null;
	}

	private void check(String... names) {
		List<String> strings = new ArrayList<>();
		collect(nativePanel, strings);
		for (String name : names) assertTrue(name + " missing " + strings, strings.contains(name));
	}

	@Test public void nativePanelIsLocalizedWithoutChangingKeys() throws Exception {
		assertEquals(Language.ENGLISH, new HdExtendedConfig() {}.language());
		var clicked = new java.util.concurrent.atomic.AtomicReference<String>();
		GraphicsPanel view = new GraphicsPanel(new com.google.gson.Gson(), config, settings, clicked::set);
		doAnswer(i -> {
			language = Language.valueOf(i.getArgument(2));
			view.refresh();
			return null;
		}).when(settings).setConfiguration(eq("hdextended"), eq("language"), anyString());
		try {
			SwingUtilities.invokeAndWait(() -> {
				view.start(null);
				try { nativePanel = buildPanel(); }
				catch (ReflectiveOperationException e) { throw new AssertionError(e); }
			});
			SwingUtilities.invokeAndWait(() -> {
				check(HdExtendedConfig.DISPLAY_NAME + " v" + HdExtendedConfig.VERSION, "Language", "Water", "Atmosphere and weather", "Volumetric clouds", "Cinematic lighting", "Volumetric sun rays", "Temporal antialiasing", "Adaptive 4K quality", "Auto exposure", "Night lighting", "SDR/HDR output", "Fire and lighting", "Fire lighting", "Flame glow", "Fire shadows", "Heat distortion", "Embers and sparks", "Fire smoke", "Fire reflections", "Save", "Load", "Import…", "Export…", "Desenvolvido por Loxorion.", "Twitch.tv/Loxorion");
				JButton twitch = twitchButton(nativePanel);
				assertNotNull(twitch);
				assertEquals("About", ((javax.swing.border.TitledBorder) ((JPanel) twitch.getParent()).getBorder()).getTitle());
				twitch.doClick();
				assertEquals("https://www.twitch.tv/Loxorion", clicked.get());
				view.timing("4321 8333 60 3");
				check("<html>Capture → output 4.3 ms<br>P95 interval 8.3 ms</html>");
				var row = findLimit(nativePanel);
				assertNotNull(row);
				assertFalse(row.isVisible());
				mode = HdExtendedConfig.FrameMode.LIMITED;
				view.translate(nativePanel, false, true);
				assertTrue(row.isVisible());
				mode = HdExtendedConfig.FrameMode.VSYNC;
				view.translate(nativePanel, false, true);
				assertFalse(row.isVisible());
				findLanguage(nativePanel).setSelectedItem(Language.PORTUGUESE);
				verify(settings).setConfiguration("hdextended", "language", "PORTUGUESE");
			});
			SwingUtilities.invokeAndWait(() -> {
				check("<html>Captura → saída 4,3 ms<br>Intervalo P95 8,3 ms</html>");
				check("Idioma", "Água", "Atmosfera e clima", "Nuvens volumétricas", "Iluminação cinematográfica", "Raios solares volumétricos", "Antialiasing temporal", "Qualidade adaptativa 4K", "Exposição automática", "Iluminação noturna", "Saída SDR/HDR", "Fogo e iluminação", "Luz do fogo", "Brilho das chamas", "Sombras do fogo", "Distorção térmica", "Brasas e faíscas", "Fumaça", "Reflexos do fogo", "Desenvolvido por Loxorion.", "Twitch.tv/Loxorion", "Predefinição", "Escala", "Visibilidade ao longe", "Névoa suave", "Início da névoa", "FPS do jogo", "Modo de FPS", "Limite de FPS", "Salvar", "Carregar", "Importar…", "Exportar…", "Nitidez", "Multiplicador adaptativo");
				assertEquals("Sobre", ((javax.swing.border.TitledBorder) ((JPanel) twitchButton(nativePanel).getParent()).getBorder()).getTitle());
				assertEquals("Comparar", GraphicsPanel.option(HdExtendedConfig.Preview.SPLIT, true));
				try { nativePanel = buildPanel(); }
				catch (ReflectiveOperationException e) { throw new AssertionError(e); }
			});
			SwingUtilities.invokeAndWait(() -> {
				check("Idioma", "Água", "Salvar", "Voltar");
				findLanguage(nativePanel).setSelectedItem(Language.ENGLISH);
			});
			SwingUtilities.invokeAndWait(() -> check("Language", "Water", "Preset", "Scale", "Horizon clarity", "Soft mist", "Mist start", "Game FPS", "FPS mode", "FPS limit", "Save", "Sharpness", "Adaptive multiplier"));
		} finally {
			SwingUtilities.invokeAndWait(view::close);
		}
	}
}
