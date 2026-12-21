uniform sampler2D previousColor;
uniform sampler2D previousDepth;
uniform mat4 previousProjection;
uniform mat4 previousInverse;
uniform float temporalStrength;

// The old sample must represent the same visible surface, in world space.
// Clamp any residual color to the current neighborhood and reject cuts.
vec3 temporalResolve(vec3 current, vec3 result, vec3 world) {
    vec4 clip=previousProjection*vec4(world,1.0);
    if(clip.w<=0.001) return result;
    vec2 priorUv=clip.xy/clip.w*.5+.5;
    vec2 size=vec2(textureSize(previousDepth,0));
    if(any(lessThan(priorUv,1.0/size)) || any(greaterThan(priorUv,1.0-1.0/size))) return result;
    vec2 offset=priorUv-fUv;
    if(length(offset)>0.15) return result;
    ivec2 previousPixel=ivec2(priorUv*size);
    float depth=texelFetch(previousDepth,previousPixel,0).r;
    if(depth<=1e-7) return result;
    vec2 sampleUv=(vec2(previousPixel)+0.5)/size;
    vec4 p=previousInverse*vec4(sampleUv*2.0-1.0,depth*2.0-1.0,1.0);
    if(abs(p.w)<1e-7) return result;
    vec3 oldWorld=p.xyz/p.w;
    float footprint=max(2.0,2.0*abs(clip.w)/min(size.x,size.y));
    float error=length(oldWorld-world);
    float confidence=1.0-smoothstep(footprint,footprint*2.0+2.0,error);
    if(confidence<=0.0) return result;

    // Bilinear history crosses four depth samples. Reject color from a
    // different silhouette when the four samples disagree in depth.
    ivec2 corner=ivec2(floor(priorUv*size-.5));
    vec4 depths=vec4(texelFetch(previousDepth,corner,0).r,
        texelFetch(previousDepth,corner+ivec2(1,0),0).r,
        texelFetch(previousDepth,corner+ivec2(0,1),0).r,
        texelFetch(previousDepth,corner+ivec2(1,1),0).r);
    float spread=max(max(depths.x,depths.y),max(depths.z,depths.w))-
                 min(min(depths.x,depths.y),min(depths.z,depths.w));
    confidence*=1.0-smoothstep(.0015,.010,spread);
    if(confidence<=0.0) return result;
    vec3 old=textureLod(previousColor,priorUv,0.0).rgb;
    vec3 diff=abs(old-current);
    float mismatch=max(diff.r,max(diff.g,diff.b));
    vec3 low=current, high=current;
    vec2 t=1.0/size;
    const vec2 side[4]=vec2[4](vec2(1,0),vec2(-1,0),vec2(0,1),vec2(0,-1));
    for(int i=0;i<4;i++) {
        vec3 c=textureLod(sceneColor,fUv+side[i]*t,0.0).rgb;
        low=min(low,c);
        high=max(high,c);
    }
    // At high contrast and disocclusions favor current-frame color.
    confidence*=1.0-smoothstep(.025,.085,mismatch);
    confidence*=1.0-smoothstep(.035,.15,length(offset));
    confidence*=1.0-smoothstep(.15,.65,dot(high-low,LUMA));
    float weight=temporalStrength*.58*confidence;
    return clamp(result+(clamp(old,low,high)-current)*weight,0.0,1.0);
}
