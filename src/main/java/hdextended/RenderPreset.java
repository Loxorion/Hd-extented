package hdextended;

import java.util.LinkedHashMap;
import java.util.Map;

/** One-shot templates. The underlying editable values remain the source of truth. */
enum RenderPreset {
	CUSTOM("Custom", "Personalizado"),
	PERFORMANCE("Performance", "Desempenho", 67, 35, 20, 0, 0, 0, 30, 25, 20, 0, false, 0, 15, 0, 0, true, 0, 0, 25, 20, 0, 0, 0, 0, 10),
	BALANCED("Balanced", "Equilibrado", 75, 40, 40, 15, 25, 15, 65, 40, 35, 25, false, 30, 30, 25, 25, true, 25, 25, 45, 35, 45, 20, 10, 5, 25),
	QUALITY("Quality", "Qualidade", 85, 35, 50, 20, 40, 35, 85, 50, 45, 55, true, 55, 50, 50, 40, true, 35, 35, 60, 50, 65, 30, 15, 10, 40),
	ULTRA("Ultra", "Ultra", 100, 30, 55, 25, 55, 50, 100, 55, 55, 80, true, 75, 65, 75, 50, false, 45, 45, 75, 60, 75, 40, 20, 15, 55);

	final String english, portuguese;
	private final Map<String, String> values = new LinkedHashMap<>();

	RenderPreset(String english, String portuguese) {
		this.english = english;
		this.portuguese = portuguese;
	}

	RenderPreset(String english, String portuguese, int scale, int sharpness, int clarity, int bloom,
		int ao, int indirect, int water, int waves, int foam, int reflections, boolean trace,
		int clouds, int cinematic, int rays, int temporal, boolean adaptive, int exposure, int night,
		int fireLight, int fireGlow, int fireShadow, int fireHeat, int sparks, int smoke, int fireReflection) {
		this(english, portuguese);
		set("renderScale", scale == 100 ? "NATIVE" : "CUSTOM");
		set("customScale", scale);
		set("reconstruction", "OPTI_FSR");
		set("extendedSharpness", sharpness);
		set("clarity", clarity);
		set("bloom", bloom);
		set("extendedContactOcclusion", ao);
		set("indirectLight", indirect);
		set("naturalWater", water);
		set("waves", waves);
		set("foam", foam);
		set("waterReflections", reflections);
		set("traceBed", trace);
		set("volumetricClouds", clouds);
		set("cinematicLighting", cinematic);
		set("sunRays", rays);
		set("temporalAa", temporal);
		set("adaptiveQuality", adaptive);
		set("autoExposure", exposure);
		set("nightLighting", night);
		set("fireLighting", fireLight);
		set("fireGlow", fireGlow);
		set("fireShadows", fireShadow);
		set("fireHeat", fireHeat);
		set("fireSparks", sparks);
		set("fireSmoke", smoke);
		set("fireReflections", fireReflection);
	}

	private void set(String key, Object value) {
		values.put("hdextended." + key, String.valueOf(value));
	}

	Map<String, String> settings() { return Map.copyOf(values); }

	static boolean controls(String key) {
		return BALANCED.values.containsKey("hdextended." + key);
	}

	static RenderPreset matching(Map<String, String> settings) {
		for (var preset : values()) {
			if (preset != CUSTOM && settings.entrySet().containsAll(preset.values.entrySet())) return preset;
		}
		return CUSTOM;
	}

	@Override public String toString() { return english; }
}
