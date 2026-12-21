#version 330

uniform sampler2D sceneColor;
uniform sampler2D sceneDepth;
uniform float sharpness;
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

    float occlusion = 0.0;
    for (int i = 0; i < 8; ++i) {
        vec3 samplePosition;
        float sampleRadius = pixelRadius * (i % 2 == 0 ? 0.45 : 0.85);
        ivec2 offset = ivec2(round(directions[i] * sampleRadius));
        if (!worldPosition(pixel + offset, samplePosition))
            continue;

        vec3 delta = samplePosition - center;
        float distance = length(delta);
        if (distance < 1.0 || distance >= radius)
            continue;

        float aboveSurface = max(0.0, dot(normal, delta / distance) - 0.12);
        float falloff = 1.0 - smoothstep(radius * 0.25, radius, distance);
        occlusion += aboveSurface * falloff;
    }

    return clamp(occlusion * 0.3, 0.0, 0.8);
}

vec3 sharpenScene(vec3 center) {
    vec2 texel = 1.0 / vec2(textureSize(sceneColor, 0));
    vec3 north = texture(sceneColor, fUv + vec2(0.0, texel.y)).rgb;
    vec3 south = texture(sceneColor, fUv - vec2(0.0, texel.y)).rgb;
    vec3 east = texture(sceneColor, fUv + vec2(texel.x, 0.0)).rgb;
    vec3 west = texture(sceneColor, fUv - vec2(texel.x, 0.0)).rgb;

    vec3 low = min(center, min(min(north, south), min(east, west)));
    vec3 high = max(center, max(max(north, south), max(east, west)));
    vec3 average = (north + south + east + west) * 0.25;

    // Reduce sharpening at high-contrast edges to limit ringing and halos.
    const vec3 luminanceWeights = vec3(0.2126, 0.7152, 0.0722);
    float localContrast = dot(high - low, luminanceWeights);
    float gain = sharpness * 0.75 * (1.0 - smoothstep(0.15, 0.75, localContrast));
    vec3 detail = (center - average) * gain;

    // Permit only a small overshoot relative to the local colour range.
    vec3 tolerance = (high - low) * 0.06;
    return clamp(center + detail, max(vec3(0.0), low - tolerance), min(vec3(1.0), high + tolerance));
}

void main() {
    vec4 center = texture(sceneColor, fUv);
    vec3 result = center.rgb;
    if (sharpness > 0.0)
        result = sharpenScene(result);
    if (contactOcclusion > 0.0)
        result *= 1.0 - sceneOcclusion() * contactOcclusion * 0.55;
    FragColor = vec4(result, center.a);
}
