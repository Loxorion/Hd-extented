#include HD_VERSION

uniform sampler2D sceneColor;
uniform sampler2D sceneDepth;
uniform float sharpness;
uniform float qualityLevel;
uniform bool neuralUpscale;
uniform float clarity;
uniform float bloom;
uniform int preview;
uniform bool pixelated;

// HdExtendedConfig.Preview
const int SPLIT = 1;
const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);
uniform vec2 mistParams; // strength, clear radius in tiles
uniform vec3 mistColor;
uniform float contactOcclusion;
uniform float indirectLight;
uniform float waterReflections;
uniform sampler2D waterCoverage;
uniform mat4 viewProjection;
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

// Cosine-weighted visibility integral over one side of a projected slice.
// n is the signed angle of the projected normal, h the visible horizon.
float arc(float n, float h) {
    return 0.25 * (cos(n) - cos(2.0 * h - n) + 2.0 * h * sin(n));
}

void gatherLighting(ivec2 pixel, vec3 center, vec3 view, out float shadow, out vec3 bounce) {
    shadow = 0.0;
    bounce = vec3(0.0);
    vec3 dx = surfaceTangent(pixel, ivec2(1, 0), center);
    vec3 dy = surfaceTangent(pixel, ivec2(0, 1), center);
    vec3 normal = cross(dx, dy);
    if (length(normal) < 1e-5)
        return;
    normal = normalize(normal);
    if (dot(normal, view) < 0.0)
        normal = -normal;

    // Each slice is the plane through the view ray and a screen direction.
    // Normalize against the same unoccluded slice to keep slopes neutral.
    const float HALF_PI = 1.570796327;
    const float radius = 128.0;
    const vec2 axes[4] = vec2[4](vec2(1, 0), vec2(0.707107), vec2(0, 1), vec2(-0.707107, 0.707107));
    float weight = 0.0;
    for (int i = 0; i < 4; ++i) {
        vec2 axis = axes[i];
        vec3 tangent = axis.x * dx + axis.y * dy;
        vec3 across = tangent - view * dot(tangent, view);
        if (length(across) < 1e-5)
            continue;
        across = normalize(across);
        vec2 projected = vec2(dot(normal, view), dot(normal, across));
        float magnitude = length(projected);
        if (magnitude < 1e-4)
            continue;
        float angle = atan(projected.y, projected.x);
        float reach = clamp(radius / max(1.0, length(tangent)), 3.0, 48.0);

        for (int side = -1; side <= 1; side += 2) {
            float n = angle * float(side);
            float limit = HALF_PI + n;
            float closestCos = cos(limit);
            ivec2 source = pixel;
            int taps = qualityLevel < .9 && length(tangent) > 5.0 ? 2 : 3;
            for (int j = 0; j < taps; ++j) {
                float t = (float(j) + 0.65) / float(taps);
                float stride = max(1.0, reach * t * t);
                ivec2 q = pixel + ivec2(round(axis * float(side) * stride));
                vec3 p;
                if (!worldPosition(q, p))
                    continue;
                vec3 delta = p - center;
                float d = length(delta);
                if (d < 0.3 || d >= radius)
                    continue;
                vec3 ray = delta / d;
                // Reject near-coplanar samples and geometry behind the surface.
                if (dot(ray, normal) <= 0.065 || dot(delta, normal) < 2.0)
                    continue;
                float attenuate = (1.0 - smoothstep(radius * 0.18, radius, d)) *
                                  smoothstep(2.0, 10.0, dot(delta, normal));
                float candidate = mix(cos(limit), dot(ray, view), attenuate);
                if (candidate > closestCos) {
                    closestCos = candidate;
                    source = q;
                }
            }
            float openArc = arc(n, limit) * magnitude;
            weight += openArc;
            if (source == pixel)
                continue;
            float horizon = acos(clamp(closestCos, -1.0, 1.0));
            float blocked = clamp(openArc - magnitude * arc(n, horizon), 0.0, openArc);
            shadow += blocked;
            if (indirectLight > 0.0) {
                // One diffuse bounce from the visible part of the occluder.
                vec3 radiance = texelFetch(sceneColor, source, 0).rgb;
                vec3 emitter;
                if (worldPosition(source, emitter)) {
                    vec3 direction = normalize(emitter-center);
                    float receiver = clamp(dot(normal,direction),0.0,1.0);
                    bounce += blocked * radiance * radiance * (0.65+0.35*receiver);
                }
            }
        }
    }
    float occlusion = clamp(shadow / max(weight, 0.001), 0.0, 0.85);
    shadow = occlusion * (0.87 + 0.13 * smoothstep(0.08,0.50,occlusion));
    bounce /= max(weight, 0.001);
}

#include <water_surface.glsl>

// Positive separation means the reflected ray has gone behind visible geometry.
bool depthGap(vec3 point, out vec2 uv, out float gap) {
    vec4 clip = viewProjection * vec4(point, 1.0);
    if (clip.w <= 0.0)
        return false;
    uv = clip.xy / clip.w * 0.5 + 0.5;
    if (any(lessThanEqual(uv, vec2(0))) || any(greaterThanEqual(uv, vec2(1))))
        return false;
    // A reflected ray rises above the surface. Nearest depth on an oblique
    // water plane can alternate in front of and behind the ray by an entire
    // texel. Never use that self-intersection to terminate the search.
    ivec2 pixel = ivec2(uv * vec2(textureSize(sceneDepth, 0)));
    if (texelFetch(waterCoverage, pixel, 0).r > 0.5) {
        gap = -1.0;
        return true;
    }
    vec3 visible;
    if (!worldPosition(pixel, visible))
        return false;
    gap = dot(point - visible, normalize(point - cameraPosition));
    return true;
}

vec4 traceWater(vec3 center, vec3 view, vec3 normal, float coverage, float footprint) {
    // In 117 HD world space Y increases downwards.
    vec3 up = vec3(0, -1, 0);
    float facing = clamp(dot(view, normal), 0.0, 1.0);
    // At the bank a short reflection should stay attached even when each
    // pixel spans a large piece of water. Suppress long paths first.
    coverage *= (1.0 - smoothstep(56.0, 140.0, footprint)) * smoothstep(0.025, 0.15, -view.y);
    if (coverage < 0.01 || facing <= 0.025)
        return vec4(0.0);
    vec3 ray = reflect(-view, normal);
    if (ray.y >= -0.01)
        return vec4(0.0);
    vec3 start = center + up * 2.0;
    float previous = 0.0;
    int steps = qualityLevel < .9 && footprint > 7.0 ? 30 : 40;
    for (int i = 1; i <= steps; ++i) {
        float step = float(i) * 40.0 / float(steps);
        float travel = 2.0 * step + step*step;
        vec2 uv;
        float gap;
        if (!depthGap(start + travel * ray, uv, gap))
            break;
        if (gap < 0.0) {
            previous = travel;
            continue;
        }
        if (previous <= 0.0)
            break;
        float hi = travel;
        for (int j = 0; j < (qualityLevel < .9 ? 6 : 7); ++j) {
            float mid = 0.5 * (previous + hi);
            if (!depthGap(start + mid * ray, uv, gap))
                return vec4(0.0);
            if (gap < 0.0)
                previous = mid;
            else
                hi = mid;
        }
        if (!depthGap(start + hi * ray, uv, gap) || abs(gap) > 24.0)
            break;
        vec2 border = min(uv, 1.0 - uv);
        float fade = smoothstep(0.0, 0.06, min(border.x, border.y)) * (1.0 - smoothstep(960.0, 1680.0, hi));
        fade *= 1.0 - 0.85 * smoothstep(10.0, 44.0, footprint) * smoothstep(0.0, 1450.0, hi);
        float fresnel = 0.30 + 0.64 * pow(1.0 - facing, 4.0);
        fade *= 1.0 - smoothstep(6.0, 24.0, abs(gap));
        fade *= smoothstep(0.35, 0.95, 1.0 - textureLod(waterCoverage, uv, 0.0).r);
        vec3 radiance = textureLod(sceneColor, uv, 0.0).rgb;
        // Soften distant reflected detail without dragging blue water over silhouettes.
        vec2 blur = vec2(0.7 + 1.6 * waterParams.x * smoothstep(10.0, 850.0, hi)) /
                    vec2(textureSize(sceneColor, 0));
        vec3 reflectedWorld;
        bool hasHit = worldPosition(ivec2(uv * vec2(textureSize(sceneDepth, 0))), reflectedWorld);
        float total = 2.0;
        radiance *= total;
        for (int k = 0; k < 4; k++) {
            vec2 offset = vec2((k & 1) == 0 ? -1.0 : 1.0, k < 2 ? -0.5 : 0.5);
            vec2 sampleUv = uv + offset * blur;
            vec3 neighboringWorld;
            bool hasNeighbor = worldPosition(ivec2(sampleUv * vec2(textureSize(sceneDepth, 0))), neighboringWorld);
            float weight = 1.0 - textureLod(waterCoverage, sampleUv, 0.0).r;
            if (!hasHit || !hasNeighbor) weight = 0.0;
            else weight *= 1.0 - smoothstep(18.0, 65.0, length(neighboringWorld-reflectedWorld));
            radiance += textureLod(sceneColor, sampleUv, 0.0).rgb * weight;
            total += weight;
        }
        return vec4(radiance / total, coverage * fade * fresnel);
    }
    return vec4(0.0);
}

vec4 scene(vec2 uv) {
    if (pixelated) {
        ivec2 size = textureSize(sceneColor, 0);
        return texelFetch(sceneColor, clamp(ivec2(uv * vec2(size)), ivec2(0), size - 1), 0);
    }
    return textureLod(sceneColor, uv, 0.0);
}

#include <reconstruction.glsl>
#include <temporal.glsl>
#ifdef HD_FSR
#include <opti_fsr.glsl>
#endif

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
    float gain = mix(2.0, 0.30, smoothstep(0.10, 0.40, contrast));
    vec3 detail = (center - average) * gain;
    vec3 limit = 0.10 * (high - low) + 0.045;
    return clamp(center + sqrt(sharpness) * detail / (1.0 + abs(detail) / limit), 0.0, 1.0);
}

vec3 highlights(vec3 color) {
    float peak = max(color.r, max(color.g, color.b));
    float intensity = mix(dot(color, LUMA), peak, 0.45);
    return color * smoothstep(0.30, 0.82, intensity);
}

// Optical depth increases smoothly across the distant terrain. Anchor broad
// wisps in map coordinates so turning the camera does not drag them along.
float mistOpacity(vec3 world) {
    float distanceTiles = length(world.xz - cameraPosition.xz) / 128.0;
    float reach = smoothstep(mistParams.y, mistParams.y + 58.0, distanceTiles);
    if (reach <= 0.0) return 0.0;

    vec2 p = (world.xz + worldOrigin) / 128.0;
    float phase = waterParams.z * (6.28318530718 / 4096.0);
    float layer = 0.92 + 0.10 * sin(dot(p, vec2(0.19, 0.07)) + 23.0 * phase)
                       + 0.06 * sin(dot(p, vec2(-0.11, 0.25)) - 17.0 * phase);
    // RuneLite's vertical axis points down. Keep tall silhouettes clearer.
    float height = 1.0 - 0.35 * smoothstep(128.0, 1536.0, -world.y);
    return 1.0 - exp(-0.55 * mistParams.x * reach * layer * height);
}

#include <weather.glsl>
#include <exposure.glsl>
#include <fire.glsl>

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

    vec3 surface = center.rgb;
    float water = 0.0;
    float shadow = 0.0;
    vec3 bounce = vec3(0.0);
    vec4 reflection = vec4(0.0);
    float mist = 0.0;
    bool sky = false;
    bool canReproject = false;
    vec3 temporalWorld = vec3(0.0);
    vec3 fireLight=vec3(0), fireEmission=vec3(0), fireReflection=vec3(0);
    vec3 fireWorld=vec3(0), waterNormal=vec3(0,-1,0);
    bool fireHasWorld=false;
    if (contactOcclusion + indirectLight + waterReflections + naturalWater + mistParams.x + weather.x + temporalStrength > 0.0 || fireCount > 0) {
        ivec2 size = textureSize(sceneDepth, 0);
        ivec2 pixel = clamp(ivec2(fUv * vec2(size)), ivec2(0), size - 1);
        vec3 world;
        if (worldPosition(pixel, world)) {
            if (mistParams.x > 0.0)
                mist = mistOpacity(world);
            vec3 view = normalize(cameraPosition - world);
            if (contactOcclusion + indirectLight > 0.0) {
                gatherLighting(pixel, world, view, shadow, bounce);
                shadow *= contactOcclusion;
                // Approximate receiver albedo from the resolved color. Keep
                // the added energy in linear space until the final blend.
                bounce *= indirectLight * (0.10 + 0.75 * center.rgb);
            }
            if (naturalWater + waterReflections + temporalStrength > 0.0 || fireWaterMask)
                water = texelFetch(waterCoverage, pixel, 0).r;
            if (temporalStrength > 0.0 && water < 0.02) {
                canReproject = true;
                temporalWorld = world;
            }
            if (water > 0.01 && view.y < 0.0) {
                vec2 sampleUv = (vec2(pixel) + 0.5) / vec2(size);
                world = waterAtOutput(world, sampleUv);
                view = normalize(cameraPosition - world);
                float footprint = waterFootprint(world, view);
                vec3 bedPoint;
                float depthHint = hasBed && bottomAt(sampleUv,bedPoint) ? max(0.0,bedPoint.y-world.y) : 120.0;
                vec3 wave = waveSlope(world.xz, length(cameraPosition - world), footprint, depthHint);
                vec3 normal = normalize(vec3(wave.x, -1.0, wave.y));
                waterNormal = normal;
                if (naturalWater > 0.0)
                    surface = shadeWater(center.rgb, sampleUv, world, view, normal, wave.z, water, footprint);
                if (waterReflections > 0.0)
                    reflection = traceWater(world, view, normal, water, footprint);
            }
            if(fireCount>0) {
                fireHasWorld=true;
                fireWorld=world;
                fireSurface(pixel,world,view,center.rgb,water,waterNormal,fireLight,fireEmission,fireReflection);
            }
        } else if (weather.x > 0.0 && texelFetch(sceneDepth, pixel, 0).r == 0.0) {
            sky = true;
        }
    }
    vec3 result = center.rgb;
    if (reconstruction == 1)
        result = recoverLuma(center.rgb);
    else if (reconstruction == 2)
        result = upscaleScene();
#ifdef HD_FSR
    else if (reconstruction == 3)
        result = optiFsr(center.rgb);
#endif
    if (reconstruction == 4)
        result = neuralUpscale ? superResolution(center.rgb) : recoverLuma(center.rgb);
    if (canReproject)
        result = temporalResolve(center.rgb,result,temporalWorld);
    if (sharpness > 0.0)
        result += (sharpenScene(center.rgb) - center.rgb) * (reconstruction == 1 || reconstruction == 3 || reconstruction == 4 ? 0.35 : 1.0);
    if (clarity > 0.0 || bloom > 0.0) {
        vec3 nearby = textureLod(sceneColor, fUv, 3.0).rgb;
        vec3 wide = textureLod(sceneColor, fUv, 5.0).rgb;
        // Mid-frequency luminance contrast without re-sharpening single pixels.
        if (clarity > 0.0) {
            float y = dot(center.rgb, LUMA);
            float local = dot(mix(nearby, wide, 0.55), LUMA);
            float delta = y - local;
            float correction = 1.10 * delta / (1.0 + 12.0 * abs(delta));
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
    if (indirectLight > 0.0)
        result = sqrt(result * result + bounce * (1.0 - result * result));
    // Retain the base detail pass, attenuating its gain on moving water.
    if (water * naturalWater > 0.0)
        result = clamp(surface + (result - center.rgb) * (1.0 - 0.6 * water * naturalWater), 0.0, 1.0);
    if (reflection.a > 0.0)
        result = mix(result, reflection.rgb, reflection.a * waterReflections);
    if(fireCount>0) {
        // Diffuse light is added in linear space; the unlit terrain remains untouched.
        vec3 linear=result*result;
        result=sqrt(clamp(linear+fireLight*(.12+.65*linear)*(1.0-linear),0.0,1.0));
        result=clamp(result+(1.0-result)*(fireEmission+fireReflection),0.0,1.0);
    }
    if (mist > 0.0)
        result = sqrt(mix(result * result, clamp(mistColor, 0.0, 1.0), mist));
    if (sky) result = volumetricSky(result);
    if (fireCount>0) result=fireAir(result,center.rgb,fireHasWorld,fireWorld,water);
    if (weather.z > 0.0) result = cinematicGrade(result);
    result = cinematicScatter(result);
    result = lightNight(result);
    result = exposeScene(result);
    FragColor = vec4(result, center.a);
}
