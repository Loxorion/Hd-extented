package hdextended;

import java.util.List;
import org.junit.Test;
import rs117.hd.scene.lights.Light;
import rs117.hd.scene.lights.LightDefinition;
import rs117.hd.scene.lights.LightType;
import static org.junit.Assert.*;

public class FireSourcesTest {
	private Light light(String name,float x,float r,float g,float b) {
		var def=new LightDefinition();
		def.description=name;
		def.color=new float[]{r,g,b};
		def.type=LightType.FLICKER;
		var light=new Light(def);
		light.worldLight=true;
		light.visible=true;
		light.radius=450;
		light.strength=10f;
		light.pos[0]=x;
		light.pos[2]=700;
		return light;
	}

	@Test public void selectVisibleAmbientFiresOnly() {
		Light fire=light("FIRE",100,1,.3f,.04f);
		Light duplicate=light("FIRE_LARGE",102,1,.3f,.04f);
		Light torch=light("WALL_TORCH",220,.9f,.25f,.02f);
		Light unlit=light("TORCH_UNLIT",360,1,.3f,.01f);
		Light spell=light("FIREBALL_PROJECTILE",400,1,.3f,.01f);
		Light blue=light("FIRE",450,.1f,.2f,1);
		Light hidden=light("FIRE",500,1,.3f,.01f);
		hidden.hiddenTemporarily=true;
		List<FireSources.Source> result=FireSources.select(List.of(fire,duplicate,torch,unlit,spell,blue,hidden),7);
		assertEquals(2,result.size());
		assertEquals(100,result.get(0).x,0f);
		assertEquals(220,result.get(1).x,0f);
		assertEquals(450,fire.radius,0f);
		assertEquals(10,fire.strength,0f);
		assertEquals(1,fire.color[0],0f);
		assertTrue(result.get(0).radius<fire.radius);
		assertTrue(FireSources.select(List.of(fire),0).isEmpty());
	}
}
