uniform float materialRelief;

// World-space microstructure with a smooth fade once the surface is too far
// away to resolve the grain. Triplanar mapping avoids camera-relative texture drift.
float reliefField(vec3 p, float wood) {
    float grain = volumeNoise(vec3(p.x * 0.12, p.y * 0.012, p.z * 0.12));
    float rings = sin((p.x + p.z + 6.0 * grain) * 0.19) * 0.5 + 0.5;
    float stone = volumeNoise(p * 0.065) * 0.65 + volumeNoise(p * 0.17) * 0.35;
    return mix(stone, mix(grain, rings, 0.34), wood);
}
vec3 materialDetail(vec3 color, ivec2 pixel, vec3 world, vec3 view) {
    vec3 dx = surfaceTangent(pixel, ivec2(1,0), world);
    vec3 dy = surfaceTangent(pixel, ivec2(0,1), world);
    vec3 area = cross(dx,dy);
    if (length(area) < 1e-5) return color;
    vec3 normal = normalize(area);
    if (dot(normal,view) < 0.0) normal = -normal;
    float footprint = max(length(dx),length(dy));
    float fade = 1.0 - smoothstep(3.0, 17.0, footprint);
    float green = smoothstep(0.015, 0.12, color.g-max(color.r,color.b));
    float blue = smoothstep(0.02, 0.12, color.b-color.r);
    float wood = smoothstep(0.025, 0.16, color.r-color.b) * (1.0-green);
    float amount = materialRelief * fade * (1.0-green) * (1.0-blue);
    if (amount < 0.01) return color;
    vec3 p = world + vec3(worldOrigin.x,0.0,worldOrigin.y);
    vec3 tangent = normalize(dx);
    vec3 bitangent = normalize(cross(normal,tangent));
    float h = reliefField(p,wood);
    float a = reliefField(p+tangent*2.0,wood)-reliefField(p-tangent*2.0,wood);
    float b = reliefField(p+bitangent*2.0,wood)-reliefField(p-bitangent*2.0,wood);
    vec3 bumped = normalize(normal - (a*tangent+b*bitangent)*0.7);
    vec3 sun = normalize(sunlight+vec3(0,-0.0001,0));
    float lighting = clamp(dot(bumped,sun)-dot(normal,sun),-0.45,0.45);
    // Stone grains and wooden fibres are lit differently. Large planar,
    // neutral vertical surfaces also get restrained masonry seams.
    float masonry = (1.0-wood) * (1.0-smoothstep(0.22,0.50,abs(normal.y)));
    if (masonry > 0.08) {
        vec3 aWorld, bWorld;
        int reach = int(clamp(55.0/max(footprint,1.0),3.0,22.0));
        if (worldPosition(pixel+ivec2(reach,0),aWorld) &&
            worldPosition(pixel+ivec2(0,reach),bWorld)) {
            float plane = max(abs(dot(aWorld-world,normal)),abs(dot(bWorld-world,normal)));
            masonry *= 1.0-smoothstep(1.5,7.0,plane);
        } else masonry = 0.0;
    }
    float along = abs(normal.x)>abs(normal.z) ? p.z : p.x;
    float row = floor(p.y/64.0);
    vec2 brick = fract(vec2(along/112.0+mod(row,2.0)*0.5,p.y/64.0));
    float seam = 1.0-smoothstep(0.015,0.065,min(min(brick.x,1.0-brick.x),min(brick.y,1.0-brick.y)));
    float relief = 1.0 + amount*(0.68*(h-0.5)+0.90*lighting-0.08*masonry*seam);
    return clamp(color * relief,0.0,1.0);
}
