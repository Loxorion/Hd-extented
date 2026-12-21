package hdextended;

import lombok.extern.slf4j.Slf4j;
import static org.lwjgl.opengl.GL33C.*;

/** Previous, unprocessed scene color and depth for conservative two-frame reprojection. */
@Slf4j
final class TemporalHistory {
	// The host uses units 0 through 12. GL 3.3 guarantees 16 fragment units.
	static final int COLOR_UNIT = GL_TEXTURE0 + 13;
	static final int DEPTH_UNIT = GL_TEXTURE0 + 14;
	private int framebuffer, color, depth, width, height, sourceFormat;
	private int originX, originZ;
	private long savedAt;
	private boolean valid, unavailable;
	private final float[] projection = new float[16], inverse = new float[16], camera = new float[3];

	float[] projection() { return projection; }
	float[] inverse() { return inverse; }

	boolean ready(int[] size, int x, int z, float[] currentCamera) {
		if (!valid || width != size[0] || height != size[1] || originX != x || originZ != z ||
			System.nanoTime() - savedAt > 250_000_000L) return false;
		float distance = 0;
		for (int i=0;i<3;i++) {
			float delta = currentCamera[i] - camera[i];
			distance += delta * delta;
		}
		if (!Float.isFinite(distance) || distance > 384f*384f) return false;
		glActiveTexture(COLOR_UNIT);
		glBindTexture(GL_TEXTURE_2D,color);
		glActiveTexture(DEPTH_UNIT);
		glBindTexture(GL_TEXTURE_2D,depth);
		return true;
	}

	void capture(int source, int target, int format, int[] size, int x, int z, float[] vp, float[] inv, float[] position) {
		valid=false;
		if (unavailable) return;
		try {
			if (!ensure(format,size)) return;
			glBindFramebuffer(GL_READ_FRAMEBUFFER,source);
			glBindFramebuffer(GL_DRAW_FRAMEBUFFER,framebuffer);
			glBlitFramebuffer(0,0,width,height,0,0,width,height,GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT,GL_NEAREST);
			if (glGetError()!=GL_NO_ERROR) {
				fail();
				return;
			}
			System.arraycopy(vp,0,projection,0,16);
			System.arraycopy(inv,0,inverse,0,16);
			System.arraycopy(position,0,camera,0,3);
			originX=x;
			originZ=z;
			savedAt=System.nanoTime();
			valid=true;
		} finally {
			glBindFramebuffer(GL_FRAMEBUFFER,target);
		}
	}

	private boolean ensure(int format,int[] size) {
		if(framebuffer!=0 && sourceFormat==format && width==size[0] && height==size[1]) return true;
		destroy();
		width=size[0]; height=size[1]; sourceFormat=format;
		color=texture(COLOR_UNIT,format,GL_RGBA,GL_UNSIGNED_BYTE,GL_LINEAR);
		depth=texture(DEPTH_UNIT,GL_DEPTH_COMPONENT32F,GL_DEPTH_COMPONENT,GL_FLOAT,GL_NEAREST);
		framebuffer=glGenFramebuffers();
		glBindFramebuffer(GL_DRAW_FRAMEBUFFER,framebuffer);
		glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,color,0);
		glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER,GL_DEPTH_ATTACHMENT,GL_TEXTURE_2D,depth,0);
		if(glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE || glGetError()!=GL_NO_ERROR) {
			fail();
			return false;
		}
		return true;
	}

	private int texture(int unit,int format,int channels,int type,int filter) {
		int id=glGenTextures();
		glActiveTexture(unit);
		glBindTexture(GL_TEXTURE_2D,id);
		glTexImage2D(GL_TEXTURE_2D,0,format,width,height,0,channels,type,0L);
		glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,filter);
		glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,filter);
		glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
		glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
		return id;
	}

	private void fail() {
		log.warn("HD Extended temporal history unavailable. Continuing with spatial rendering.");
		destroy();
		unavailable=true;
	}
	void invalidate() { valid=false; }
	void destroy() {
		if(framebuffer!=0) glDeleteFramebuffers(framebuffer);
		if(color!=0) glDeleteTextures(color);
		if(depth!=0) glDeleteTextures(depth);
		framebuffer=color=depth=0;
		valid=false;
		unavailable=false;
	}
}
