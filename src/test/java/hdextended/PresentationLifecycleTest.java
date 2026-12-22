package hdextended;

import com.google.gson.Gson;
import java.awt.Canvas;
import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import javax.swing.SwingUtilities;
import net.runelite.api.Client;
import net.runelite.client.Notifier;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.events.PluginChanged;
import net.runelite.client.plugins.PluginManager;
import net.runelite.client.plugins.fps.FpsOverlay;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayManager;
import org.junit.Test;
import rs117.hd.HdPlugin;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class PresentationLifecycleTest {
	@Test public void oneCounterFromStartupToShutdown() throws Exception {
		var manager = mock(OverlayManager.class);
		var client = mock(Client.class);
		when(client.getRealDimensions()).thenReturn(new Dimension(800, 600));
		when(client.getFPS()).thenReturn(60);
		var nativeFps = mock(FpsOverlay.class);
		List<Overlay> shown = new ArrayList<>();
		shown.add(nativeFps);
		when(manager.removeIf(any())).thenAnswer(i -> shown.removeIf(i.<Predicate<Overlay>>getArgument(0)));
		when(manager.add(any())).thenAnswer(i -> shown.add(i.getArgument(0)));
		when(manager.remove(any())).thenAnswer(i -> shown.remove(i.<Overlay>getArgument(0)));
		SwingUtilities.invokeAndWait(() -> {
			var counter = new OutputCounter(client, manager);
			try {
				counter.start();
				assertEquals(List.of(counter), shown);
				counter.sample("240");
				counter.sample("239");
				assertEquals(List.of(counter), shown);
				var image = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
				var graphics = image.createGraphics();
				counter.render(graphics);
				graphics.dispose();
				int yellow = 0;
				for (int y = 0; y < 600; y++) for (int x = 0; x < 800; x++) {
					if ((image.getRGB(x,y) & 0xffffff) == 0xffff00) {
						assertTrue(x > 700 && y < 30);
						yellow++;
					}
				}
				assertTrue(yellow > 0);
				verify(client, never()).getFPS();
				counter.sample("0");
				assertEquals(List.of(counter), shown);
				var fallback = image.createGraphics();
				counter.render(fallback);
				fallback.dispose();
				verify(client).getFPS();
			} finally { counter.close(); }
			assertEquals(List.of(nativeFps), shown);
			counter.start();
			counter.nativeChanged(false);
			counter.close();
			assertTrue(shown.isEmpty());
		});
	}

	@Test public void noStartupWithoutActive117AndStopOnUnload() throws Exception {
		var plugin = new HdExtendedPlugin();
		var base = mock(HdPlugin.class);
		var manager = mock(PluginManager.class);
		var client = mock(Client.class);
		when(client.getCanvas()).thenReturn(new Canvas());
		when(manager.isPluginActive(plugin)).thenReturn(true);
		when(manager.isPluginEnabled(base)).thenReturn(true);
		var deps = java.util.Map.of("host", base, "plugins", manager, "client", client,
			"gson", new Gson(), "settings", mock(ConfigManager.class), "overlays", mock(OverlayManager.class),
			"notifier", mock(Notifier.class), "config", new HdExtendedConfig() {});
		for (var dep : deps.entrySet()) {
			var field = HdExtendedPlugin.class.getDeclaredField(dep.getKey());
			field.setAccessible(true);
			field.set(plugin, dep.getValue());
		}
		SwingUtilities.invokeAndWait(plugin::startUp);
		SwingUtilities.invokeAndWait(() -> {});
		verify(manager).setPluginEnabled(plugin, false);
		verify(manager).stopPlugin(plugin);
		verify(base, never()).registerScenePresentationEffect(any());
		when(manager.isPluginActive(base)).thenReturn(true);
		try {
			SwingUtilities.invokeAndWait(plugin::startUp);
			verify(base).registerScenePresentationEffect(any());
			SwingUtilities.invokeAndWait(() -> plugin.onPluginChanged(new PluginChanged(base, false)));
			verify(manager, times(2)).stopPlugin(plugin);
			verify(manager, never()).setPluginEnabled(base, true);
		} finally {
			SwingUtilities.invokeAndWait(plugin::shutDown);
		}
		verify(base).unregisterScenePresentationEffect(any());
	}
}
