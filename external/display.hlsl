// The optional small luminance model is embedded at build time.
#define vec4 float4
#include "../src/main/resources/hdextended/neural.glsl"
#undef vec4

Texture2D<float4> older : register(t0);
Texture2D<float4> newer : register(t1);
Texture2D<float4> motion : register(t2);
SamplerState linearClamp : register(s0);
cbuffer Display : register(b0) {
    float2 pixel;
    float phase;
    float detail;
    float split;
};

cbuffer InterfaceData : register(b1) {
    float2 canvasOrigin;
    float2 canvasScale;
    uint4 uiRows[80];
};

bool protectedUi(float2 uv) {
    if (canvasScale.x == 0) return false;
    float2 p = (uv - canvasOrigin) * canvasScale;
    if (any(p < 0) || any(p >= 1)) return true;
    uint2 cell = uint2(p * float2(128, 80));
    return (uiRows[cell.y][cell.x >> 5] & (1u << (cell.x & 31))) != 0;
}

struct Vertex { float4 pos : SV_Position; float2 uv : TEXCOORD; };
Vertex Triangle(uint index : SV_VertexID) {
    Vertex v;
    v.uv = float2((index << 1) & 2, index & 2);
    v.pos = float4(2*v.uv.x - 1, 1 - 2*v.uv.y, 0, 1);
    return v;
}

float luma(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }
float4 patch4(Texture2D<float4> image, float2 uv, float level) {
    float2 r = pixel * exp2(level) * 1.3;
    return float4(luma(image.SampleLevel(linearClamp, uv + r, level).rgb),
                  luma(image.SampleLevel(linearClamp, uv - r, level).rgb),
                  luma(image.SampleLevel(linearClamp, uv + float2(r.x,-r.y), level).rgb),
                  luma(image.SampleLevel(linearClamp, uv - float2(r.x,-r.y), level).rgb));
}

// Pixel displacement from the new frame to its predecessor, one vector per block.
// Coarse-to-fine search with a zero-motion candidate to stabilize stationary UI.
float4 Flow(Vertex v) : SV_Target {
    float2 uv = v.uv;
    if (protectedUi(uv)) return 0;
    float2 d = 0;
    float score = 0;
    [loop] for (int level=5; level>=0; --level) {
        float4 reference = patch4(newer, uv, level);
        float2 start = d;
        score = dot(abs(reference - patch4(older, uv, level)), 0.25);
        d = 0;
        if (score < 0.002 && level > 0) continue;
        [loop] for (uint i=0; i<9; ++i) {
            float2 q = start + (float2(i%3, i/3)-1) * exp2(float(level));
            float4 test = patch4(older, uv + q*pixel, level);
            float cost = dot(abs(reference-test), 0.25) + length(q) * 0.00012;
            if (cost < score) {
                score = cost;
                d = q;
            }
        }
    }
    return float4(d, 1 - smoothstep(0.04, 0.15, score), 1);
}

float pairY(float2 uv, float2 stepUV) {
    return 0.5 * luma(newer.SampleLevel(linearClamp, uv-stepUV, 0).rgb +
                      newer.SampleLevel(linearClamp, uv+stepUV, 0).rgb);
}
float4 Output(Vertex v) : SV_Target {
    float2 uv = v.uv;
    float3 rgb = newer.SampleLevel(linearClamp, uv, 0).rgb;
    if (protectedUi(uv) || (split > 0 && uv.x < 0.5)) return float4(rgb, 1);
    float2 sampleAt = uv;
    [branch] if (phase < 1) {
        float2 guess = motion.SampleLevel(linearClamp, uv, 0).xy * pixel;
        float3 f = motion.SampleLevel(linearClamp, uv - (1-phase)*guess, 0).xyz;
        float2 from = uv + phase*f.xy*pixel;
        float2 to = uv - (1-phase)*f.xy*pixel;
        if (protectedUi(from) || protectedUi(to)) return float4(rgb, 1);
        float3 a = older.SampleLevel(linearClamp, from, 0).rgb;
        float3 b = newer.SampleLevel(linearClamp, to, 0).rgb;
        float3 prior = older.SampleLevel(linearClamp, uv, 0).rgb;
        float3 delta = abs(a-b);
        float2 border = min(min(from, to), 1-max(from, to));
        float confidence = f.z * smoothstep(0, 0.002, min(border.x, border.y));
        confidence *= 1 - smoothstep(0.10, 0.32, max(delta.r,max(delta.g,delta.b)));
        // Never move identical pixels, including menus and chat.
        if (any(abs(rgb-prior) > 0.007)) {
            // Favor the new sample at disocclusions and abrupt cuts. Pulling
            // an unrelated old silhouette forward creates a second edge.
            float mismatch = max(delta.r, max(delta.g, delta.b));
            float3 fallback = phase < 0.5 && mismatch < 0.12 && f.z > 0.4 ? prior : rgb;
            rgb = lerp(fallback, lerp(a,b,phase), confidence);
            sampleAt = lerp(uv,to,confidence);
        }
    }
    [branch] if (detail > 0) {
        float4 pairs = float4(pairY(sampleAt, float2(pixel.x,0)), pairY(sampleAt, float2(0,pixel.y)),
                              pairY(sampleAt, pixel), pairY(sampleAt, float2(pixel.x,-pixel.y)));
        float y = luma(newer.SampleLevel(linearClamp, sampleAt, 0).rgb);
        rgb = saturate(rgb + neuralResidual(y - pairs)*detail);
    }
    return float4(rgb,1);
}
