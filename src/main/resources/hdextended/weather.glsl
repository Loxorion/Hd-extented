// The atmosphere uses the same world coordinates and light direction as 117 HD.
uniform bool lightShafts;
uniform float sunRays;
uniform vec3 weather; // volumetric clouds, reserved, cinematic lighting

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
    float shape = volumeNoise(q) * 0.57 + volumeNoise(q * 2.1) * 0.28 + volumeNoise(q * 4.3) * 0.15;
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

    int steps = qualityLevel < .9 ? 11 : 16;
    float stepLength = (end - begin) / float(steps);
    vec3 sky = sqrt(clamp(mistColor, 0.0, 1.0));
    float day = smoothstep(-0.08, 0.25, -sunlight.y) * smoothstep(0.025, 0.25, dot(sky, LUMA));
    vec3 sun = normalize(sunlight + vec3(0.0, -0.0001, 0.0));
    float glow = pow(max(dot(ray, sun), 0.0), 8.0);
    vec3 accumulated = vec3(0);
    float transmission = 1.0;
    for (int i = 0; i < steps; ++i) {
        vec3 p = cameraPosition + ray * (begin + (float(i) + 0.5) * stepLength);
        float density = cloudDensity(p);
        if (density < 0.002) continue;
        float lightDepth = cloudDensity(p + sun * 240.0) + cloudDensity(p + sun * 640.0);
        if(qualityLevel>.9 && density>.10) lightDepth += .35*cloudDensity(p+sun*1050.0);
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
    int raySamples = qualityLevel < .9 ? 9 : 15;
    float slice = path / float(raySamples);
    float transmission = 1.0;
    float exposure = 0.0;
    for (int i = 0; i < raySamples; ++i) {
        float t = (float(i)+0.5)/float(raySamples);
        vec2 q = fUv + delta * t;
        float depth = textureLod(sceneDepth, q, 0.0).r;
        float visibility = depth == 0.0 ? dot(textureLod(sceneColor, q, 0.0).rgb, LUMA) : 0.0;
        float extinction = 1.0-exp(-slice*0.00028);
        exposure += transmission*extinction*visibility;
        transmission *= 1.0-extinction;
    }
    float scattering = exposure * falloff * sunRays * 0.30;
    return color + (1.0 - color) * scattering * vec3(1.0, 0.83, 0.60);
}

vec3 cinematicGrade(vec3 color) {
    float luminance = dot(color, LUMA);
    float shadows = (1.0 - smoothstep(0.10, 0.54, luminance)) * smoothstep(0.0, 0.14, luminance);
    float highlightsWeight = smoothstep(0.42, 0.92, luminance);
    // Gentle filmic S-curve, with restrained split toning.
    float curved = luminance * luminance * (3.0 - 2.0 * luminance);
    vec3 graded = color * mix(1.0, curved / max(luminance, 0.001), 0.25);
    graded *= vec3(1.0 - 0.06 * shadows, 1.0 + 0.025 * shadows, 1.0 + 0.07 * shadows);
    graded *= vec3(1.0 + 0.06 * highlightsWeight, 1.0 + 0.025 * highlightsWeight, 1.0 - 0.055 * highlightsWeight);
    vec3 glow = highlights(textureLod(sceneColor, fUv, 4.0).rgb);
    graded += (1.0 - graded) * glow * 0.07;
    return mix(color, clamp(graded, 0.0, 1.0), weather.z);
}
