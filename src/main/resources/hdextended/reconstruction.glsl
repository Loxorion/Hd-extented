#include <neural.glsl>

uniform int reconstruction;

float detailPair(vec2 stepUv) {
    return 0.5 * dot(scene(fUv - stepUv).rgb + scene(fUv + stepUv).rgb, LUMA);
}

vec3 recoverLuma(vec3 center) {
    vec2 t = 1.0 / vec2(textureSize(sceneColor, 0));
    vec4 pairs = vec4(detailPair(vec2(t.x, 0)), detailPair(vec2(0, t.y)),
                      detailPair(t), detailPair(vec2(t.x, -t.y)));
    float detail = neuralResidual(dot(center, LUMA) - pairs);
    return clamp(center + detail, 0.0, 1.0);
}

// Separable two-lobe windowed sinc, with a removable singularity at zero.
vec4 lanczosWeights(float f) {
    vec4 x = vec4(1.0 + f, f, 1.0 - f, 2.0 - f) * 3.14159265;
    vec4 w = mix(2.0 * sin(x) * sin(0.5*x) / max(x*x, vec4(1e-9)),
                 vec4(1.0), lessThan(x, vec4(0.0001)));
    return w / dot(w, vec4(1));
}

vec3 upscaleScene() {
    ivec2 size = textureSize(sceneColor, 0);
    vec2 coord = fUv * vec2(size) - 0.5;
    ivec2 start = ivec2(floor(coord)) - 1;
    vec4 wx = lanczosWeights(fract(coord.x));
    vec4 wy = lanczosWeights(fract(coord.y));
    vec3 result = vec3(0);
    vec3 low = vec3(1);
    vec3 high = vec3(0);
    for (int y = 0; y < 4; ++y) {
        for (int x = 0; x < 4; ++x) {
            ivec2 pixel = clamp(start + ivec2(x,y), ivec2(0), size - 1);
            vec3 tap = texelFetch(sceneColor, pixel, 0).rgb;
            result += wx[x] * wy[y] * tap;
            if (x > 0 && x < 3 && y > 0 && y < 3) {
                low = min(low, tap);
                high = max(high, tap);
            }
        }
    }
    return clamp(result, low, high);
}
