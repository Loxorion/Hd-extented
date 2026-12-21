package hdextended;

import hdextended.HdExtendedConfig.FrameMode;
import net.runelite.api.Client;
import net.runelite.client.callback.ClientThread;
import java.util.function.IntUnaryOperator;
import org.junit.Test;
import rs117.hd.HdPlugin;
import rs117.hd.HdPluginConfig;
import rs117.hd.overlays.FrameTimer;

import static org.mockito.Mockito.*;

/** Exercise the actual host's sync transitions without a game or monitor. */
public class FrameRateTest {
	private final IntUnaryOperator swap = mock(IntUnaryOperator.class);
	private final HdPlugin base = new HdPlugin() {
		@Override public void setupSyncMode() { applySyncMode(swap); }
	};
	private final Client client = mock(Client.class);
	private final HdExtendedConfig config = mock(HdExtendedConfig.class, CALLS_REAL_METHODS);

	private void set(String name, Object value) throws Exception {
		var field = HdPlugin.class.getDeclaredField(name);
		field.setAccessible(true);
		field.set(base, value);
	}

	private void expect(boolean unlocked, int interval, int target) {
		verify(client).setUnlockedFps(unlocked);
		verify(swap).applyAsInt(interval);
		verify(client).setUnlockedFpsTarget(target);
		clearInvocations(client, swap);
	}

	@Test public void changeModesAndRestoreOnUnload() throws Exception {
		var thread = mock(ClientThread.class);
		doAnswer(i -> { i.<Runnable>getArgument(0).run(); return null; }).when(thread).invoke(any(Runnable.class));
		set("clientThread", thread);
		set("client", client);
		set("frameTimer", mock(FrameTimer.class));
		set("isActive", true);
		set("lwjglInitialized", true);
		var hd = mock(HdPluginConfig.class);
		when(hd.fpsTarget()).thenReturn(72);
		set("config", hd);
		when(swap.applyAsInt(anyInt())).thenAnswer(i -> i.getArgument(0));
		var effect = new ScenePresentation(config) {
			@Override public void initialize() {}
			@Override public void destroyTarget() {}
			@Override public void destroyShader() {}
		};
		base.registerScenePresentationEffect(effect);
		expect(false, 0, 72);
		when(config.frameMode()).thenReturn(FrameMode.UNLOCKED);
		base.refreshFrameRate();
		expect(true, 0, 0);
		when(config.frameMode()).thenReturn(FrameMode.VSYNC);
		base.refreshFrameRate();
		expect(true, 1, 0);
		when(config.frameMode()).thenReturn(FrameMode.LIMITED);
		base.refreshFrameRate();
		expect(true, 0, 120);
		when(config.fpsLimit()).thenReturn(144, 0, 1500);
		base.refreshFrameRate();
		expect(true, 0, 144);
		base.refreshFrameRate();
		expect(true, 0, 1);
		base.refreshFrameRate();
		expect(true, 0, 999);
		when(hd.unlockFps()).thenReturn(true);
		when(hd.syncMode()).thenReturn(HdPluginConfig.SyncMode.ADAPTIVE);
		base.unregisterScenePresentationEffect(effect);
		expect(true, -1, 0);
	}
}
