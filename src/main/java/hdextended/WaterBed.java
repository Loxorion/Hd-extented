package hdextended;

import lombok.extern.slf4j.Slf4j;

import static org.lwjgl.opengl.GL33C.*;
import static rs117.hd.HdPlugin.TEXTURE_UNIT_BED_COLOR;
import static rs117.hd.HdPlugin.TEXTURE_UNIT_BED_DEPTH;

/** Single-sample opaque color/depth, captured before the first water draw. */
@Slf4j
final class WaterBed {
	private int target, color, depth;
	private boolean enabled, captured, failed;

	void begin(boolean needed) {
		captured = false;
		enabled = needed;
		if (!needed)
			destroy();
	}

	private static int texture(int unit, int format, int[] size, boolean isDepth) {
		int id = glGenTextures();
		glActiveTexture(unit);
		glBindTexture(GL_TEXTURE_2D, id);
		int filter = isDepth ? GL_NEAREST : GL_LINEAR;
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
		glTexImage2D(GL_TEXTURE_2D, 0, format, size[0], size[1], 0,
			isDepth ? GL_DEPTH_COMPONENT : GL_RGBA, isDepth ? GL_FLOAT : GL_UNSIGNED_BYTE, 0L);
		return id;
	}

	void capture(int scene, int format, int[] size) {
		if (!enabled || captured || failed)
			return;
		int read = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
		int draw = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
		try {
			if (target == 0) {
				int unit = glGetInteger(GL_ACTIVE_TEXTURE);
				color = texture(TEXTURE_UNIT_BED_COLOR, format, size, false);
				depth = texture(TEXTURE_UNIT_BED_DEPTH, GL_DEPTH_COMPONENT32F, size, true);
				glActiveTexture(unit);
				target = glGenFramebuffers();
				glBindFramebuffer(GL_DRAW_FRAMEBUFFER, target);
				glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, color, 0);
				glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, depth, 0);
				if (glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
					disable();
					return;
				}
			}
			glBindFramebuffer(GL_READ_FRAMEBUFFER, scene);
			glBindFramebuffer(GL_DRAW_FRAMEBUFFER, target);
			glBlitFramebuffer(0, 0, size[0], size[1], 0, 0, size[0], size[1],
				GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT, GL_NEAREST);
			if (glGetError() == GL_NO_ERROR)
				captured = true;
			else
				disable();
		} finally {
			glBindFramebuffer(GL_READ_FRAMEBUFFER, read);
			glBindFramebuffer(GL_DRAW_FRAMEBUFFER, draw);
		}
	}

	boolean bind() {
		if (!captured)
			return false;
		glActiveTexture(TEXTURE_UNIT_BED_COLOR);
		glBindTexture(GL_TEXTURE_2D, color);
		glActiveTexture(TEXTURE_UNIT_BED_DEPTH);
		glBindTexture(GL_TEXTURE_2D, depth);
		return true;
	}

	private void disable() {
		log.warn("Water depth capture failed. Keeping surface shading without bed refraction.");
		destroy();
		failed = true;
	}

	void destroy() {
		if (target != 0)
			glDeleteFramebuffers(target);
		if (color != 0)
			glDeleteTextures(color);
		if (depth != 0)
			glDeleteTextures(depth);
		color = depth = target = 0;
		captured = failed = enabled = false;
	}
}
