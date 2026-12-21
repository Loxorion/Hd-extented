// Supplemental lighting from existing visible 117 HD emitters.
const int MAX_FIRE_LIGHTS=6;
uniform int fireCount;
uniform vec4 firePositions[MAX_FIRE_LIGHTS]; // world xyz, falloff radius
uniform vec4 fireColors[MAX_FIRE_LIGHTS];    // linear RGB, normalized live strength
uniform vec4 fireScreens[MAX_FIRE_LIGHTS];   // emitter uv, upper column uv
uniform vec4 fireControls; // lighting, glow, shadows, heat
uniform vec3 fireExtras;   // sparks, smoke, reflections
uniform float fireClock;
uniform bool fireWaterMask;

float flameWarm(vec3 c) {
    return smoothstep(.12,.38,c.r-c.b)*smoothstep(.35,.73,max(c.r,c.g))*
           smoothstep(.12,.38,c.g)*(1.0-smoothstep(.48,.85,c.b));
}

bool projectFire(vec3 point,out vec2 uv) {
    vec4 clip=viewProjection*vec4(point,1.0);
    if(clip.w<=0.001) return false;
    uv=clip.xy/clip.w*.5+.5;
    return all(greaterThan(uv,vec2(.001))) && all(lessThan(uv,vec2(.999)));
}

float sourceVisibility(int i) {
    vec2 uv=fireScreens[i].xy;
    vec3 visible;
    if(!worldPosition(ivec2(uv*vec2(textureSize(sceneDepth,0))),visible)) return 1.0;
    vec3 source=firePositions[i].xyz;
    float gap=dot(source-visible,normalize(source-cameraPosition));
    return 1.0-smoothstep(10.0,45.0,gap);
}

float fireFlicker(int i) {
    // Existing light strength already includes the 117 HD flicker. Add
    // only a restrained, deterministic fast variation to the supplemental effect.
    float seed=dot(firePositions[i].xz+worldOrigin,vec2(.029,.047));
    return .90+.10*sin(fireClock*9.7+seed)+.06*sin(fireClock*16.1-seed*.7);
}

float fireRayVisibility(vec3 from,vec3 to,vec3 normal,float range) {
    if(fireControls.z<=0.0) return 1.0;
    float occlusion=0.0;
    int steps=qualityLevel<.9?3:5;
    for(int j=0;j<steps;j++) {
        float t=(float(j)+1.0)/float(steps+1);
        vec3 point=mix(from+normal*3.0,to,t);
        vec2 uv;
        if(!projectFire(point,uv)) continue;
        vec3 blocker;
        if(!worldPosition(ivec2(uv*vec2(textureSize(sceneDepth,0))),blocker)) continue;
        float gap=dot(point-blocker,normalize(point-cameraPosition));
        // Depth alone cannot identify offscreen geometry. Only subtract the
        // added light when a nearby, visible surface crosses its ray.
        float close=1.0-smoothstep(24.0,min(96.0,range*.32),length(point-blocker));
        float endpoint=smoothstep(9.0,25.0,length(blocker-from))*
            smoothstep(9.0,25.0,length(blocker-to));
        occlusion=max(occlusion,smoothstep(3.0,19.0,gap)*close*endpoint);
    }
    return 1.0-.85*fireControls.z*occlusion;
}

void fireSurface(ivec2 pixel,vec3 world,vec3 view,vec3 base,float water,vec3 waterNormal,
                 out vec3 lighting,out vec3 emission,out vec3 reflection) {
    lighting=emission=reflection=vec3(0);
    if(fireCount<=0) return;
    vec3 normal=waterNormal;
    bool normalReady=water>.01;
    for(int i=0;i<fireCount;i++) {
        vec3 source=firePositions[i].xyz;
        vec3 delta=source-world;
        float radius=firePositions[i].w;
        float distance=length(delta);
        if(distance>=radius) continue;
        float visible=sourceVisibility(i);
        if(visible<=.01) continue;
        float power=fireColors[i].w*visible*fireFlicker(i);
        vec3 tint=clamp(fireColors[i].rgb,vec3(.0),vec3(1.0));
        float falloff=1.0-smoothstep(radius*.12,radius,distance);
        float attenuation=falloff*falloff/(1.0+pow(distance/max(25.0,radius*.42),2.0));
        if(distance<.001) continue;
        vec3 direction=delta/distance;

        if(fireControls.y>0.0 && water<.01) {
            float emitter=1.0-smoothstep(radius*.035,min(65.0,radius*.17),distance);
            emission+=sqrt(tint)*flameWarm(base)*emitter*power*fireControls.y*.30;
        }
        if((water<.01 && fireControls.x<=0.0) || (water>=.01 && fireExtras.z<=0.0)) continue;
        if(!normalReady) {
            vec3 dx=surfaceTangent(pixel,ivec2(1,0),world);
            vec3 dy=surfaceTangent(pixel,ivec2(0,1),world);
            normal=cross(dx,dy);
            if(length(normal)<1e-5) continue;
            normal=normalize(normal);
            if(dot(normal,view)<0.0) normal=-normal;
            normalReady=true;
        }
        float incidence=max(dot(normal,direction),0.0);
        if(incidence<=.005) continue;
        float visibility=fireRayVisibility(world,source,normal,radius);
        if(water>.01) {
            vec3 halfVector=normalize(direction+view+vec3(0,-.0001,0));
            float spec=pow(max(dot(normal,halfVector),0.0),45.0);
            reflection+=sqrt(tint)*spec*attenuation*power*visibility*fireExtras.z*.68*water;
        } else {
            lighting+=tint*incidence*attenuation*power*visibility*fireControls.x*.85;
        }
    }
    lighting=clamp(lighting,0.0,.55);
    emission=clamp(emission,0.0,.60);
    reflection=clamp(reflection,0.0,.65);
}

float warmEmitter(int i) {
    vec2 uv=fireScreens[i].xy;
    vec2 top=fireScreens[i].zw;
    float warm=flameWarm(textureLod(sceneColor,uv,0.0).rgb);
    warm=max(warm,flameWarm(textureLod(sceneColor,mix(uv,top,.20),0.0).rgb));
    warm=max(warm,flameWarm(textureLod(sceneColor,mix(uv,top,.40),0.0).rgb));
    return warm;
}

vec3 fireAir(vec3 color,vec3 base,bool hasWorld,vec3 world,float water) {
    if(fireCount<=0 || fireControls.y+fireControls.w+fireExtras.x+fireExtras.y<=0.0) return color;
    vec2 size=vec2(textureSize(sceneColor,0));
    vec2 aspect=vec2(size.x/size.y,1.0);
    for(int i=0;i<fireCount;i++) {
        vec2 origin=fireScreens[i].xy;
        vec2 axis=(fireScreens[i].zw-origin)*aspect;
        float lengthAxis=length(axis);
        if(lengthAxis<2.0/size.y) continue;
        vec2 rel=(fUv-origin)*aspect;
        float t=dot(rel,axis)/dot(axis,axis);
        float width=max(2.0/size.y,lengthAxis*.22);
        vec2 tangent=normalize(vec2(-axis.y,axis.x));
        float lateral=dot(rel,tangent);
        if(t<-.35 || t>1.30 || abs(lateral)>width*1.6) continue;
        float visible=sourceVisibility(i);
        if(visible<.01) continue;
        vec3 source=firePositions[i].xyz;
        // Occluding actors and walls remain crisp; all atmosphere stays on
        // or behind the projected emitter.
        if(hasWorld && length(world-cameraPosition)+18.0<length(source-cameraPosition)) continue;
        float power=fireColors[i].w*visible*fireFlicker(i);
        vec3 tint=sqrt(clamp(fireColors[i].rgb,0.0,1.0));
        float warm=warmEmitter(i);
        float halo=exp(-dot(rel,rel)/max(width*width*1.6,1e-7))*warm;
        color+=(1.0-color)*tint*halo*power*fireControls.y*.19;
        // Heat, smoke and sparks require evidence of an emissive flame in
        // the original scene. A dark/unlit torch must not create particles.
        float column=smoothstep(.02,.18,t)*(1.0-smoothstep(.72,1.22,t))*
                     (1.0-smoothstep(width*.32,width,abs(lateral)))*
                     smoothstep(.015,.10,warm);
        if(column<=.001) continue;
        float seed=dot(source.xz+worldOrigin,vec2(.037,.023));
        if(fireControls.w>0.0 && hasWorld && water<.01) {
            float wave=sin(t*19.0+fireClock*5.9+seed)+.45*sin(t*37.0-fireClock*8.0);
            vec2 offset=tangent/aspect*wave*(1.4/size.y)*column*fireControls.w*power;
            vec2 sampleUv=fUv+offset;
            vec3 sampled;
            if(worldPosition(ivec2(sampleUv*size),sampled)) {
                float footprint=max(3.0,length(world-cameraPosition)*2.0/size.y);
                float sameSurface=1.0-smoothstep(footprint*2.0,footprint*4.0+12.0,length(sampled-world));
                vec3 distorted=textureLod(sceneColor,sampleUv,0.0).rgb;
                color=clamp(color+(distorted-base)*sameSurface,0.0,1.0);
            }
        }
        if(fireExtras.y>0.0) {
            float noise=waterNoise(vec2(lateral/max(width,.0001)*2.5-seed,t*4.0-fireClock*.24));
            float opacity=column*noise*fireExtras.y*power*.16;
            color=mix(color,vec3(.20,.17,.145),opacity);
        }
        if(fireExtras.x>0.0) {
            for(int j=0;j<3;j++) {
                float phase=fract(fireClock*(.32+.035*float(j))+seed+float(j)*.347);
                float sideways=sin(seed+float(j)*2.3+phase*3.8)*width*.52;
                vec2 spark=axis*(.12+.96*phase)+tangent*sideways;
                float d=length(rel-spark)*size.y;
                float shape=(1.0-smoothstep(.45,1.8,d))*(1.0-smoothstep(.65,1.0,phase));
                color+=(1.0-color)*vec3(1.0,.64,.19)*shape*fireExtras.x*power;
            }
        }
    }
    return clamp(color,0.0,1.0);
}
