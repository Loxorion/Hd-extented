package hdextended;

import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import rs117.hd.opengl.shader.ShaderException;
import rs117.hd.opengl.shader.ShaderIncludes;
import rs117.hd.opengl.shader.ShaderProgram;
import rs117.hd.utils.ResourcePath;
import static org.lwjgl.opengl.GL33C.*;

/** Two tiny GPU-only targets hold the adapted exposure. No readback on the render thread. */
@Slf4j
final class ExposureMeter {
	static final int UNIT=GL_TEXTURE0+15;
	private final int[] texture=new int[2], fbo=new int[2];
	private Program program=new Program();
	private int current;
	private long last;
	private boolean failed;

	boolean update(int target,int[] viewport,int fullscreenVao) {
		if(failed) return false;
		try {
			if(!ensure()) return false;
			int next=1-current;
			long now=System.nanoTime();
			float dt=last==0 ? .016f : Math.max(.001f,Math.min(.10f,(now-last)/1e9f));
			last=now;
			glBindFramebuffer(GL_DRAW_FRAMEBUFFER,fbo[next]);
			glViewport(0,0,1,1);
			glActiveTexture(UNIT);
			glBindTexture(GL_TEXTURE_2D,texture[current]);
			program.use();
			program.seconds.set(dt);
			glBindVertexArray(fullscreenVao);
			glDrawArrays(GL_TRIANGLES,0,3);
			glBindVertexArray(0);
			glUseProgram(0);
			if(glGetError()!=GL_NO_ERROR) throw new IllegalStateException("Exposure meter draw failed");
			current=next;
			glActiveTexture(UNIT);
			glBindTexture(GL_TEXTURE_2D,texture[current]);
			return true;
		} catch(RuntimeException | ShaderException | IOException ex) {
			log.warn("HD Extended exposure meter unavailable.",ex);
			destroy();
			failed=true;
			return false;
		} finally {
			glBindFramebuffer(GL_FRAMEBUFFER,target);
			glViewport(viewport[0],viewport[1],viewport[2],viewport[3]);
		}
	}

	private boolean ensure() throws ShaderException,IOException {
		if(fbo[0]!=0) return true;
		if(!program.isValid())
			program.compile(new ShaderIncludes().addIncludePath(ResourcePath.path(ExposureMeter.class))
				.addInclude("HD_VERSION","#version 330\n"));
		for(int i=0;i<2;i++) {
			texture[i]=glGenTextures();
			glActiveTexture(UNIT);
			glBindTexture(GL_TEXTURE_2D,texture[i]);
			glTexImage2D(GL_TEXTURE_2D,0,GL_R16F,1,1,0,GL_RED,GL_FLOAT,0L);
			glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
			glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
			fbo[i]=glGenFramebuffers();
			glBindFramebuffer(GL_DRAW_FRAMEBUFFER,fbo[i]);
			glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,texture[i],0);
			if(glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE)
				throw new IllegalStateException("Exposure framebuffer incomplete");
			glClearBufferfv(GL_COLOR,0,new float[]{1,0,0,1});
		}
		return true;
	}

	void destroy() {
		for(int i=0;i<2;i++) {
			if(fbo[i]!=0) glDeleteFramebuffers(fbo[i]);
			if(texture[i]!=0) glDeleteTextures(texture[i]);
			fbo[i]=texture[i]=0;
		}
		program.destroy();
		current=0; last=0; failed=false;
	}

	private static final class Program extends ShaderProgram {
		final UniformTexture scene=addUniformTexture("sceneColor");
		final UniformTexture prior=addUniformTexture("priorExposure");
		final Uniform1f seconds=addUniform1f("seconds");
		Program() { super(t->t.add(GL_VERTEX_SHADER,"scene_present_vert.glsl").add(GL_FRAGMENT_SHADER,"exposure_meter.glsl")); }
		@Override protected void initialize() {
			scene.set(rs117.hd.HdPlugin.TEXTURE_UNIT_SCENE_PRESENTATION);
			prior.set(UNIT);
		}
	}
}
