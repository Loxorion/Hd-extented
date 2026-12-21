#include <neural.glsl>
#include <neural_sr.glsl>
#include <neural_sr_deep.glsl>

uniform int reconstruction;

float detailPair(vec2 stepUv) {
    return 0.5 * dot(scene(fUv - stepUv).rgb + scene(fUv + stepUv).rgb, LUMA);
}

vec3 recoverLuma(vec3 center) {
    vec2 t = 1.0 / vec2(textureSize(sceneColor, 0));
    vec4 pairs = vec4(detailPair(vec2(t.x, 0)), detailPair(vec2(0, t.y)),
                      detailPair(t), detailPair(vec2(t.x, -t.y)));
    vec4 difference = dot(center, LUMA) - pairs;
    vec4 magnitude = abs(difference);
    float isolated = min(min(magnitude.x,magnitude.y),min(magnitude.z,magnitude.w));
    float detail = neuralResidual(difference) * (1.0 - 0.65*smoothstep(.025,.12,isolated));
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

// Spatial subpixel reconstruction: the learned network predicts only a small
// luminance residual from the twelve neighboring original samples.
vec3 superResolution(vec3 center) {
    ivec2 size=textureSize(sceneColor,0);
    vec2 coord=fUv*vec2(size)-0.5;
    vec2 phase=fract(coord);
    ivec2 at=ivec2(floor(coord));
    vec3 a=texelFetch(sceneColor,clamp(at,ivec2(0),size-1),0).rgb;
    vec3 b=texelFetch(sceneColor,clamp(at+ivec2(1,0),ivec2(0),size-1),0).rgb;
    vec3 c=texelFetch(sceneColor,clamp(at+ivec2(0,1),ivec2(0),size-1),0).rgb;
    vec3 d=texelFetch(sceneColor,clamp(at+ivec2(1,1),ivec2(0),size-1),0).rgb;
    vec3 base=mix(mix(a,b,phase.x),mix(c,d,phase.x),phase.y);
    vec4 inner=vec4(dot(a,LUMA),dot(b,LUMA),dot(c,LUMA),dot(d,LUMA));
    vec4 outer=vec4(
        mix(dot(texelFetch(sceneColor,clamp(at+ivec2(-1,0),ivec2(0),size-1),0).rgb,LUMA),
            dot(texelFetch(sceneColor,clamp(at+ivec2(-1,1),ivec2(0),size-1),0).rgb,LUMA),phase.y),
        mix(dot(texelFetch(sceneColor,clamp(at+ivec2(2,0),ivec2(0),size-1),0).rgb,LUMA),
            dot(texelFetch(sceneColor,clamp(at+ivec2(2,1),ivec2(0),size-1),0).rgb,LUMA),phase.y),
        mix(dot(texelFetch(sceneColor,clamp(at+ivec2(0,-1),ivec2(0),size-1),0).rgb,LUMA),
            dot(texelFetch(sceneColor,clamp(at+ivec2(1,-1),ivec2(0),size-1),0).rgb,LUMA),phase.x),
        mix(dot(texelFetch(sceneColor,clamp(at+ivec2(0,2),ivec2(0),size-1),0).rgb,LUMA),
            dot(texelFetch(sceneColor,clamp(at+ivec2(1,2),ivec2(0),size-1),0).rgb,LUMA),phase.x));
    vec4 lo=min(inner,outer),hi=max(inner,outer);
    float minimum=min(min(lo.x,lo.y),min(lo.z,lo.w));
    float maximum=max(max(hi.x,hi.y),max(hi.z,hi.w));
    float contrast=maximum-minimum;
    if(contrast<0.003) return base;
    float y=dot(base,LUMA);
    vec4 normalizedInner=(inner-y)/contrast;
    vec4 normalizedOuter=(outer-y)/contrast;
    float prediction=qualityLevel < .9 ? srResidual(normalizedInner,normalizedOuter,phase-.5)
        : deepSrResidual(normalizedInner,normalizedOuter,phase-.5);
    float residual=clamp(prediction*contrast,-.09,.09);
    float target=clamp(y+residual,minimum,maximum);
    // Preserve the original chroma; the network never synthesizes material colors.
    return clamp(base+(target-y),0.0,1.0);
}
