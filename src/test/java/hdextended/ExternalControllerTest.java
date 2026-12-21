package hdextended;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import net.runelite.client.config.ConfigItem;
import org.junit.Test;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public class ExternalControllerTest {
	private static final class Settings implements HdExtendedConfig {
		int strength = 65;
		boolean enabled, neural, split, adaptive = true;
		FrameGeneration factor = FrameGeneration.X4;
		ColorMode color = ColorMode.NORMAL;
		public ColorMode colorMode() { return color; }

		public int neuralStrength() { return strength; }
		public boolean externalEnabled() { return enabled; }
		public boolean adaptiveFrames() { return adaptive; }
		public boolean externalNeural() { return neural; }
		public FrameGeneration frameGeneration() { return factor; }
		public Preview preview() { return split ? Preview.SPLIT : Preview.NORMAL; }
	}

	@Test
	public void externalSection() {
		var keys = Arrays.stream(HdExtendedConfig.class.getDeclaredMethods())
			.map(m -> m.getAnnotation(ConfigItem.class))
			.filter(item -> item != null && item.section().equals(HdExtendedConfig.EXTERNAL))
			.map(ConfigItem::keyName).collect(Collectors.toSet());
		assertEquals(Set.of("externalEnabled", "frameGeneration", "adaptiveFrames", "externalNeural",
			"neuralStrength", "externalAutoStart", "colorMode"), keys);
		var s = new Settings();
		assertArrayEquals(new byte[] {1, 2, 4, 65}, ExternalController.packet(s, false));
		s.enabled = s.neural = s.split = true;
		s.factor = HdExtendedConfig.FrameGeneration.X3;
		s.strength = 258;
		assertArrayEquals(new byte[] {1, 55, 3, 100}, ExternalController.packet(s, true));
		s.strength = -5;
		s.adaptive = false;
		s.factor = HdExtendedConfig.FrameGeneration.OFF;
		assertArrayEquals(new byte[] {1, 37, 1, 0}, ExternalController.packet(s, false));
		s.color = HdExtendedConfig.ColorMode.FORCE_HDR;
		assertArrayEquals(new byte[] {1, 101, 1, 0}, ExternalController.packet(s, false));
		s.color = HdExtendedConfig.ColorMode.FORCE_SDR;
		assertArrayEquals(new byte[] {1, (byte)165, 1, 0}, ExternalController.packet(s, false));
	}

	// A newly rebuilt Windows binary can take several seconds to start on first use.
	@Test(timeout = 45000)
	public void pipeRoundTripAndParentClosure() throws Exception {
		assumeTrue(System.getProperty("os.name").startsWith("Windows"));
		Path helper = Path.of(System.getProperty("hdextended.display")).toAbsolutePath();
		Process child = ExternalController.launch(helper, true);
		try (var reply = new BufferedReader(new InputStreamReader(child.getInputStream(), StandardCharsets.US_ASCII))) {
			assertEquals("READY 1", reply.readLine());
			Settings s = new Settings();
			s.enabled = true;
			try (var commands = child.getOutputStream()) {
				var mask = InterfaceMask.encode(new int[128 * 80], 128, 80, 10, 20, 256, 160, 320, 200);
				commands.write(mask, 0, 32);
				commands.flush();
				commands.write(mask, 32, mask.length - 32);
				commands.flush();
				assertEquals("MASK OK", reply.readLine());
				for (var factor : HdExtendedConfig.FrameGeneration.values()) {
					s.factor = factor;
					s.strength = 10 * factor.factor;
					s.neural = s.split = factor.factor > 2;
					s.adaptive = !s.neural;
					commands.write(ExternalController.packet(s, true));
					commands.flush();
					assertEquals("STATE " + (s.neural ? 53 : 19) + " " + factor.factor + " " + s.strength,
						reply.readLine());
				}
				s.enabled = false;
				commands.write(ExternalController.packet(s, false));
				commands.flush();
				assertEquals("STATE 36 8 80", reply.readLine());
			}
			assertTrue(child.waitFor(3, TimeUnit.SECONDS));
			assertEquals(0, child.exitValue());
		} finally {
			if (child.isAlive()) child.destroy();
		}
	}
}
