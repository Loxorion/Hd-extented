package hdextended;

import lombok.extern.slf4j.Slf4j;

import static org.lwjgl.opengl.GL33C.*;
import static rs117.hd.HdPlugin.TEXTURE_UNIT_SCENE_WATER;

/** Per-sample water coverage, kept separate from the scene's alpha and depth. */
@Slf4j
final class WaterMask {
	private static final int[] OUTPUTS = { GL_COLOR_ATTACHMENT0, GL_COLOR_ATTACHMENT1 };
	private static final float[] CLEAR = new float[4];
	private int scene, samplesBuffer, resolved, texture;
	private boolean failed;

	boolean ready() {
		return texture != 0 && !failed;
	}

	// Called after the base renderer has bound and cleared the current scene.
	void prepare(int fbo, int[] size, int samples, boolean enabled) {
		if (!enabled) {
			destroy();
			return;
		}
		if (failed)
			return;
		if (scene != fbo) {
			destroy();
			scene = fbo;
			samplesBuffer = glGenRenderbuffers();
			glBindRenderbuffer(GL_RENDERBUFFER, samplesBuffer);
			glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, GL_R8, size[0], size[1]);
			glBindRenderbuffer(GL_RENDERBUFFER, 0);
			glBindFramebuffer(GL_DRAW_FRAMEBUFFER, scene);
			glFramebufferRenderbuffer(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT1, GL_RENDERBUFFER, samplesBuffer);
			if (glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE || glGetError() != GL_NO_ERROR) {
				disable();
				return;
			}

			texture = glGenTextures();
			glActiveTexture(TEXTURE_UNIT_SCENE_WATER);
			glBindTexture(GL_TEXTURE_2D, texture);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
			glTexImage2D(GL_TEXTURE_2D, 0, GL_R8, size[0], size[1], 0, GL_RED, GL_UNSIGNED_BYTE, 0L);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
			resolved = glGenFramebuffers();
			glBindFramebuffer(GL_DRAW_FRAMEBUFFER, resolved);
			glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
			int status = glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER);
			glBindFramebuffer(GL_DRAW_FRAMEBUFFER, scene);
			if (status != GL_FRAMEBUFFER_COMPLETE || glGetError() != GL_NO_ERROR) {
				disable();
				return;
			}
		}
		glDrawBuffers(OUTPUTS);
		glClearBufferfv(GL_COLOR, 1, CLEAR);
	}

	// The caller binds the final output framebuffer after resolving.
	boolean resolve(int[] size) {
		if (!ready())
			return false;
		glBindFramebuffer(GL_READ_FRAMEBUFFER, scene);
		glReadBuffer(GL_COLOR_ATTACHMENT1);
		glBindFramebuffer(GL_DRAW_FRAMEBUFFER, resolved);
		glBlitFramebuffer(0, 0, size[0], size[1], 0, 0, size[0], size[1], GL_COLOR_BUFFER_BIT, GL_NEAREST);
		glReadBuffer(GL_COLOR_ATTACHMENT0);
		if (glGetError() != GL_NO_ERROR) {
			disable();
			return false;
		}
		glActiveTexture(TEXTURE_UNIT_SCENE_WATER);
		glBindTexture(GL_TEXTURE_2D, texture);
		return true;
	}

	private void disable() {
		log.warn("Water coverage unavailable. Disabling HD Extended reflections for this target.");
		destroy();
		failed = true;
	}

	void destroy() {
		failed = false;
		if (scene == 0)
			return;
		int previous = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
		glBindFramebuffer(GL_DRAW_FRAMEBUFFER, scene);
		glDrawBuffer(GL_COLOR_ATTACHMENT0);
		glFramebufferRenderbuffer(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT1, GL_RENDERBUFFER, 0);
		glBindFramebuffer(GL_DRAW_FRAMEBUFFER, previous == resolved && resolved != 0 ? scene : previous);
		glDeleteRenderbuffers(samplesBuffer);
		glDeleteFramebuffers(resolved);
		glDeleteTextures(texture);
		scene = samplesBuffer = resolved = texture = 0;
	}
}
