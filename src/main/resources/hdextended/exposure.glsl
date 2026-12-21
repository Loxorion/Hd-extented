uniform sampler2D adaptedExposure;
uniform float exposureStrength;
uniform float nightLighting;

vec3 exposeScene(vec3 color) {
    if(exposureStrength<=0.0) return color;
    float gain=mix(1.0,texelFetch(adaptedExposure,ivec2(0),0).r,exposureStrength);
    vec3 linear=color*color;
    float y=dot(linear,LUMA);
    // Continuous shoulder preserves white and prevents overexposure.
    float mapped=y*gain/(1.0+(gain-1.0)*y);
    return clamp(sqrt(linear*(mapped/max(y,1e-6))),0.0,1.0);
}

vec3 lightNight(vec3 color) {
    if(nightLighting<=0.0) return color;
    float darkness=1.0-smoothstep(.025,.18,dot(mistColor,LUMA));
    float amount=nightLighting*darkness;
    if(amount<.001) return color;
    float y=dot(color,LUMA);
    vec3 local=textureLod(sceneColor,fUv,3.0).rgb;
    vec3 wide=textureLod(sceneColor,fUv,5.0).rgb;
    float source=smoothstep(.30,.75,dot(local,LUMA));
    vec3 glow=mix(local,wide,.32)*source*.14;
    // Light nearby surfaces while keeping black and dark night silhouettes.
    float receiver=smoothstep(.025,.13,y)*(1.0-smoothstep(.65,.95,y));
    vec3 lit=color+(1.0-color)*glow*amount*receiver;
    return clamp(lit,0.0,1.0);
}
