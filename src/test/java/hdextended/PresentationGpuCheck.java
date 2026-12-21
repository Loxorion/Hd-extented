package hdextended;

import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.OpenGL32;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinGDI.PIXELFORMATDESCRIPTOR;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.ByteBuffer;
import javax.imageio.ImageIO;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import rs117.hd.utils.Mat4;

import static org.junit.Assert.*;
import static org.lwjgl.opengl.GL33C.*;

/** Standalone WGL check using an invisible window and the real presentation pass. */
public final class PresentationGpuCheck {
	private static final int W = 768, H = 512;
	private static final int[] SIZE = { W, H };
	private static final int[] VIEWPORT = { 0, 0, W, H };
	private static final float[] INVERSE = Mat4.inverse(Mat4.perspectiveInfiniteReverseZ(1.5f, 1, 50));
	private static final class Settings implements HdExtendedConfig {
		int sharp, ao, clarity, bloom;
		Preview preview = Preview.NORMAL;
		public Preview preview() { return preview; }
		public int clarity() { return clarity; }
		public int bloom() { return bloom; }
		public int extendedSharpness() { return sharp; }
		public int extendedContactOcclusion() { return ao; }
	}

	public static void main(String[] args) throws Exception {
		User32 user = User32.INSTANCE;
		OpenGL32 wgl = OpenGL32.INSTANCE;
		var window = user.CreateWindowEx(0, "STATIC", "HD Extended GPU check", 0, 0, 0, 1, 1, null, null, null, null);
		assertNotNull(window);
		var dc = user.GetDC(window);
		try {
			var format = new PIXELFORMATDESCRIPTOR.ByReference();
			format.nSize = (short) format.size();
			format.nVersion = 1;
			format.dwFlags = 0x24; // PFD_DRAW_TO_WINDOW | PFD_SUPPORT_OPENGL
			format.cColorBits = 32;
			int index = GDI32.INSTANCE.ChoosePixelFormat(dc, format);
			assertTrue(index > 0 && GDI32.INSTANCE.SetPixelFormat(dc, index, format));
			var context = wgl.wglCreateContext(dc);
			assertNotNull(context);
			try {
				assertTrue(wgl.wglMakeCurrent(dc, context));
				assertTrue(GL.createCapabilities().OpenGL33);
				System.out.println(glGetString(GL_RENDERER));
				BufferedImage image = args.length == 0 ? null : ImageIO.read(new File(args[0]));
				if (args.length > 0 && (image == null || image.getWidth() < W || image.getHeight() < H))
					throw new IllegalArgumentException("Provide a readable scene image of at least 768 x 512 pixels.");
				new PresentationGpuCheck().check(image);
			} finally {
				GL.setCapabilities(null);
				wgl.wglMakeCurrent(null, null);
				wgl.wglDeleteContext(context);
			}
		} finally {
			user.ReleaseDC(window, dc);
			user.DestroyWindow(window);
		}
	}

	private static int target(int samples, boolean depth) {
		int fbo = glGenFramebuffers();
		glBindFramebuffer(GL_FRAMEBUFFER, fbo);
		glBindRenderbuffer(GL_RENDERBUFFER, glGenRenderbuffers());
		glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, GL_RGBA8, W, H);
		glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, glGetInteger(GL_RENDERBUFFER_BINDING));
		if (depth) {
			glBindRenderbuffer(GL_RENDERBUFFER, glGenRenderbuffers());
			glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, GL_DEPTH_COMPONENT32F, W, H);
			glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, glGetInteger(GL_RENDERBUFFER_BINDING));
		}
		assertEquals(GL_FRAMEBUFFER_COMPLETE, glCheckFramebufferStatus(GL_FRAMEBUFFER));
		return fbo;
	}

	private final Settings settings = new Settings();
	private final ScenePresentation pass = new ScenePresentation(settings);
	private final int vao = glGenVertexArrays();
	private final int output = target(0, false);
	private final int scene = target(Math.min(8, glGetInteger(GL_MAX_SAMPLES)), true);

	private boolean draw(boolean depth) {
		return pass.draw(scene, GL_RGBA8, SIZE, VIEWPORT, output, vao, GL_LINEAR, depth, INVERSE, new float[3]);
	}

	private boolean requireEffect;

	private void check(BufferedImage image) throws Exception {
		// Arbitrary photos can be dark, uniform, or have no highlights.
		requireEffect = image == null;
		glBindVertexArray(vao);
		glBindBuffer(GL_ARRAY_BUFFER, glGenBuffers());
		glBufferData(GL_ARRAY_BUFFER, new float[] { -1,-1,0,0, 3,-1,2,0, -1,3,0,2 }, GL_STATIC_DRAW);
		for (int i = 0; i < 2; i++) {
			glVertexAttribPointer(i, 2, GL_FLOAT, false, 16, i * 8L);
			glEnableVertexAttribArray(i);
		}
		glViewport(0, 0, W, H);
		glClearDepth(0.5 + 50.0 / 1024);
		glClear(GL_DEPTH_BUFFER_BIT);
		glEnable(GL_SCISSOR_TEST);
		glScissor(W / 2, 0, W / 2, H);
		glClearDepth(0.5 + 50.0 / 990);
		glClear(GL_DEPTH_BUFFER_BIT);
		glDisable(GL_SCISSOR_TEST);
		ByteBuffer input = BufferUtils.createByteBuffer(W * H * 4);
		for (int y = H - 1; y >= 0; y--) {
			for (int x = 0; x < W; x++) {
				int value = 40 + (x / 8 % 5) * 24 + (y / 7 % 4) * 30 + x % 9;
				int rgb = image == null ? value * 0x10101 :
					image.getRGB((image.getWidth() - W) / 2 + x, (image.getHeight() - H) / 2 + y);
				input.put((byte) (rgb >> 16)).put((byte) (rgb >> 8)).put((byte) rgb).put((byte) 255);
			}
		}
		GL11.glRasterPos2f(-1, -1);
		GL11.glDrawPixels(W, H, GL_RGBA, GL_UNSIGNED_BYTE, input.flip());
		assertEquals(GL_NO_ERROR, glGetError());
		pass.initialize();
		try {
			assertFalse(draw(true));
			settings.sharp = 20;
			measure("sharp20", input, false);
			settings.sharp = 100;
			measure("sharp100", input, true);
			settings.sharp = 0;
			settings.ao = 100;
			assertFalse(draw(false));
			ByteBuffer ao = measure("ao100", input, true);
			assertEquals(input.get(0), ao.get(0));
			settings.preview = HdExtendedConfig.Preview.OCCLUSION;
			assertFalse(draw(false));
			ByteBuffer mask = measure("mask", input, true);
			assertEquals(255, mask.get(0) & 255);
			assertTrue((mask.get((W / 2 - 2) * 4) & 255) < 220);

			settings.preview = HdExtendedConfig.Preview.NORMAL;
			settings.ao = 0;
			settings.clarity = 100;
			measure("clarity", input, false);
			settings.clarity = 0;
			settings.bloom = 100;
			measure("bloom", input, false);

			settings.sharp = 20;
			settings.clarity = 55;
			settings.bloom = 25;
			ByteBuffer full = measure("extended", input, false);
			// Repeat the same area at 1:1, so both versions can be inspected side by side.
			BufferedImage pair = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
			for (int y = 0; y < H; y++) {
				for (int x = W / 2; x < W; x++) {
					int k = ((H - 1 - y) * W + x) * 4;
					pair.setRGB(x - W / 2, y, rgb(input, k));
					pair.setRGB(x, y, rgb(full, k));
				}
			}
			ImageIO.write(pair, "png", new File("before-after.png"));
			settings.preview = HdExtendedConfig.Preview.SPLIT;
			ByteBuffer comparison = measure("comparison", input, false);
			settings.preview = HdExtendedConfig.Preview.DIFFERENCE;
			ByteBuffer difference = measure("difference", input, false);
			for (int i = 0; i < W * H; i++) {
				int x = i % W;
				for (int c = 0; c < 3; c++) {
					int k = i * 4 + c;
					if (x < W / 2 - 1)
						assertEquals(input.get(k), comparison.get(k));
					if (x > W / 2)
						assertEquals(full.get(k), comparison.get(k));
					int change = Math.abs((full.get(k) & 255) - (input.get(k) & 255));
					assertEquals(Math.min(255, change * 5), difference.get(k) & 255, 3);
				}
			}
			settings.preview = HdExtendedConfig.Preview.NORMAL;
			settings.ao = 40;
			measure("combined", input, true);
			settings.ao = 0;
			settings.sharp = settings.clarity = settings.bloom = 0;
			assertFalse(draw(true));
			settings.sharp = 20;
			settings.clarity = 55;
			settings.bloom = 25;
			assertTrue(pass.draw(scene, GL_RGBA8, SIZE, VIEWPORT, output, vao, GL_NEAREST, false, INVERSE, new float[3]));
			ByteBuffer nearest = BufferUtils.createByteBuffer(W * H * 4);
			glReadPixels(0, 0, W, H, GL_RGBA, GL_UNSIGNED_BYTE, nearest);
			assertEquals(full, nearest);
		} finally {
			pass.destroyTarget();
			pass.destroyShader();
		}
	}

	private static int rgb(ByteBuffer buffer, int k) {
		return ((buffer.get(k) & 255) << 16) | ((buffer.get(k + 1) & 255) << 8) | (buffer.get(k + 2) & 255);
	}

	private ByteBuffer measure(String label, ByteBuffer input, boolean depth) throws Exception {
		assertTrue(draw(depth));
		ByteBuffer result = BufferUtils.createByteBuffer(W * H * 4);
		glReadPixels(0, 0, W, H, GL_RGBA, GL_UNSIGNED_BYTE, result);
		assertEquals(GL_NO_ERROR, glGetError());
		int total = 0, changed = 0, peak = 0;
		BufferedImage preview = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
		for (int i = 0; i < W * H; i++) {
			int delta = 0;
			for (int c = 0; c < 3; c++) {
				int k = i * 4 + c;
				int channel = result.get(k) & 255;
				delta = Math.max(delta, Math.abs(channel - (input.get(k) & 255)));
			}
			preview.setRGB(i % W, H - 1 - i / W, rgb(result, i * 4));
			total += delta;
			if (delta >= 3) changed++;
			peak = Math.max(peak, delta);
		}
		ImageIO.write(preview, "png", new File(label + ".png"));
		System.out.printf("%s: mean max-channel delta %.2f, >=3/255 %.2f%%, peak %d%n",
			label, (double) total / (W * H), 100.0 * changed / (W * H), peak);
		if (requireEffect)
			assertTrue(label, peak > 0);
		return result;
	}
}
