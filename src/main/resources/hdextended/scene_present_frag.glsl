#version 330

uniform sampler2D sceneColor;
uniform sampler2D sceneDepth;
uniform float sharpness;
uniform float clarity;
uniform float bloom;
uniform int preview;
uniform bool pixelated;

// HdExtendedConfig.Preview
const int SPLIT = 1;
const int DIFFERENCE = 2;
const int OCCLUSION = 3;
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);
uniform float contactOcclusion;
uniform mat4 inverseViewProjection;
uniform vec3 cameraPosition;

in vec2 fUv;
out vec4 FragColor;

bool worldPosition(ivec2 pixel, out vec3 position) {
    ivec2 size = textureSize(sceneDepth, 0);
    if (any(lessThan(pixel, ivec2(0))) || any(greaterThanEqual(pixel, size)))
        return false;

    float depth = texelFetch(sceneDepth, pixel, 0).r;
    // The modern renderer clears reversed depth to zero for the sky and void.
    if (depth <= 1e-7)
        return false;

    vec2 ndc = (vec2(pixel) + 0.5) / vec2(size) * 2.0 - 1.0;
    vec4 world = inverseViewProjection * vec4(ndc, depth * 2.0 - 1.0, 1.0);
    if (abs(world.w) < 1e-7)
        return false;
    position = world.xyz / world.w;
    return !any(isnan(position)) && !any(isinf(position));
}

vec3 surfaceTangent(ivec2 pixel, ivec2 direction, vec3 center) {
    vec3 negative;
    vec3 positive;
    bool hasNegative = worldPosition(pixel - direction, negative);
    bool hasPositive = worldPosition(pixel + direction, positive);
    if (!hasNegative && !hasPositive)
        return vec3(0.0);
    if (!hasNegative)
        return positive - center;
    if (!hasPositive)
        return center - negative;

    // Select the closer surface at depth discontinuities.
    vec3 a = center - negative;
    vec3 b = positive - center;
    return dot(a, a) < dot(b, b) ? a : b;
}

float sceneOcclusion() {
    ivec2 size = textureSize(sceneDepth, 0);
    ivec2 pixel = clamp(ivec2(fUv * vec2(size)), ivec2(0), size - ivec2(1));
    vec3 center;
    if (!worldPosition(pixel, center))
        return 0.0;

    vec3 tangentX = surfaceTangent(pixel, ivec2(1, 0), center);
    vec3 tangentY = surfaceTangent(pixel, ivec2(0, 1), center);
    vec3 normal = cross(tangentX, tangentY);
    float normalLength = length(normal);
    if (normalLength < 1e-5)
        return 0.0;
    normal /= normalLength;
    if (dot(normal, cameraPosition - center) < 0.0)
        normal = -normal;

    // OSRS tiles are 128 world units wide. Keep the shading radius below a tile.
    const float radius = 96.0;
    float worldUnitsPerPixel = max(length(tangentX), length(tangentY));
    if (worldUnitsPerPixel > radius * 0.5)
        return 0.0;
    float pixelRadius = clamp(radius / max(worldUnitsPerPixel, 1.0), 2.0, 24.0);

    const vec2 directions[8] = vec2[8](
        vec2(1.0, 0.0), vec2(0.7071, 0.7071), vec2(0.0, 1.0), vec2(-0.7071, 0.7071),
        vec2(-1.0, 0.0), vec2(-0.7071, -0.7071), vec2(0.0, -1.0), vec2(0.7071, -0.7071)
    );

    // Search near the contact as well as farther out. Keep only the most
    // occluding point per direction to avoid counting the same wall twice.
    float occlusion = 0.0;
    for (int i = 0; i < 8; ++i) {
        float horizon = 0.0;
        for (int j = 0; j < 2; ++j) {
            float fraction = j == 0 ? 0.18 : 0.57;
            float sampleRadius = max(1.0, pixelRadius * (fraction + float(i % 2) * 0.16));
            ivec2 offset = ivec2(round(directions[i] * sampleRadius));
            vec3 samplePosition;
            if (!worldPosition(pixel + offset, samplePosition))
                continue;

            vec3 delta = samplePosition - center;
            float distance = length(delta);
            if (distance < 0.25 || distance >= radius)
                continue;

            float aboveSurface = max(0.0, dot(normal, delta / distance) - 0.10);
            float falloff = 1.0 - smoothstep(radius * 0.30, radius, distance);
            horizon = max(horizon, aboveSurface * falloff);
        }
        occlusion += horizon;
    }
    return min(0.78, occlusion * 0.25);
}

vec4 scene(vec2 uv) {
    if (pixelated) {
        ivec2 size = textureSize(sceneColor, 0);
        return texelFetch(sceneColor, clamp(ivec2(uv * vec2(size)), ivec2(0), size - 1), 0);
    }
    return textureLod(sceneColor, uv, 0.0);
}

vec3 sharpenScene(vec3 center) {
    vec2 texel = 1.0 / vec2(textureSize(sceneColor, 0));
    vec3 north = scene(fUv + vec2(0.0, texel.y)).rgb;
    vec3 south = scene(fUv - vec2(0.0, texel.y)).rgb;
    vec3 east = scene(fUv + vec2(texel.x, 0.0)).rgb;
    vec3 west = scene(fUv - vec2(texel.x, 0.0)).rgb;
    vec3 low = min(center, min(min(north, south), min(east, west)));
    vec3 high = max(center, max(max(north, south), max(east, west)));
    vec3 average = (north + south + east + west) * 0.25;

    // Compress large excursions smoothly instead of clipping almost all
    // local extrema. Reduce gain at silhouettes and keep flat fields flat.
    float contrast = dot(high - low, LUMA);
    float gain = mix(2.6, 0.35, smoothstep(0.14, 0.65, contrast));
    vec3 detail = (center - average) * gain;
    vec3 limit = 0.10 * (high - low) + 0.045;
    return clamp(center + sqrt(sharpness) * detail / (1.0 + abs(detail) / limit), 0.0, 1.0);
}

vec3 highlights(vec3 color) {
    float peak = max(color.r, max(color.g, color.b));
    float intensity = mix(dot(color, LUMA), peak, 0.45);
    return color * smoothstep(0.30, 0.82, intensity);
}

void main() {
    vec4 center = scene(fUv);
    if (preview == SPLIT) {
        // Width in output pixels, independent of scene resolution and DPI.
        float x = (fUv.x - 0.5) / fwidth(fUv.x);
        if (abs(x) < 1.0) {
            FragColor = vec4(0.15, 0.96, 0.86, 1.0);
            return;
        }
        if (x < 0.0) {
            FragColor = center;
            return;
        }
    }

    float shadow = 0.0;
    if (contactOcclusion > 0.0)
        shadow = sceneOcclusion() * contactOcclusion;
    if (preview == OCCLUSION) {
        FragColor = vec4(vec3(1.0 - shadow), center.a);
        return;
    }

    vec3 result = center.rgb;
    if (sharpness > 0.0)
        result = sharpenScene(result);
    if (clarity > 0.0 || bloom > 0.0) {
        vec3 nearby = textureLod(sceneColor, fUv, 3.0).rgb;
        vec3 wide = textureLod(sceneColor, fUv, 5.0).rgb;
        // Mid-frequency luminance contrast without re-sharpening single pixels.
        if (clarity > 0.0) {
            float y = dot(center.rgb, LUMA);
            float local = dot(mix(nearby, wide, 0.55), LUMA);
            float delta = y - local;
            float correction = 1.65 * delta / (1.0 + 9.0 * abs(delta));
            float protection = smoothstep(0.0, 0.16, y) * (1.0 - smoothstep(0.84, 1.0, y));
            result += clarity * correction * protection;
        }
        result *= 1.0 - shadow;
        if (bloom > 0.0) {
            vec3 core = textureLod(sceneColor, fUv, 2.0).rgb;
            vec3 glow = 0.35 * highlights(core) + 0.40 * highlights(nearby) + 0.25 * highlights(wide);
            result += (1.0 - result) * glow * bloom * 0.80;
        }
    } else {
        result *= 1.0 - shadow;
    }
    result = clamp(result, 0.0, 1.0);
    if (preview == DIFFERENCE)
        result = min(vec3(1.0), abs(result - center.rgb) * 5.0);
    FragColor = vec4(result, center.a);
}
