package hdextended;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.Range;
import net.runelite.client.config.Units;

@ConfigGroup("hdextended")
public interface HdExtendedConfig extends Config {
	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@ConfigItem(
		keyName = "extendedSharpness",
		name = "Adaptive scene sharpening",
		description = "Enhances details in the 117 HD scene. Zero disables sharpening.",
		position = 0
	)
	default int extendedSharpness() {
		return 35;
	}

	@Range(min = 0, max = 100)
	@Units(Units.PERCENT)
	@ConfigItem(
		keyName = "extendedContactOcclusion",
		name = "Contact ambient occlusion (experimental)",
		description = "Adds contact shading from 117 HD scene depth. Available with its modern renderer.",
		position = 1
	)
	default int extendedContactOcclusion() {
		return 0;
	}
}
