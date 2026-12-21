package hdextended;

import java.util.LinkedHashMap;
import java.util.Map;

/** One-shot templates. The underlying editable values remain the source of truth. */
enum RenderPreset {
	CUSTOM("Custom", "Personalizado"),
	PERFORMANCE("Performance", "Desempenho", 67, 35, 20, 0, 0, 0, 30, 25, 20, 0, false, 0, 0, 15, 0, 0, 0, 10, 0, 8),
	BALANCED("Balanced", "Equilibrado", 75, 40, 40, 15, 25, 15, 65, 40, 35, 25, false, 30, 20, 30, 35, 25, 30, 25, 25, 14),
	QUALITY("Quality", "Qualidade", 85, 35, 50, 20, 40, 35, 85, 50, 45, 55, true, 55, 45, 50, 60, 45, 55, 45, 50, 20),
	ULTRA("Ultra", "Ultra", 100, 30, 55, 25, 55, 50, 100, 55, 55, 80, true, 75, 65, 65, 85, 70, 80, 70, 75, 26);

	final String english, portuguese;
	private final Map<String, String> values = new LinkedHashMap<>();

	RenderPreset(String english, String portuguese) {
		this.english = english;
		this.portuguese = portuguese;
	}

	RenderPreset(String english, String portuguese, int scale, int sharpness, int clarity, int bloom,
		int ao, int indirect, int water, int waves, int foam, int reflections, boolean trace,
		int clouds, int wetness, int cinematic, int trees, int grass, int plants, int relief, int rays, int lod) {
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
		set("wetSurfaces", wetness);
		set("cinematicLighting", cinematic);
		set("trees3d", trees);
		set("grass3d", grass);
		set("plants3d", plants);
		set("materialDetail", relief);
		set("sunRays", rays);
		set("natureDistance", lod);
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
