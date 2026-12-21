// The atmosphere uses the same world coordinates and light direction as 117 HD.
uniform bool lightShafts;
uniform float sunRays;
uniform vec3 weather; // volumetric clouds, wet ground, cinematic lighting

float volumeHash(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}

float volumeNoise(vec3 p) {
    vec3 i = floor(p);
    vec3 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    vec4 a = vec4(volumeHash(i), volumeHash(i + vec3(1,0,0)),
                  volumeHash(i + vec3(0,1,0)), volumeHash(i + vec3(1,1,0)));
    vec4 b = vec4(volumeHash(i + vec3(0,0,1)), volumeHash(i + vec3(1,0,1)),
                  volumeHash(i + vec3(0,1,1)), volumeHash(i + vec3(1,1,1)));
    vec4 n = mix(a, b, f.z);
    return mix(mix(n.x, n.y, f.x), mix(n.z, n.w, f.x), f.y);
}

const float CLOUD_BASE = 1800.0;
const float CLOUD_TOP = 3500.0;

float cloudDensity(vec3 p) {
    float height = (-p.y - CLOUD_BASE) / (CLOUD_TOP - CLOUD_BASE);
    float envelope = smoothstep(0.0, 0.22, height) * (1.0 - smoothstep(0.65, 1.0, height));
    vec3 q = vec3((p.xz + worldOrigin) / 2600.0, height * 1.6);
    float phase = waterParams.z * (6.28318530718 / 4096.0);
    q.xy += vec2(sin(phase), cos(phase)) * 1.5;
    float shape = volumeNoise(q) * 0.63 + volumeNoise(q * 2.1) * 0.26 + volumeNoise(q * 4.3) * 0.11;
    return envelope * smoothstep(0.52 - 0.14 * weather.x, 0.83, shape);
}

// Integrate extinction and single scattering along the camera ray through
// a finite cloud layer. Only the original sky is composited by this pass.
vec3 volumetricSky(vec3 background) {
    vec4 point = inverseViewProjection * vec4(fUv * 2.0 - 1.0, 0.5, 1.0);
    if (abs(point.w) < 1e-6) return background;
    vec3 ray = normalize(point.xyz / point.w - cameraPosition);
    if (ray.y >= -0.035) return background;
    float begin = max(0.0, (-CLOUD_BASE - cameraPosition.y) / ray.y);
    float end = min(16000.0, (-CLOUD_TOP - cameraPosition.y) / ray.y);
    if (end <= begin) return background;

    float stepLength = (end - begin) / 14.0;
    vec3 sky = sqrt(clamp(mistColor, 0.0, 1.0));
    float day = smoothstep(-0.08, 0.25, -sunlight.y) * smoothstep(0.025, 0.25, dot(sky, LUMA));
    vec3 sun = normalize(sunlight + vec3(0.0, -0.0001, 0.0));
    float glow = pow(max(dot(ray, sun), 0.0), 8.0);
    vec3 accumulated = vec3(0);
    float transmission = 1.0;
    for (int i = 0; i < 14; ++i) {
        vec3 p = cameraPosition + ray * (begin + (float(i) + 0.5) * stepLength);
        float density = cloudDensity(p);
        if (density < 0.002) continue;
        float lightDepth = cloudDensity(p + sun * 240.0) + cloudDensity(p + sun * 640.0);
        float lit = exp(-2.6 * lightDepth);
        vec3 ambient = mix(sky * 0.37, mix(sky, vec3(0.64, 0.69, 0.75), 0.45), day);
        vec3 radiance = ambient + day * lit * (0.34 + 0.22 * glow) * vec3(1.0, 0.90, 0.74);
        float opacity = 1.0 - exp(-density * stepLength * 0.0038 * weather.x);
        accumulated += transmission * opacity * radiance;
        transmission *= 1.0 - opacity;
        if (transmission < 0.025) break;
    }
    float fade = smoothstep(0.035, 0.15, -ray.y) * (1.0 - smoothstep(10000.0, 16000.0, begin));
    return mix(background, clamp(background * transmission + accumulated, 0.0, 1.0), fade);
}

// Require a broad, near-horizontal, continuous surface. The existing 117 HD
// mask identifies natural water only; depth supplies the geometric evidence
// for other surfaces without changing its material or terrain shaders.
vec3 wetGround(vec3 color, ivec2 pixel, vec3 world, vec3 view) {
    if (view.y >= 0.0) return color;
    vec3 dx = surfaceTangent(pixel, ivec2(1, 0), world);
    vec3 dy = surfaceTangent(pixel, ivec2(0, 1), world);
    vec3 normal = cross(dx, dy);
    if (length(normal) < 0.0001) return color;
    normal = normalize(normal);
    if (normal.y > 0.0) normal = -normal;
    float slope = smoothstep(0.80, 0.99, -normal.y);
    if (slope <= 0.01) return color;
    float footprint = max(length(dx), length(dy));
    float near = 1.0 - smoothstep(35.0, 130.0, footprint);
    if (near < 0.01) return color;
    // Check a footprint of at least half a tile in world space. Near
    // silhouettes, a failed sample fades the wet layer rather than wrapping
    // a puddle onto another object or the edge of a water surface.
    float continuity = 1.0;
    const ivec2 axes[4] = ivec2[4](ivec2(1,0), ivec2(-1,0), ivec2(0,1), ivec2(0,-1));
    int reach = int(clamp(80.0 / max(footprint, 0.5), 2.0, 32.0));
    for (int i = 0; i < 4; ++i) {
        vec3 sampleWorld;
        ivec2 q = pixel + axes[i] * reach;
        if (!worldPosition(q, sampleWorld) || texelFetch(waterCoverage, q, 0).r > 0.05)
            return color;
        vec3 delta = sampleWorld - world;
        if (length(delta) < 18.0 || length(delta) > 240.0)
            return color;
        continuity *= 1.0 - smoothstep(5.0, 22.0, abs(dot(delta, normal)));
    }
    if (continuity < 0.02) return color;
    vec2 p = (world.xz + worldOrigin) / 420.0;
    float patches = waterNoise(p) * 0.75 + waterNoise(p * 3.3) * 0.25;
    float puddle = slope * smoothstep(0.61 - 0.18 * weather.y, 0.68 - 0.18 * weather.y, patches);
    float wet = weather.y * continuity * near * smoothstep(0.30, 0.85, -normal.y);
    vec3 damp = color * (1.0 - wet * (0.18 + 0.24 * puddle));

    float facing = clamp(dot(normal, view), 0.0, 1.0);
    float fresnel = 0.05 + 0.70 * pow(1.0 - facing, 4.0);
    float glint = pow(max(dot(normal, normalize(view + sunlight + vec3(0,-0.0001,0))), 0.0), mix(18.0, 100.0, puddle));
    float strength = wet * puddle * near;
    // Even where SSR cannot see the environment, a shallow film picks up
    // the existing sky radiance at grazing angles.
    vec3 sky = sqrt(clamp(mistColor, 0.0, 1.0));
    float skyWeight = smoothstep(0.015, 0.12, dot(sky, LUMA));
    damp = mix(damp, sky, strength * fresnel * 0.35 * skyWeight);
    damp += (1.0 - damp) * glint * wet * (0.10 + 0.55 * puddle);
    if (strength > 0.06) {
        vec4 reflected = traceWater(world, view, normal, 1.0, footprint);
        // A rough, shallow film reflects the visible scene only when the ray hits.
        damp = mix(damp, reflected.rgb, strength * (0.18 + fresnel) * reflected.a);
    }
    return clamp(damp, 0.0, 1.0);
}

// Approximate forward scattering using the visible sky along the ray toward
// the directional light. Occluders interrupt the scattering contribution.
vec3 cinematicScatter(vec3 color) {
    if (!lightShafts || sunlight.y > -0.015) return color;
    vec3 sun = normalize(sunlight);
    vec4 clip = viewProjection * vec4(cameraPosition + sun * 8000.0, 1.0);
    if (clip.w <= 0.0) return color;
    vec2 source = clip.xy / clip.w * 0.5 + 0.5;
    if (any(lessThan(source, vec2(0))) || any(greaterThan(source, vec2(1)))) return color;
    vec2 delta = source - fUv;
    float falloff = 1.0 - smoothstep(0.08, 0.48, length(delta));
    if (falloff <= 0.0) return color;
    // Integrate a finite column of haze from the camera to the visible surface.
    // The screen-space light ray samples determine the visible illumination
    // of each slice; depth limits scattering in front of near geometry.
    ivec2 pixel = clamp(ivec2(fUv * vec2(textureSize(sceneDepth,0))), ivec2(0), textureSize(sceneDepth,0)-1);
    vec3 endpoint;
    float distanceToSurface = worldPosition(pixel,endpoint) ? length(endpoint-cameraPosition) : 10000.0;
    float path = min(distanceToSurface, 10000.0);
    float slice = path / 12.0;
    float transmission = 1.0;
    float exposure = 0.0;
    for (int i = 0; i < 12; ++i) {
        float t = (float(i)+0.5)/12.0;
        vec2 q = fUv + delta * t;
        float depth = textureLod(sceneDepth, q, 0.0).r;
        float visibility = depth == 0.0 ? dot(textureLod(sceneColor, q, 0.0).rgb, LUMA) : 0.0;
        float extinction = 1.0-exp(-slice*0.00028);
        exposure += transmission*extinction*visibility;
        transmission *= 1.0-extinction;
    }
    float scattering = exposure * falloff * sunRays * 0.48;
    return color + (1.0 - color) * scattering * vec3(1.0, 0.83, 0.60);
}

vec3 cinematicGrade(vec3 color) {
    float luminance = dot(color, LUMA);
    float shadows = (1.0 - smoothstep(0.10, 0.54, luminance)) * smoothstep(0.0, 0.14, luminance);
    float highlightsWeight = smoothstep(0.42, 0.92, luminance);
    // Gentle filmic S-curve, with restrained split toning.
    float curved = luminance * luminance * (3.0 - 2.0 * luminance);
    vec3 graded = color * mix(1.0, curved / max(luminance, 0.001), 0.42);
    graded *= vec3(1.0 - 0.10 * shadows, 1.0 + 0.025 * shadows, 1.0 + 0.12 * shadows);
    graded *= vec3(1.0 + 0.10 * highlightsWeight, 1.0 + 0.025 * highlightsWeight, 1.0 - 0.09 * highlightsWeight);
    vec3 glow = highlights(textureLod(sceneColor, fUv, 4.0).rgb);
    graded += (1.0 - graded) * glow * 0.12;
    return mix(color, clamp(graded, 0.0, 1.0), weather.z);
}
