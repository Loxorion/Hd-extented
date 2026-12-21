uniform sampler2D bedColor;
uniform sampler2D bedDepth;
uniform bool hasBed;
uniform bool traceBed;
uniform float naturalWater;
uniform vec3 waterParams; // wave amplitude, foam intensity and simulation time
uniform vec2 worldOrigin;
uniform vec3 sunlight;

// Smooth noise for breaking up foam without sliding it across the camera.
float hashWater(vec2 p) {
    vec3 v = fract(p.xyx * vec3(0.1031, 0.1030, 0.0973));
    v += dot(v, v.yzx + 33.33);
    return fract((v.x + v.y) * v.z);
}

float waterNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hashWater(i), hashWater(i + vec2(1, 0)), f.x),
               mix(hashWater(i + vec2(0, 1)), hashWater(i + vec2(1)), f.x), f.y);
}

// Intersect the output pixel's ray with the same horizontal surface as
// the depth sample. Upscaling would otherwise repeat one wave per input pixel.
vec3 waterAtOutput(vec3 point, vec2 sampleUv) {
    vec2 offset = fUv - sampleUv;
    float clipW = (viewProjection * vec4(point, 1.0)).w;
    vec3 ray = point - cameraPosition;
    vec3 adjusted = ray + 2.0 * clipW * (inverseViewProjection * vec4(offset, 0.0, 0.0)).xyz;
    if (adjusted.y <= 0.0 || abs(adjusted.y - ray.y) > 0.1 * ray.y)
        return point;
    return cameraPosition + adjusted * (ray.y / adjusted.y);
}

// Conservative world-space length of a pixel projected onto horizontal
// water. Avoid dFdx/dFdy in divergent branches at partially covered edges.
float waterFootprint(vec3 point, vec3 view) {
    float clipW = (viewProjection * vec4(point, 1.0)).w;
    vec4 dy = inverseViewProjection[1];
    float pixel = 2.0 * abs(clipW) * length(dy.xyz - point * dy.w) / float(textureSize(sceneDepth, 0).y);
    return pixel / max(0.025, -view.y);
}

// Wave numbers are integer multiples of a 64-tile period. The normal is the
// gradient of the superposed wave heights, anchored to the map, not the view.
vec3 waveSlope(vec2 xz, float distanceToEye, float footprint, float depthHint) {
    float t = waterParams.z * 0.00153398079;
    vec2 p = mod(xz + worldOrigin, 8192.0) * 0.000766990394;
    vec4 phase = vec4(dot(p, vec2(66, 39)) - 1560.0*t,
                      dot(p, vec2(-48, 117)) - 2090.0*t,
                      dot(p, vec2(213, 58)) - 2980.0*t,
                      dot(p, vec2(118, -291)) + 3610.0*t);
    // Fade each frequency independently before it crosses the Nyquist limit.
    vec4 radians = footprint * vec4(0.0588, 0.0970, 0.1693, 0.2409);
    vec4 amplitude = 1.0 - smoothstep(vec4(0.65), vec4(3.14), radians);
    vec4 w = cos(phase) * amplitude;
    float fine = 1.0 - smoothstep(1500.0, 5200.0, distanceToEye);
    float swellPhase = dot(p,vec2(28.0,-17.0)) - 920.0*t;
    float swellVisibility = 1.0-smoothstep(.65,3.14,footprint*.0251);
    vec2 slope = vec2(0.036, 0.021)*w.x + vec2(-0.013, 0.032)*w.y;
    float deep = smoothstep(25.0,155.0,depthHint);
    slope += vec2(.017,-.010)*cos(swellPhase)*swellVisibility*mix(.25,1.0,deep);
    // Deep water supports longer rolling swells; river banks retain finer ripples.
    float longSwell=cos(dot(p,vec2(13.0,19.0))-505.0*t);
    slope += vec2(.011,.016)*longSwell*deep*(1.0-smoothstep(.65,3.14,footprint*.017));
    slope += fine * (vec2(0.024, 0.006)*w.z + vec2(0.009, -0.021)*w.w);
    float crest = dot(sin(phase) * amplitude, vec4(0.45, 0.31, 0.15, 0.09));
    return vec3(slope * waterParams.x, crest * waterParams.x);
}

bool bottomAt(vec2 uv, out vec3 point) {
    if (any(lessThanEqual(uv, vec2(0))) || any(greaterThanEqual(uv, vec2(1))))
        return false;
    float depth = textureLod(bedDepth, uv, 0.0).r;
    if (depth <= 1e-7)
        return false;
    vec4 pos = inverseViewProjection * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1);
    if (pos.w <= 1e-7)
        return false;
    point = pos.xyz / pos.w;
    return true;
}

// Return signed separation along the camera ray. Do not sample through
// islands, bridges or the edge of the screen.
bool bedGap(vec3 target, float surfaceY, out vec2 uv, out vec3 hit, out float gap) {
    vec4 clip = viewProjection * vec4(target, 1);
    if (clip.w <= 0.001)
        return false;
    uv = clip.xy / clip.w * 0.5 + 0.5;
    if (!bottomAt(uv, hit) || hit.y <= surfaceY ||
        textureLod(waterCoverage, uv, 0.0).r < 0.90)
        return false;
    gap = dot(target - hit, normalize(target - cameraPosition));
    return true;
}

float refractedBed(vec3 point, vec3 ray, float thickness, inout vec3 bed) {
    if (ray.y <= 0.02 || thickness >= 160.0)
        return 0.0;
    vec2 uv;
    vec3 hit;
    float gap;
    vec3 slope = ray / ray.y;
    if (traceBed) {
        // Bracket the first intersection, then bisect in vertical world units.
        float lo = 0.0, hi = 0.0;
        for (int i = 1; i <= 12; ++i) {
            float h = 180.0 * float(i * i) / 144.0;
            if (!bedGap(point + slope * h, point.y, uv, hit, gap))
                return 0.0;
            if (gap >= 0.0) {
                hi = h;
                break;
            }
            lo = h;
        }
        if (hi == 0.0)
            return 0.0;
        for (int i = 0; i < 5; ++i) {
            float mid = 0.5 * (lo + hi);
            if (!bedGap(point + slope * mid, point.y, uv, hit, gap))
                return 0.0;
            if (gap < 0.0) lo = mid;
            else hi = mid;
        }
        if (!bedGap(point + slope * hi, point.y, uv, hit, gap) || abs(gap) > 4.0)
            return 0.0;
    } else if (!bedGap(point + slope * thickness, point.y, uv, hit, gap)) {
        return 0.0;
    }
    vec2 border = min(uv, 1.0 - uv);
    float confidence = smoothstep(0.0, 0.04, min(border.x, border.y));
    confidence *= smoothstep(0.90, 1.0, textureLod(waterCoverage, uv, 0.0).r);
    if (traceBed)
        confidence *= 1.0 - smoothstep(2.0, 4.0, abs(gap));
    else
        confidence *= 1.0 - smoothstep(10.0, 70.0, abs(hit.y - point.y - thickness));
    bed = textureLod(bedColor, uv, 0.0).rgb;
    return confidence;
}

// Trace the transmitted ray against the opaque scene. Reject above-water
// samples (banks, bridges and actors) instead of pulling them into the pool.
vec3 shadeWater(vec3 base, vec2 sampleUv, vec3 point, vec3 view, vec3 normal, float crest, float coverage, float footprint) {
    vec3 bottom;
    bool valid = hasBed && bottomAt(sampleUv, bottom) && bottom.y > point.y + 0.35;
    float thickness = valid ? clamp(bottom.y - point.y, 0.0, 420.0) : 88.0;
    vec3 transmitted = refract(-view, normal, 1.0 / 1.333);
    vec3 bed = base;
    float detail = 1.0 - smoothstep(4.0, 26.0, footprint);
    // Visibility belongs to the water column, not the success of a screen
    // space ray. An actor can hide the displaced sample without changing the
    // water behind it. Fall back to the bed directly below this screen pixel
    // with identical absorption and caustics, never the brighter surface.
    float visibility = valid ? detail * (1.0 - smoothstep(55.0, 160.0, thickness)) : 0.0;
    if (visibility > 0.0) {
        vec3 localBed = textureLod(bedColor, sampleUv, 0.0).rgb;
        float confidence = refractedBed(point, transmitted, thickness, bed);
        bed = mix(localBed, bed, confidence);
    }

    vec2 p = (point.xz + worldOrigin) / 128.0;
    float t = waterParams.z;
    float light = dot(base, LUMA);
    float depth = thickness / max(0.4, transmitted.y);
    // Longer paths lose red first. Retain local sky, shadows and biome hue.
    vec3 transmission = exp(-depth * vec3(0.012, 0.0053, 0.0041));
    vec3 scatter = base * vec3(0.25, 0.67, 0.77) + light * vec3(0.01, 0.10, 0.07);
    vec3 shallow = mix(base, bed * vec3(0.88, 1.02, 1.01), visibility * 0.54);
    vec3 color = mix(scatter, shallow, transmission);
    float ripple = mix(0.5, waterNoise(p * 4.0 + normal.xz * 5.0 + vec2(0.11, -0.07)*t), detail);
    float lattice = abs(sin(17.0*p.x + 4.0*ripple + t) + sin(19.0*p.y - 3.0*ripple - 1.3*t));
    float caustic = 1.0 - smoothstep(0.0, 0.18, lattice);
    color *= 1.0 + (0.14*caustic - 0.02) * waterParams.x * visibility * transmission.g;

    float facing = clamp(dot(view, normal), 0.0, 1.0);
    float grazing = pow(1.0 - facing, 4.0);
    vec3 environment = sqrt(clamp(mistColor,0.0,1.0));
    float available = smoothstep(.025,.15,dot(environment,LUMA));
    vec3 sky = mix(base, mix(vec3(.68,.85,1.0)*light,
        environment * min(1.0,light/(.15+dot(environment,LUMA))),available*.7),.48);
    float skylight = clamp(0.27 + 0.5*grazing + 1.8*dot(normal.xz, view.xz) + 0.17*crest, 0.0, 0.90);
    color = mix(color, sky, skylight);
    vec3 sun = sunlight + view;
    float spec = max(0.0, dot(normal, sun * inversesqrt(max(dot(sun, sun), 0.00001))));
    float glint = (0.78*pow(min(spec, 1.0), 460.0) +
                   0.22*pow(min(spec,1.0),110.0)) * detail;
    color += vec3(1.0, 0.96, 0.86) * light * glint * (0.13 + 0.24*ripple);

    // A hole in the water mask can be a swimming actor or a pier. Only
    // generate shoreline foam where the pre-water bed is actually shallow.
    if (waterParams.y > 0.0 && valid && thickness < 31.0 && detail > 0.0) {
        float shore = (1.0 - smoothstep(2.0, 23.0, thickness + 7.0*crest)) * detail;
        float flecks = waterNoise(p * 26.0 + ripple * 2.1);
        float foam = smoothstep(0.36, 0.79, 0.6*ripple + 0.4*flecks + 0.16*crest);
        color = mix(color, vec3(0.88, 0.97, 1.0) * min(1.0, 1.5*light+0.12),
                    shore * foam * waterParams.y);
    }
    return mix(base, clamp(color, 0.0, 1.0), coverage * naturalWater);
}
