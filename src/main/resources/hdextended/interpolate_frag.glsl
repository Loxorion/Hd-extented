#version 330
uniform sampler2D previousColor;
uniform sampler2D currentColor;
uniform sampler2D motion;
uniform float phase;
in vec2 fUv;
out vec4 color;

void main() {
    vec3 guess = texture(motion, fUv).xyz;
    // Flow is defined on the current frame. Refine the inverse warp there.
    vec3 flow = texture(motion, fUv - (1.0 - phase) * guess.xy).xyz;
    vec2 a = fUv + phase * flow.xy;
    vec2 b = fUv - (1.0 - phase) * flow.xy;
    vec4 old = texture(previousColor, a);
    vec4 now = texture(currentColor, b);
    vec2 border = min(min(a, b), 1.0 - max(a, b));
    vec3 difference = abs(old.rgb - now.rgb);
    float confidence = flow.z * smoothstep(0.0, 0.005, min(border.x, border.y));
    confidence *= 1.0 - smoothstep(0.10, 0.34, max(difference.r, max(difference.g, difference.b)));
    // Use the nearer real sample when an object becomes hidden or exposed.
    vec4 nearest = phase < 0.5 ? texture(previousColor, fUv) : texture(currentColor, fUv);
    color = mix(nearest, mix(old, now, phase), confidence);
}
