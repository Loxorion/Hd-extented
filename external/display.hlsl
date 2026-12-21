// The optional small luminance model is embedded at build time.
#define vec4 float4
#include "../src/main/resources/hdextended/neural.glsl"
#undef vec4

Texture2D<float4> older : register(t0);
Texture2D<float4> newer : register(t1);
Texture2D<float4> motion : register(t2);
Texture2D<float4> reverseMotion : register(t3);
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

// Compare candidates across a larger footprint than the last flow level.
// Repeated patterns often match a single patch at the wrong displacement.
float matchCost(float2 uv, float2 displacement, float4 fine, float4 wide) {
    float2 q = uv + displacement * pixel;
    float4 narrowError = abs(fine - patch4(older, q, 0));
    float4 wideError = abs(wide - patch4(older, q, 2));
    return dot(narrowError, 0.15) + dot(wideError, 0.10);
}

// During a camera pan, nearby blocks see the same landscape. Recheck their
// motion against this block, rather than averaging incompatible vectors.
float4 Refine(Vertex v) : SV_Target {
    float2 uv = v.uv;
    int2 cell = int2(v.pos.xy);
    float4 initial = motion.Load(int3(cell,0));
    if (initial.w == 0) return 0;
    float4 fine = patch4(newer, uv, 0);
    float4 wide = patch4(newer, uv, 2);
    float still = matchCost(uv, 0, fine, wide);
    float2 best = 0;
    float error = still;
    uint width, height;
    motion.GetDimensions(width,height);
    // Check the current block first, then the surrounding blocks and a
    // wider ring. Stop immediately for an exact translation.
    [loop] for (uint i=0; i<49 && error>0.0005; ++i) {
        uint index = i == 0 ? 24 : (i == 24 ? 0 : i);
        int2 step = int2(index%7,index/7)-3;
        step += int2(abs(step.x)==3,abs(step.y)==3) * int2(sign(step));
        int2 at = clamp(cell + step, 0, int2(width,height)-1);
        float2 d = motion.Load(int3(at,0)).xy;
        if (all(d==best) || all(d==0)) continue;
        float2 q = uv + d*pixel;
        if (any(q<=0) || any(q>=1) || protectedUi(q)) continue;
        float score = matchCost(uv,d,fine,wide);
        if (score < error) {
            error = score;
            best = d;
        }
    }
    float reliability = (1-smoothstep(0.025,0.085,error)) *
                        smoothstep(0.001,0.008,still-error);
    return float4(best, reliability, 1);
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
        // Use the nearest motion at discontinuities. A bilinear average of
        // a tree and the ground can put an edge where neither frame had one.
        uint width, height;
        motion.GetDimensions(width,height);
        float2 size = float2(width, height);
        float3 f = motion.Load(int3(int2(uv*size),0)).xyz;
        float2 estimate = uv - (1-phase)*f.xy*pixel;
        int2 cell = clamp(int2(estimate*size),0,int2(width,height)-1);
        float3 refined = motion.Load(int3(cell,0)).xyz;
        if (length(f.xy-refined.xy) <= 2.0 || refined.z > f.z)
            f = refined;
        float2 from = uv + phase*f.xy*pixel;
        float2 to = uv - (1-phase)*f.xy*pixel;
        if (f.z > 0.35 && all(min(from,to)>=pixel*0.5) && all(max(from,to)<=1-pixel*0.5)
                && !protectedUi(from) && !protectedUi(to)) {
            float3 a = older.SampleLevel(linearClamp, from, 0).rgb;
            float3 b = newer.SampleLevel(linearClamp, to, 0).rgb;
            float3 delta = abs(a-b);
            // Only transport a verified current sample. The old frame is a
            // correspondence check, never a second layer of color or detail.
            float context = abs(luma(older.SampleLevel(linearClamp, from, 1).rgb) -
                                luma(newer.SampleLevel(linearClamp, to, 1).rgb));
            int2 reverseCell = clamp(int2(from*size),0,int2(width,height)-1);
            float3 reverse = reverseMotion.Load(int3(reverseCell,0)).xyz;
            float disagreement = length(f.xy + reverse.xy);
            float mismatch = max(delta.r,max(delta.g,delta.b));
            // A confident inverse trajectory that fails the round trip marks
            // occlusion or an ambiguous match. Keep very close color matches.
            bool consistent = reverse.z < 0.40 || disagreement <= 4.0
                || (mismatch < 0.025 && context < 0.025);
            if (consistent && context < 0.08 && mismatch <= 0.035 + 0.075*f.z) {
                rgb = b;
                sampleAt = to;
            }
        }
    }
    [branch] if (detail > 0) {
        float4 pairs = float4(pairY(sampleAt, float2(pixel.x,0)), pairY(sampleAt, float2(0,pixel.y)),
                              pairY(sampleAt, pixel), pairY(sampleAt, float2(pixel.x,-pixel.y)));
        float y = luma(newer.SampleLevel(linearClamp, sampleAt, 0).rgb);
        float4 differences = abs(y - pairs);
        // Isolated peaks in grass, soil and stone textures are already
        // resolved; do not amplify them into speckled high-contrast noise.
        float isolated = min(min(differences.x, differences.y), min(differences.z, differences.w));
        float textureProtection = 1.0 - 0.65 * smoothstep(0.025, 0.12, isolated);
        rgb = saturate(rgb + neuralResidual(y - pairs)*detail*textureProtection);
    }
    return float4(rgb,1);
}
