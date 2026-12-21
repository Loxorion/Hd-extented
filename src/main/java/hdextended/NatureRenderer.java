package hdextended;

import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import rs117.hd.opengl.shader.ShaderException;
import rs117.hd.opengl.shader.ShaderIncludes;
import rs117.hd.opengl.shader.ShaderProgram;
import rs117.hd.utils.ResourcePath;
import static org.lwjgl.opengl.GL33C.*;

/** Draws extra geometry into its own color/depth target, then exposes the layer for composition. */
@Slf4j
final class NatureRenderer {
	// OpenGL 3.3 guarantees 16 fragment units; the existing renderer uses 0-12.
	static final int TEXTURE_UNIT = GL_TEXTURE0 + 15;
	private volatile NatureScene.Snapshot snapshot = NatureScene.Snapshot.EMPTY;
	private NatureScene.Snapshot uploaded = NatureScene.Snapshot.EMPTY;
	private int uploadedQuality = -1;
	private Program program = new Program();
	private int fbo, color, depth, vao, vbo, vertices, width, height;
	private boolean failed;

	void update(NatureScene.Snapshot value) { snapshot = value; }

	boolean wanted(int x,int z,HdExtendedConfig config) {
		var current=snapshot;
		return !failed && current.baseX()==x && current.baseZ()==z && !current.anchors().isEmpty()
			&& config.trees3d()+config.grass3d()+config.plants3d()>0;
	}

	boolean draw(int source, int[] size, float[] projection, float[] camera, float[] sun,
		float[] horizon, float time, int originX, int originZ, HdExtendedConfig config) {
		if (!wanted(originX,originZ,config)) return false;
		int priorDepthFunc=glGetInteger(GL_DEPTH_FUNC);
		boolean priorDepthWrite=glGetBoolean(GL_DEPTH_WRITEMASK);
		boolean priorScissor=glIsEnabled(GL_SCISSOR_TEST);
		int priorArray=glGetInteger(GL_ARRAY_BUFFER_BINDING);
		try {
			if (!ensure(size)) return false;
			var current=snapshot;
			if (current.baseX()!=originX || current.baseZ()!=originZ) return false;
			int quality=config.trees3d() | config.grass3d()<<8 | config.plants3d()<<16;
			if (!current.equals(uploaded) || quality!=uploadedQuality) {
				float[] mesh=NatureMesh.build(current,config.trees3d(),config.grass3d(),config.plants3d());
				glBindBuffer(GL_ARRAY_BUFFER,vbo);
				glBufferData(GL_ARRAY_BUFFER,mesh,GL_DYNAMIC_DRAW);
				vertices=mesh.length/NatureMesh.STRIDE;
				uploaded=current;
				uploadedQuality=quality;
			}
			if (vertices==0) return false;
			glDisable(GL_SCISSOR_TEST);
			glBindFramebuffer(GL_READ_FRAMEBUFFER,source);
			glBindFramebuffer(GL_DRAW_FRAMEBUFFER,fbo);
			glBlitFramebuffer(0,0,width,height,0,0,width,height,GL_DEPTH_BUFFER_BIT,GL_NEAREST);
			glViewport(0,0,width,height);
			glColorMask(true,true,true,true);
			glClearBufferfv(GL_COLOR,0,new float[4]);
			glDisable(GL_BLEND);
			glDisable(GL_CULL_FACE);
			glEnable(GL_DEPTH_TEST);
			glDepthFunc(GL_GEQUAL);
			glDepthMask(true);
			program.use();
			program.projection.set(projection);
			program.camera.set(camera);
			program.sun.set(sun);
			program.horizon.set(horizon);
			program.time.set(time);
			program.origin.set(originX,originZ);
			program.distance.set(Math.max(8,Math.min(28,config.natureDistance()))*128f);
			glBindVertexArray(vao);
			glDrawArrays(GL_TRIANGLES,0,vertices);
			glBindVertexArray(0);
			glUseProgram(0);
			if (glGetError()!=GL_NO_ERROR) throw new IllegalStateException("Nature layer draw failed");
			glActiveTexture(TEXTURE_UNIT);
			glBindTexture(GL_TEXTURE_2D,color);
			return true;
		} catch (RuntimeException | ShaderException | IOException ex) {
			log.warn("HD Extended nature layer disabled for this context.",ex);
			destroy();
			failed=true;
			return false;
		} finally {
			glBindVertexArray(0);
			glBindBuffer(GL_ARRAY_BUFFER,priorArray);
			glDepthFunc(priorDepthFunc);
			glDepthMask(priorDepthWrite);
			glDisable(GL_DEPTH_TEST);
			if (priorScissor) glEnable(GL_SCISSOR_TEST);
			glUseProgram(0);
		}
	}

	private boolean ensure(int[] size) throws ShaderException,IOException {
		if (TEXTURE_UNIT-GL_TEXTURE0>=glGetInteger(GL_MAX_TEXTURE_IMAGE_UNITS)) {
			failed=true;
			return false;
		}
		if (!program.isValid()) {
			program.compile(new ShaderIncludes().addIncludePath(ResourcePath.path(NatureRenderer.class))
				.addInclude("HD_VERSION","#version 330\n"));
			vao=glGenVertexArrays();
			vbo=glGenBuffers();
			glBindVertexArray(vao);
			glBindBuffer(GL_ARRAY_BUFFER,vbo);
			for(int i=0;i<4;i++) {
				glEnableVertexAttribArray(i);
				glVertexAttribPointer(i,i==3?1:3,GL_FLOAT,false,NatureMesh.STRIDE*4,i*12L);
			}
			glBindVertexArray(0);
		}
		if (fbo!=0 && width==size[0] && height==size[1]) return true;
		releaseTarget();
		width=size[0];
		height=size[1];
		color=glGenTextures();
		glActiveTexture(TEXTURE_UNIT);
		glBindTexture(GL_TEXTURE_2D,color);
		glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,width,height,0,GL_RGBA,GL_UNSIGNED_BYTE,0L);
		glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
		glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
		glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
		glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
		depth=glGenRenderbuffers();
		glBindRenderbuffer(GL_RENDERBUFFER,depth);
		glRenderbufferStorage(GL_RENDERBUFFER,GL_DEPTH_COMPONENT32F,width,height);
		glBindRenderbuffer(GL_RENDERBUFFER,0);
		fbo=glGenFramebuffers();
		glBindFramebuffer(GL_DRAW_FRAMEBUFFER,fbo);
		glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,color,0);
		glFramebufferRenderbuffer(GL_DRAW_FRAMEBUFFER,GL_DEPTH_ATTACHMENT,GL_RENDERBUFFER,depth);
		if (glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE || glGetError()!=GL_NO_ERROR)
			throw new IllegalStateException("Nature framebuffer unavailable");
		return true;
	}

	void releaseTarget() {
		if(fbo!=0) glDeleteFramebuffers(fbo);
		if(color!=0) glDeleteTextures(color);
		if(depth!=0) glDeleteRenderbuffers(depth);
		fbo=color=depth=0;
	}

	void destroy() {
		releaseTarget();
		if(vao!=0) glDeleteVertexArrays(vao);
		if(vbo!=0) glDeleteBuffers(vbo);
		vao=vbo=vertices=0;
		program.destroy();
		uploaded=NatureScene.Snapshot.EMPTY;
		uploadedQuality=-1;
		failed=false;
	}

	private static final class Program extends ShaderProgram {
		final UniformMat4 projection=addUniformMat4("projection");
		final Uniform3f camera=addUniform3f("camera");
		final Uniform3f sun=addUniform3f("sun");
		final Uniform3f horizon=addUniform3f("horizon");
		final Uniform1f time=addUniform1f("time");
		final Uniform2f origin=addUniform2f("origin");
		final Uniform1f distance=addUniform1f("maxDistance");
		Program() { super(t->t.add(GL_VERTEX_SHADER,"nature_vert.glsl").add(GL_FRAGMENT_SHADER,"nature_frag.glsl")); }
	}
}
