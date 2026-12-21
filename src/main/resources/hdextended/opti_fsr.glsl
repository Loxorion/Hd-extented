// AMD FSR 1 float kernels from OptiScaler's output_scaling/fsr1 tree.
// The OpenGL callbacks replace the Direct3D/Vulkan input bindings.
#define A_GPU 1
#define A_GLSL 1
#define FSR_EASU_F 1
#define FSR_RCAS_F 1
#define FSR_RCAS_DENOISE 1
#include <fsr1/ffx_a.h>
#include <fsr1/ffx_fsr1.h>

uniform vec2 outputSize;
vec4 FsrEasuRF(vec2 p) { return textureGather(sceneColor, p, 0); }
vec4 FsrEasuGF(vec2 p) { return textureGather(sceneColor, p, 1); }
vec4 FsrEasuBF(vec2 p) { return textureGather(sceneColor, p, 2); }
vec4 FsrRcasLoadF(ivec2 p) {
    return texelFetch(sceneColor, clamp(p, ivec2(0), textureSize(sceneColor, 0) - 1), 0);
}
void FsrRcasInputF(inout float r, inout float g, inout float b) {}

vec3 optiFsr(vec3 base) {
    vec2 source = vec2(textureSize(sceneColor, 0));
    vec3 c;
    uvec4 c0, c1, c2, c3;
    if (any(lessThan(source, outputSize))) {
        FsrEasuCon(c0, c1, c2, c3, source.x, source.y, source.x, source.y, outputSize.x, outputSize.y);
        FsrEasuF(c, uvec2(fUv * outputSize), c0, c1, c2, c3);
    } else {
        FsrRcasCon(c0, 0.7);
        FsrRcasF(c.r, c.g, c.b, uvec2(fUv * source), c0);
    }
    return any(isnan(c)) || any(isinf(c)) ? base : clamp(c, 0.0, 1.0);
}
