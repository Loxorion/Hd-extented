package hdextended;

import com.google.inject.Key;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import rs117.hd.HdPlugin;
import rs117.hd.config.DynamicLights;
import rs117.hd.scene.LightManager;
import rs117.hd.scene.lights.Light;

/** Reads the existing renderer's already-visible fire lights. Never changes a light. */
final class FireSources {
	static final int LIMIT=6;
	static final Supplier<List<Source>> NONE=Collections::emptyList;

	static final class Source {
		final float x,y,z,radius,r,g,b,power;
		Source(float x,float y,float z,float radius,float r,float g,float b,float power) {
			this.x=x; this.y=y; this.z=z; this.radius=radius;
			this.r=r; this.g=g; this.b=b; this.power=power;
		}

		/** Project the emitter and the hot-air column into the current scene. */
		float[] screen(float[] matrix) {
			float[] base=project(matrix,x,y,z);
			float[] top=project(matrix,x,y-Math.max(65,Math.min(112,radius*.24f)),z);
			if(base==null || top==null || base[0]<0 || base[0]>1 || base[1]<0 || base[1]>1)
				return null;
			return new float[]{base[0],base[1],top[0],top[1]};
		}
	}

	private static float[] project(float[] matrix,float x,float y,float z) {
		float w=matrix[3]*x+matrix[7]*y+matrix[11]*z+matrix[15];
		if(!Float.isFinite(w) || w<=.001f) return null;
		float u=(matrix[0]*x+matrix[4]*y+matrix[8]*z+matrix[12])/w*.5f+.5f;
		float v=(matrix[1]*x+matrix[5]*y+matrix[9]*z+matrix[13])/w*.5f+.5f;
		return Float.isFinite(u) && Float.isFinite(v) ? new float[]{u,v} : null;
	}

	static Supplier<List<Source>> existing(HdPlugin hd) {
		if(hd.getInjector()==null) return NONE;
		var binding=hd.getInjector().getExistingBinding(Key.get(LightManager.class));
		if(binding==null) return NONE;
		LightManager manager=binding.getProvider().get();
		return () -> hd.configDynamicLights==null || hd.configDynamicLights==DynamicLights.NONE
			? Collections.emptyList() : select(manager.getLights(),manager.getNumVisibleLights());
	}

	static List<Source> select(List<Light> lights,int visible) {
		if(visible<=0) return Collections.emptyList();
		var result=new ArrayList<Source>(LIMIT);
		for(int i=0;i<Math.min(visible,lights.size()) && result.size()<LIMIT;i++) {
			Light light=lights.get(i);
			if(!isFire(light)) continue;
			float radius=Math.max(90,Math.min(430,light.radius*.65f));
			float power=light.strength/(light.strength+5f);
			if(!Float.isFinite(radius) || !Float.isFinite(power)) continue;
			float[] p=light.pos,c=light.color;
			if(!finite(p) || !finite(c)) continue;
			// Suppress duplicate emitters at the same fire.
			boolean duplicate=false;
			for(Source existing:result) {
				float dx=existing.x-p[0],dy=existing.y-p[1],dz=existing.z-p[2];
				if(dx*dx+dy*dy+dz*dz<18*18) { duplicate=true; break; }
			}
			if(!duplicate) result.add(new Source(p[0],p[1],p[2],radius,
				Math.min(1,c[0]),Math.min(1,c[1]),Math.min(1,c[2]),power));
		}
		return result;
	}

	private static boolean finite(float[] a) {
		return a!=null && a.length>=3 && Float.isFinite(a[0]) && Float.isFinite(a[1]) && Float.isFinite(a[2]);
	}

	static boolean isFire(Light light) {
		if(light==null || light.def==null || !light.visible || light.hiddenTemporarily || light.hiddenByPlane ||
			light.markedForRemoval || light.sceneContext!=null || light.strength<=.01f ||
			light.actor!=null || light.projectile!=null || light.graphicsObject!=null ||
			(light.tileObject==null && !light.worldLight)) return false;
		String name=light.def.description;
		if(name==null || !finite(light.color)) return false;
		name=name.toUpperCase(Locale.ROOT);
		if(name.contains("UNLIT") || name.contains("EXTINGUISH") || name.contains("FIREBALL") ||
			name.contains("FIREWALL") || name.contains("LAVA") || name.contains("PROJECTILE")) return false;
		boolean flame=name.contains("FIRE") || name.contains("TORCH") || name.contains("BRAZIER") ||
			name.contains("LANTERN") || name.contains("CANDLE") || name.contains("EMBER") ||
			name.contains("BONFIRE") || name.contains("SPIT_ROAST");
		return flame && light.color[0]>.08f && light.color[0]>light.color[2]*1.5f &&
			light.color[1]>.015f;
	}
}
