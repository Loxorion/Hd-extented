package hdextended;

import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import rs117.hd.opengl.shader.ShaderException;
import rs117.hd.opengl.shader.ShaderIncludes;
import rs117.hd.opengl.shader.ShaderProgram;

import static org.lwjgl.opengl.GL33C.*;
import static rs117.hd.HdPlugin.*;

/** Interpolates finished scenes. The host owns UI composition and buffer swaps. */
@Slf4j
final class MotionFrames {
	// Reuse these slots only after material shading is complete.
	private static final int PREVIOUS = TEXTURE_UNIT_BED_COLOR;
	private static final int CURRENT = TEXTURE_UNIT_BED_DEPTH;
	private static final int MOTION = TEXTURE_UNIT_SCENE_WATER;
	private final FlowProgram flow = new FlowProgram();
	private final BlendProgram blend = new BlendProgram();
	private final Buffer motion = new Buffer();
	private Buffer current = new Buffer(), previous = new Buffer();
	private final float[] lastProjection = new float[16];
	private final float[] lastEye = new float[3];
	private int originX, originZ, width, height, factor;
	private float lastTime;
	private int measuredReal, measuredExtra;
	private long sampleStart;
	private boolean failed, valid;

	void initialize(ShaderIncludes includes) {
		valid = false;
		try {
			flow.compile(includes);
			blend.compile(includes);
		} catch (IOException | ShaderException ex) {
			log.warn("Local frame interpolation unavailable.", ex);
			destroyShader();
		}
	}

	boolean available() {
		return !failed && flow.isValid() && blend.isValid();
	}

	void destroyShader() {
		valid = false;
		flow.destroy();
		blend.destroy();
	}

	void reset() {
		current.destroy();
		previous.destroy();
		motion.destroy();
		width = height = factor = 0;
		measuredReal = measuredExtra = 0;
		valid = failed = false;
	}

	void invalidate() {
		measuredReal = measuredExtra = 0;
		valid = false;
	}

	private void disable() {
		reset();
		failed = true;
		log.warn("Interpolation disabled after an OpenGL error. Using real frames.");
	}

	boolean begin(int[] viewport, int multiplier) {
		if (multiplier <= 1 || !available() || viewport[2] <= 0 || viewport[3] <= 0) {
			invalidate();
			return false;
		}
		if (width != viewport[2] || height != viewport[3]) {
			reset();
			width = viewport[2];
			height = viewport[3];
			if (!current.allocate(width, height, false) || !previous.allocate(width, height, false) ||
				!motion.allocate((width + 5) / 6, (height + 5) / 6, true)) {
				disable();
				return false;
			}
		}
		if (factor != multiplier) {
			factor = multiplier;
			invalidate();
		}
		glBindFramebuffer(GL_FRAMEBUFFER, current.fbo);
		glViewport(0, 0, width, height);
		return true;
	}

	private boolean continuous(int x, int z, float time, float[] eye, float[] projection) {
		if (!valid || x != originX || z != originZ || time < lastTime || time - lastTime > 0.125f)
			return false;
		for (int i = 0; i < 3; ++i)
			if (Math.abs(eye[i] - lastEye[i]) > 256)
				return false;
		// Ignore translation in the last column, already checked using eye.
		for (int i = 0; i < 12; ++i)
			if (Math.abs(projection[i] - lastProjection[i]) > 0.45f)
				return false;
		return true;
	}

	void finish(int target, int[] viewport, int vao, int depth, float[] inverse, float[] projection,
		float[] eye, int x, int z, float time, Runnable present) {
		boolean error = false;
		if (measuredReal == 0)
			sampleStart = System.nanoTime();
		if (continuous(x, z, time, eye, projection)) {
			glBindFramebuffer(GL_FRAMEBUFFER, motion.fbo);
			glViewport(0, 0, (width + 5) / 6, (height + 5) / 6);
			flow.use();
			previous.bind(PREVIOUS);
			current.bind(CURRENT);
			glActiveTexture(TEXTURE_UNIT_SCENE_DEPTH);
			glBindTexture(GL_TEXTURE_2D, depth);
			flow.inverse.set(inverse);
			flow.previous.set(lastProjection);
			glBindVertexArray(vao);
			glDrawArrays(GL_TRIANGLES, 0, 3);
			error = glGetError() != GL_NO_ERROR;

			for (int i = 1; !error && i < factor; ++i) {
				glBindFramebuffer(GL_FRAMEBUFFER, target);
				glViewport(viewport[0], viewport[1], width, height);
				glDisable(GL_BLEND);
				glDisable(GL_DEPTH_TEST);
				glDisable(GL_CULL_FACE);
				glColorMask(true, true, true, true);
				blend.use();
				previous.bind(PREVIOUS);
				current.bind(CURRENT);
				motion.bind(MOTION);
				blend.phase.set((float) i / factor);
				glBindVertexArray(vao);
				glDrawArrays(GL_TRIANGLES, 0, 3);
				error = glGetError() != GL_NO_ERROR;
				if (!error) {
					try {
						present.run();
						measuredExtra++;
					} catch (RuntimeException ex) {
						log.warn("Could not present intermediate frame.", ex);
						error = true;
					}
				}
			}
		}

		// Return the exact current image. Never feed an intermediate or UI image back.
		glBindVertexArray(0);
		glUseProgram(0);
		glBindFramebuffer(GL_READ_FRAMEBUFFER, current.fbo);
		glBindFramebuffer(GL_DRAW_FRAMEBUFFER, target);
		glBlitFramebuffer(0, 0, width, height, viewport[0], viewport[1], viewport[0] + width,
			viewport[1] + height, GL_COLOR_BUFFER_BIT, GL_NEAREST);
		glBindFramebuffer(GL_FRAMEBUFFER, target);
		glViewport(viewport[0], viewport[1], width, height);
		if (error) {
			disable();
			return;
		}
		++measuredReal;
		if (measuredReal == 120) {
			log.debug("HD Extended local {}x: {} real frames, {} intermediate swaps in {} ms",
				factor, measuredReal, measuredExtra, (System.nanoTime() - sampleStart) / 1_000_000);
			measuredReal = measuredExtra = 0;
		}
		System.arraycopy(projection, 0, lastProjection, 0, 16);
		System.arraycopy(eye, 0, lastEye, 0, 3);
		originX = x;
		originZ = z;
		lastTime = time;
		Buffer swap = previous;
		previous = current;
		current = swap;
		valid = true;
	}

	private static final class Buffer {
		int fbo, texture;

		boolean allocate(int w, int h, boolean floating) {
			texture = glGenTextures();
			bind(CURRENT);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
			glTexImage2D(GL_TEXTURE_2D, 0, floating ? GL_RGBA16F : GL_RGBA8, w, h, 0, GL_RGBA,
				floating ? GL_HALF_FLOAT : GL_UNSIGNED_BYTE, 0L);
			glBindTexture(GL_TEXTURE_2D, 0);
			fbo = glGenFramebuffers();
			glBindFramebuffer(GL_FRAMEBUFFER, fbo);
			glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
			return glGetError() == GL_NO_ERROR && glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE;
		}

		void bind(int unit) {
			glActiveTexture(unit);
			glBindTexture(GL_TEXTURE_2D, texture);
		}

		void destroy() {
			if (fbo != 0) glDeleteFramebuffers(fbo);
			if (texture != 0) glDeleteTextures(texture);
			texture = fbo = 0;
		}
	}

	private static class PairProgram extends ShaderProgram {
		final UniformTexture prev = addUniformTexture("previousColor");
		final UniformTexture next = addUniformTexture("currentColor");

		PairProgram(String file) {
			super(t -> t.add(GL_VERTEX_SHADER, "scene_present_vert.glsl").add(GL_FRAGMENT_SHADER, file));
		}

		@Override
		protected void initialize() {
			prev.set(PREVIOUS);
			next.set(CURRENT);
		}
	}

	private static final class FlowProgram extends PairProgram {
		final UniformTexture depth = addUniformTexture("sceneDepth");
		final UniformMat4 inverse = addUniformMat4("inverseCurrent");
		final UniformMat4 previous = addUniformMat4("previousProjection");

		FlowProgram() { super("flow_frag.glsl"); }

		@Override
		protected void initialize() {
			super.initialize();
			depth.set(TEXTURE_UNIT_SCENE_DEPTH);
		}
	}

	private static final class BlendProgram extends PairProgram {
		final UniformTexture motion = addUniformTexture("motion");
		final Uniform1f phase = addUniform1f("phase");

		BlendProgram() { super("interpolate_frag.glsl"); }

		@Override
		protected void initialize() {
			super.initialize();
			motion.set(MOTION);
		}
	}
}
