package hdextended;

import java.nio.file.Files;
import java.util.Map;
import net.runelite.client.config.ConfigManager;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import rs117.hd.HdPluginConfig;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class GraphicsProfilesTest {
	@Rule public TemporaryFolder folder = new TemporaryFolder();
	private final GraphicsProfiles profiles = new GraphicsProfiles(new com.google.gson.Gson(), new HdExtendedConfig() {
		public int waves() { return 89; }
		public boolean externalEnabled() { return true; }
		public Language language() { return Language.PORTUGUESE; }
	}, mock(HdPluginConfig.class, CALLS_REAL_METHODS));

	@Test public void currentVersionInSettings() throws Exception {
		var props = new java.util.Properties();
		try (var input = Files.newInputStream(java.nio.file.Path.of("runelite-plugin.properties"))) {
			props.load(input);
		}
		assertEquals(props.getProperty("version"), HdExtendedConfig.VERSION);
		assertEquals(HdExtendedConfig.DISPLAY_NAME, props.getProperty("displayName"));
		assertEquals("Loxorion", props.getProperty("author"));
	}

	@Test public void presetsAndScaleLimits() {
		for (var template : RenderPreset.values()) {
			if (template == RenderPreset.CUSTOM) continue;
			var manager = mock(ConfigManager.class);
			var values = template.settings();
			assertEquals(template, RenderPreset.matching(values));
			assertFalse(values.containsKey("hdextended.externalEnabled"));
			assertFalse(values.containsKey("hdextended.frameGeneration"));
			assertFalse(values.containsKey("hdextended.language"));
			profiles.apply(manager, values);
			verify(manager).setConfiguration("hdextended", "reconstruction", "OPTI_FSR");
			var edited = new java.util.HashMap<>(values);
			edited.put("hdextended.waves", "90");
			assertEquals(RenderPreset.CUSTOM, RenderPreset.matching(edited));
		}
		assertEquals(.70f, HdExtendedConfig.RenderScale.INHERIT.factor(.70f, 1080, 100), 0f);
		assertEquals(1f, HdExtendedConfig.RenderScale.UHD.factor(.75f, 900, 100), 0f);
		assertEquals(1f, HdExtendedConfig.RenderScale.NATIVE.factor(.60f, 1440, 125), 0f);
		assertEquals(1.25f, HdExtendedConfig.RenderScale.CUSTOM.factor(.60f, 1440, 125), 0f);
		assertEquals(.5f, HdExtendedConfig.RenderScale.CUSTOM.factor(1f, 720, -3), 0f);
		assertEquals(1.5f, HdExtendedConfig.RenderScale.CUSTOM.factor(1f, 720, 300), 0f);
	}

	@Test public void roundTrip() throws Exception {
		var file = folder.getRoot().toPath().resolve("Água.json");
		profiles.save(file, false);
		var loaded = profiles.read(file);
		assertEquals(profiles.snapshot(), loaded);
		assertEquals("89", loaded.get("hdextended.waves"));
		assertEquals("45", loaded.get("hdextended.volumetricClouds"));
		assertEquals("45", loaded.get("hdextended.cinematicLighting"));
		assertEquals("40", loaded.get("hdextended.sunRays"));
		assertEquals("25", loaded.get("hdextended.temporalAa"));
		assertEquals("true", loaded.get("hdextended.adaptiveQuality"));
		assertEquals("35", loaded.get("hdextended.autoExposure"));
		assertEquals("35", loaded.get("hdextended.nightLighting"));
		assertEquals("NORMAL", loaded.get("hdextended.colorMode"));
		assertEquals("55", loaded.get("hdextended.fireLighting"));
		assertEquals("40", loaded.get("hdextended.fireReflections"));
		assertEquals("80", loaded.get("hdextended.horizonClarity"));
		assertEquals("18", loaded.get("hdextended.softMist"));
		assertEquals("28", loaded.get("hdextended.mistStart"));
		assertEquals("INHERIT", loaded.get("hdextended.frameMode"));
		assertEquals("120", loaded.get("hdextended.fpsLimit"));
		assertEquals("X4", loaded.get("hdextended.frameGeneration"));
		assertTrue(loaded.containsKey("hd.drawDistance"));
		assertTrue(loaded.size() > 60);
		assertFalse(loaded.keySet().stream().anyMatch(k -> k.matches(".*(language|externalEnabled|externalAutoStart|[lL]atitude|[lL]ongitude|LatLon|assword).*")));
		profiles.save(file, true);
		assertEquals(loaded, profiles.read(file));
		String json = Files.readString(file);
		Files.writeString(file, json.replace("\"X4\"", "\"X8\""));
		assertEquals("X8", profiles.read(file).get("hdextended.frameGeneration"));
		Files.writeString(file, json.replace("\"settings\": {", "\"settings\": {\"hdextended.externalFps\":\"false\","));
		assertEquals(loaded, profiles.read(file));
		Files.writeString(file, json.replace("\"settings\": {", "\"settings\": {"
			+ "\"hdextended.trees3d\":\"45\",\"hdextended.grass3d\":\"35\","
			+ "\"hdextended.plants3d\":\"40\",\"hdextended.materialDetail\":\"40\","
			+ "\"hdextended.natureDistance\":\"18\",\"hdextended.wetSurfaces\":\"30\","));
		assertEquals(loaded, profiles.read(file));
	}

	@Test public void unexpectedSettingsAndOutOfRangeValuesFailBeforeChanges() throws Exception {
		var manager = mock(ConfigManager.class);
		for (var invalid : Map.of("hdextended.waves","101","hdextended.foam","-2","hdextended.traceBed","notTrue",
				"hdextended.frameGeneration","X9","hdextended.language","ENGLISH","hdextended.externalEnabled","true",
				"runelite.hdplugin","false","hd.preciseLatLon","x").entrySet()) {
			var data = profiles.snapshot();
			data.put(invalid.getKey(), invalid.getValue());
			try {
				profiles.apply(manager, data);
				fail(invalid.getKey());
			} catch (IllegalArgumentException expected) { }
		}
		verifyNoInteractions(manager);
		profiles.apply(manager, Map.of("hdextended.waves","30", "hdextended.foam","40"));
		verify(manager).setConfiguration("hdextended","waves","30");
		verify(manager, never()).setConfiguration("hdextended","foam","40");
	}

	@Test public void rejectMalformedFile() throws Exception {
		var file = folder.newFile().toPath();
		for (String json : new String[]{"{}", "a".repeat(65537),
			"{\"format\":\"HD-Extended/2\",\"settings\":{\"hdextended.foam\":\"34\"}}",
			"{\"format\":\"HD-Extended/1\",\"settings\":{\"hdextended.foam\":\"34\",\"hdextended.foam\":\"44\"}}"}) {
			Files.writeString(file, json);
			try {
				profiles.read(file);
				fail();
			} catch (java.io.IOException | IllegalArgumentException expected) { }
		}
	}
}
