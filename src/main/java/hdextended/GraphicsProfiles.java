package hdextended;

import com.google.gson.Gson;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.config.Range;
import rs117.hd.HdPluginConfig;

/** Only public graphical preferences. Never read RuneLite's profile file. */
final class GraphicsProfiles {
	private static final int LIMIT = 65536;
	private static final String FORMAT = "HD-Extended/1";
	private static final Set<String> HD_SECTIONS = Set.of(HdPluginConfig.generalSettings,
		HdPluginConfig.shadowSettings, HdPluginConfig.lightingSettings, HdPluginConfig.daylightCycleSettings,
		HdPluginConfig.environmentSettings, HdPluginConfig.miscellaneousSettings);
	// Retired experimental render passes. Older exports remain readable.
	private static final Set<String> RETIRED = Set.of("hdextended.externalFps",
		"hdextended.trees3d", "hdextended.grass3d", "hdextended.plants3d",
		"hdextended.materialDetail", "hdextended.natureDistance", "hdextended.wetSurfaces");
	private static final Set<String> OMIT = Set.of("externalEnabled", "externalAutoStart", "language",
		"latitudeDegrees", "longitudeDegrees", "cpuUsageLimit", "powerSaving", "lowMemoryMode",
		"zoneStreaming", "wireframe");

	private final Map<String, Method> fields = new TreeMap<>();
	private final Gson gson;
	private final HdExtendedConfig extended;
	private final HdPluginConfig hd;

	GraphicsProfiles(Gson gson, HdExtendedConfig extended, HdPluginConfig hd) {
		this.gson = gson.newBuilder().setPrettyPrinting().create();
		this.extended = extended;
		this.hd = hd;
		register("hdextended", HdExtendedConfig.class);
		register(HdPluginConfig.CONFIG_GROUP, HdPluginConfig.class);
	}

	private void register(String group, Class<?> type) {
		for (Method method : type.getDeclaredMethods()) {
			ConfigItem item = method.getAnnotation(ConfigItem.class);
			if (item == null || item.hidden() || method.getParameterCount() != 0 || OMIT.contains(method.getName())) continue;
			if (type == HdPluginConfig.class && !HD_SECTIONS.contains(item.section())) continue;
			Class<?> result = method.getReturnType();
			if (result == boolean.class || result.isEnum() || (result == int.class && method.isAnnotationPresent(Range.class)))
				fields.put(group + "." + item.keyName(), method);
		}
	}

	Map<String, String> snapshot() {
		return snapshot(fields.keySet());
	}

	Map<String, String> snapshot(Set<String> keys) {
		Map<String, String> result = new TreeMap<>();
		for (var entry : fields.entrySet()) {
			if (!keys.contains(entry.getKey())) continue;
			Method method = entry.getValue();
			try {
				Object value = method.invoke(method.getDeclaringClass() == HdExtendedConfig.class ? extended : hd);
				result.put(entry.getKey(), value instanceof Enum ? ((Enum<?>) value).name() : String.valueOf(value));
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException(entry.getKey(), e);
			}
		}
		validate(result);
		return result;
	}

	private void validate(Map<String, String> values) {
		if (values.isEmpty()) throw new IllegalArgumentException("Empty profile");
		values.forEach((key, value) -> {
			Method method = fields.get(key);
			if (method == null) throw new IllegalArgumentException("Unexpected setting");
			Class<?> type = method.getReturnType();
			if (type == int.class) {
				Range range = method.getAnnotation(Range.class);
				int n = Integer.parseInt(value);
				if (n >= range.min() && n <= range.max()) return;
			} else if (type == boolean.class) {
				if ("true".equals(value) || "false".equals(value)) return;
			} else {
				for (Object option : type.getEnumConstants())
					if (((Enum<?>) option).name().equals(value)) return;
			}
			throw new IllegalArgumentException(key);
		});
	}

	void save(Path file, boolean replace) throws IOException {
		var data = new LinkedHashMap<String, Object>();
		data.put("format", FORMAT);
		data.put("settings", snapshot());
		String json = gson.toJson(data);
		Path temp = Files.createTempFile(file.toAbsolutePath().getParent(), "hdextended-", ".tmp");
		try {
			Files.writeString(temp, json, StandardCharsets.UTF_8);
			if (replace) Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			else Files.move(temp, file);
		} finally {
			Files.deleteIfExists(temp);
		}
	}

	Map<String, String> read(Path file) throws IOException {
		if (!Files.isRegularFile(file)) throw new IOException("Not a file");
		byte[] bytes;
		try (var stream = Files.newInputStream(file)) {
			bytes = stream.readNBytes(LIMIT + 1);
		}
		if (bytes.length > LIMIT) throw new IOException("Profile too large");
		Map<String, String> values = new LinkedHashMap<>();
		boolean format = false, settings = false;
		try (JsonReader in = new JsonReader(new StringReader(new String(bytes, StandardCharsets.UTF_8)))) {
			in.beginObject();
			while (in.hasNext()) {
				String name = in.nextName();
				if ("format".equals(name) && !format && FORMAT.equals(in.nextString())) {
					format = true;
				} else if ("settings".equals(name) && !settings) {
					settings = true;
					in.beginObject();
					while (in.hasNext()) {
						String key = in.nextName();
						if (in.peek() != JsonToken.STRING || values.put(key, in.nextString()) != null)
							throw new IOException("Invalid setting");
					}
					in.endObject();
				} else throw new IOException("Unexpected profile field");
			}
			in.endObject();
			if (!format || in.peek() != JsonToken.END_DOCUMENT) throw new IOException("Invalid profile");
		}
		RETIRED.forEach(values::remove);
		validate(values);
		return values;
	}

	void apply(ConfigManager manager, Map<String, String> values) {
		validate(values);
		var current = snapshot(values.keySet());
		var undo = new LinkedHashMap<String, String>();
		try {
			values.forEach((name, value) -> {
				if (value.equals(current.get(name))) return;
				int dot = name.indexOf('.');
				String group = name.substring(0, dot), key = name.substring(dot + 1);
				undo.put(name, manager.getConfiguration(group, key));
				manager.setConfiguration(group, key, value);
			});
		} catch (RuntimeException e) {
			undo.forEach((name, old) -> {
				int dot = name.indexOf('.');
				String group = name.substring(0, dot), key = name.substring(dot + 1);
				if (old == null) manager.unsetConfiguration(group, key);
				else manager.setConfiguration(group, key, old);
			});
			throw e;
		}
	}
}
