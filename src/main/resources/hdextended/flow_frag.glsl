#version 330
// Backward motion in UV units. The camera supplies the large displacement.
// A local luminance search handles small, independently moving features.
uniform sampler2D previousColor;
uniform sampler2D currentColor;
uniform sampler2D sceneDepth;
uniform mat4 inverseCurrent;
uniform mat4 previousProjection;
in vec2 fUv;
out vec4 flow;
const vec3 luma = vec3(0.2126, 0.7152, 0.0722);

vec4 patch(sampler2D source, vec2 uv, vec2 stepUV) {
    return vec4(dot(textureLod(source, uv + stepUV, 0).rgb, luma),
                dot(textureLod(source, uv - stepUV, 0).rgb, luma),
                dot(textureLod(source, uv + vec2(stepUV.x, -stepUV.y), 0).rgb, luma),
                dot(textureLod(source, uv - vec2(stepUV.x, -stepUV.y), 0).rgb, luma));
}

void main() {
    vec2 size = vec2(textureSize(currentColor, 0));
    float z = textureLod(sceneDepth, fUv, 0).r;
    vec4 world = inverseCurrent * vec4(fUv * 2.0 - 1.0, z * 2.0 - 1.0, 1.0);
    vec4 projected = previousProjection * world;
    vec2 camera = vec2(0);
    if (z > 1e-7 && projected.w > 0.001)
        camera = projected.xy / projected.w * 0.5 + 0.5 - fUv;
    if (any(greaterThan(abs(camera), vec2(0.18)))) {
        flow = vec4(0);
        return;
    }
    vec2 stepUV = vec2(1.75) / size;
    vec4 reference = patch(currentColor, fUv, stepUV);
    vec2 best = camera;
    float cost = dot(abs(patch(previousColor, fUv + camera, stepUV) - reference), vec4(0.25));
    if (cost > 0.009) {
        for (int radius = 4; radius >= 1; radius /= 2) {
            vec2 start = best;
            for (int i = 0; i < 9; ++i) {
                if (i == 4) continue;
                vec2 offset = vec2(i % 3 - 1, i / 3 - 1) * float(radius) / size;
                vec2 candidate = start + offset;
                vec4 difference = abs(reference - patch(previousColor, fUv + candidate, stepUV));
                float score = dot(difference, vec4(0.25)) + 0.0015 * length((candidate - camera) * size);
                if (score < cost) {
                    best = candidate;
                    cost = score;
                }
            }
        }
    }
    flow = vec4(best, 1.0 - smoothstep(0.045, 0.18, cost), 1.0);
}
