package rs117.hd;

import com.google.inject.Guice;
import hdextended.HdExtendedConfig;
import hdextended.HdExtendedPlugin;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.plugins.PluginDependency;
import net.runelite.client.plugins.PluginDescriptor;
import org.junit.Assert;
import org.junit.Test;
import rs117.hd.api.ScenePresentationHost;

public class CompanionBridgeTest {
	@Test
	public void companionDependsOn117Hd() {
		PluginDescriptor descriptor = HdExtendedPlugin.class.getAnnotation(PluginDescriptor.class);
		Assert.assertEquals("117hd Extended", descriptor.name());
		Assert.assertEquals("hdextended", descriptor.configName());
		Assert.assertEquals(0, descriptor.conflicts().length);
		Assert.assertEquals(HdPlugin.class, HdExtendedPlugin.class.getAnnotation(PluginDependency.class).value());
		Assert.assertEquals("117 HD", HdPlugin.class.getAnnotation(PluginDescriptor.class).name());
	}

	@Test
	public void companionKeepsExistingSettingsAndDefaultsToNormalView() {
		var keys = java.util.Arrays.stream(HdExtendedConfig.class.getDeclaredMethods())
			.map(method -> method.getAnnotation(ConfigItem.class))
			.filter(java.util.Objects::nonNull)
			.map(ConfigItem::keyName)
			.collect(java.util.stream.Collectors.toSet());
		Assert.assertEquals(java.util.Set.of("extendedSharpness", "extendedContactOcclusion", "clarity", "bloom", "preview", "indirectLight", "waterReflections", "naturalWater", "waves", "foam", "traceBed", "reconstruction", "frameGeneration",
			"softMist", "mistStart", "frameMode", "fpsLimit", "language", "customScale", "renderScale", "horizonClarity", "externalEnabled", "adaptiveFrames", "externalNeural", "neuralStrength", "externalAutoStart", "volumetricClouds", "cinematicLighting", "sunRays", "temporalAa", "adaptiveQuality", "autoExposure", "nightLighting", "colorMode", "fireLighting", "fireGlow", "fireShadows", "fireHeat", "fireSparks", "fireSmoke", "fireReflections"), keys);
		HdExtendedConfig defaults = new HdExtendedConfig() {};
		Assert.assertEquals(HdExtendedConfig.Preview.NORMAL, defaults.preview());
		Assert.assertFalse(defaults.traceBed());
		Assert.assertArrayEquals(new HdExtendedConfig.Preview[] { HdExtendedConfig.Preview.NORMAL,
			HdExtendedConfig.Preview.SPLIT }, HdExtendedConfig.Preview.values());
		Assert.assertFalse(defaults.externalEnabled());
		Assert.assertTrue(defaults.adaptiveFrames());
		Assert.assertEquals(HdExtendedConfig.FrameGeneration.X4, defaults.frameGeneration());
		Assert.assertEquals(HdExtendedConfig.Reconstruction.STANDARD, defaults.reconstruction());
		Assert.assertTrue(defaults.clarity() > 0);
		Assert.assertTrue(defaults.bloom() > 0);
	}

	@Test
	public void coverageExcludesSpecialLiquidsAndIce() {
		var type = new rs117.hd.scene.water_types.WaterType();
		for (String name : new String[] { "ICE", "ICE_FLAT", "BLOOD", "BLACK_TAR_FLAT", "POISON_WASTE", "TRANSPARENT" }) {
			type.name = name;
			Assert.assertFalse(name, type.isNaturalWater());
		}
		for (String name : new String[] { "WATER", "WATER_ICY", "CAVE_WATER", "SWAMP_WATER_FLAT" }) {
			type.name = name;
			Assert.assertTrue(name, type.isNaturalWater());
		}
	}

	@Test
	public void publicModuleExposesExistingRenderer() {
		HdPlugin base = new HdPlugin();
		var injector = Guice.createInjector(base.getPublicModule());
		Assert.assertSame(base, injector.getInstance(ScenePresentationHost.class));
	}
}
