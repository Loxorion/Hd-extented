package hdextended;

import com.sun.jna.Native;
import com.sun.jna.platform.win32.GDI32;
import com.sun.jna.platform.win32.WinDef.HDC;
import com.sun.jna.win32.StdCallLibrary;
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
	private static final float[] PROJECTION = Mat4.perspectiveInfiniteReverseZ(1.5f, 1, 50);
	private static final float[] INVERSE = Mat4.inverse(PROJECTION);
	private static final class Settings implements HdExtendedConfig {
		int sharp, ao, clarity, bloom, gi, ssr, water, waves, foam;
		FrameGeneration generation = FrameGeneration.OFF;
		public FrameGeneration frameGeneration() { return generation; }
		boolean trace;
		public boolean traceBed() { return trace; }
		Reconstruction method = Reconstruction.STANDARD;
		public Reconstruction reconstruction() { return method; }
		public int naturalWater() { return water; }
		public int waves() { return waves; }
		public int foam() { return foam; }
		public int indirectLight() { return gi; }
		public int waterReflections() { return ssr; }
		Preview preview = Preview.NORMAL;
		public Preview preview() { return preview; }
		public int clarity() { return clarity; }
		public int bloom() { return bloom; }
		public int extendedSharpness() { return sharp; }
		public int extendedContactOcclusion() { return ao; }
	}

	private interface SwapChain extends StdCallLibrary {
		boolean SwapBuffers(HDC dc);
	}

	private final HDC dc;
	private final SwapChain chain = Native.load("gdi32", SwapChain.class);

	private PresentationGpuCheck(HDC dc) {
		this.dc = dc;
	}

	public static void main(String[] args) throws Exception {
		User32 user = User32.INSTANCE;
		OpenGL32 wgl = OpenGL32.INSTANCE;
		var window = user.CreateWindowEx(0, "STATIC", "HD Extended GPU check", 0x80000000, 0, 0, W, H, null, null, null, null);
		assertNotNull(window);
		var dc = user.GetDC(window);
		try {
			var format = new PIXELFORMATDESCRIPTOR.ByReference();
			format.nSize = (short) format.size();
			format.nVersion = 1;
			format.dwFlags = 0x25; // PFD_DOUBLEBUFFER | PFD_DRAW_TO_WINDOW | PFD_SUPPORT_OPENGL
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
				new PresentationGpuCheck(dc).check(image);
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
		return pass.draw(scene, GL_RGBA8, SIZE, VIEWPORT, output, vao, GL_LINEAR, depth, INVERSE, PROJECTION, new float[3], null);
	}

	private void checkReconstruction(ByteBuffer input) throws Exception {
		settings.method = HdExtendedConfig.Reconstruction.NEURAL;
		measure("neural", input, false);
		settings.method = HdExtendedConfig.Reconstruction.OPTI_FSR;
		measure("opti-rcas", input, false);
		settings.method = HdExtendedConfig.Reconstruction.LANCZOS;
		assertFalse(draw(false)); // 1:1 bypass
		int[] larger = { 0, 0, W + 80, H + 40 };
		assertTrue(pass.draw(scene, GL_RGBA8, SIZE, larger, output, vao, GL_LINEAR, false, INVERSE, PROJECTION, new float[3], null));
		ByteBuffer scaled = BufferUtils.createByteBuffer(W * H * 4);
		glReadPixels(0, 0, W, H, GL_RGBA, GL_UNSIGNED_BYTE, scaled);
		settings.method = HdExtendedConfig.Reconstruction.STANDARD;
		// Resolve before resizing to compare with the standard linear filter.
		int original = target(0, false);
		glBindFramebuffer(GL_READ_FRAMEBUFFER, scene);
		glBlitFramebuffer(0, 0, W, H, 0, 0, W, H, GL_COLOR_BUFFER_BIT, GL_NEAREST);
		glBindFramebuffer(GL_READ_FRAMEBUFFER, original);
		glBindFramebuffer(GL_DRAW_FRAMEBUFFER, output);
		glBlitFramebuffer(0, 0, W, H, 0, 0, larger[2], larger[3], GL_COLOR_BUFFER_BIT, GL_LINEAR);
		glBindFramebuffer(GL_READ_FRAMEBUFFER, output);
		ByteBuffer linear = BufferUtils.createByteBuffer(W * H * 4);
		glReadPixels(0, 0, W, H, GL_RGBA, GL_UNSIGNED_BYTE, linear);
		if (requireEffect)
			assertNotEquals(scaled, linear);
		settings.method = HdExtendedConfig.Reconstruction.OPTI_FSR;
		assertTrue(pass.draw(scene, GL_RGBA8, SIZE, larger, output, vao, GL_LINEAR, false, INVERSE, PROJECTION, new float[3], null));
		ByteBuffer easu = BufferUtils.createByteBuffer(W * H * 4);
		glReadPixels(0, 0, W, H, GL_RGBA, GL_UNSIGNED_BYTE, easu);
		if (requireEffect) {
			assertNotEquals(scaled, easu);
			assertNotEquals(linear, easu);
		}
		settings.method = HdExtendedConfig.Reconstruction.STANDARD;
		glDeleteFramebuffers(original);
		assertEquals(GL_NO_ERROR, glGetError());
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
			checkReconstruction(input);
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
			assertTrue(pass.draw(scene, GL_RGBA8, SIZE, VIEWPORT, output, vao, GL_NEAREST, false, INVERSE, PROJECTION, new float[3], null));
			ByteBuffer nearest = BufferUtils.createByteBuffer(W * H * 4);
			glReadPixels(0, 0, W, H, GL_RGBA, GL_UNSIGNED_BYTE, nearest);
			assertEquals(full, nearest);
			checkLighting();
			checkWater();
			checkMaterial();
			checkFrames();
			checkCombinedFrames();
		} finally {
			pass.destroyTarget();
			pass.destroyShader();
		}
	}

	private void checkLighting() throws Exception {
		settings.sharp = settings.clarity = settings.bloom = 0;
		settings.gi = 100;
		assertFalse(draw(false));
		glBindFramebuffer(GL_FRAMEBUFFER, scene);
		glClearColor(0.25f, 0.25f, 0.25f, 1);
		glClear(GL_COLOR_BUFFER_BIT);
		glEnable(GL_SCISSOR_TEST);
		glScissor(W / 2, 0, W / 2, H);
		glClearColor(1, 0, 0, 1);
		glClear(GL_COLOR_BUFFER_BIT);
		glDisable(GL_SCISSOR_TEST);
		ByteBuffer reference = original();
		ByteBuffer bounced = measure("indirect", reference, true);
		int k = (H / 2 * W + W / 2 - 3) * 4;
		assertTrue((bounced.get(k) & 255) > (reference.get(k) & 255) + 8);
		assertEquals(reference.get(k + 1), bounced.get(k + 1));
		assertEquals(rgb(reference, 0), rgb(bounced, 0));
		settings.preview = HdExtendedConfig.Preview.INDIRECT;
		ByteBuffer light = measure("light-mask", reference, true);
		assertTrue((light.get(k) & 255) > 0);
		assertEquals(0, rgb(light, 0));
		settings.preview = HdExtendedConfig.Preview.NORMAL;
		settings.gi = 0;
	}

	private ByteBuffer original() {
		glBindFramebuffer(GL_READ_FRAMEBUFFER, scene);
		glBindFramebuffer(GL_DRAW_FRAMEBUFFER, output);
		glBlitFramebuffer(0, 0, W, H, 0, 0, W, H, GL_COLOR_BUFFER_BIT, GL_NEAREST);
		glBindFramebuffer(GL_READ_FRAMEBUFFER, output);
		ByteBuffer data = BufferUtils.createByteBuffer(W * H * 4);
		glReadPixels(0, 0, W, H, GL_RGBA, GL_UNSIGNED_BYTE, data);
		return data;
	}

	// Perspective fixture: blue water at Y=160, a red wall at Z=850.
	// A strip at the left has identical depth but is deliberately dry.
	private void checkWater() throws Exception {
		settings.ssr = 100;
		glBindFramebuffer(GL_FRAMEBUFFER, scene);
		int samples = glGetInteger(GL_SAMPLES);
		pass.prepareScene(scene, SIZE, samples, true, 0, 0, 0, new float[]{ 0, -1, 0 });
		assertEquals(GL_COLOR_ATTACHMENT1, glGetInteger(GL_DRAW_BUFFER1));
		glClearBufferfv(GL_COLOR, 0, new float[]{ 0.9f, 0.1f, 0.1f, 1 });
		glClearDepth(0.5 + 50.0 / 850);
		glClear(GL_DEPTH_BUFFER_BIT);
		glEnable(GL_SCISSOR_TEST);
		for (int y = 0; y < H / 2; ++y) {
			double z = 160.0 * H / (H * 0.5 - y - 0.5);
			if (z >= 850)
				break;
			glScissor(0, y, W, 1);
			glClearDepth(0.5 + 50.0 / z);
			glClear(GL_DEPTH_BUFFER_BIT);
			glClearBufferfv(GL_COLOR, 0, new float[]{ 0.1f, 0.25f, 0.5f, 1 });
			glScissor(W / 4, y, W - W / 4, 1);
			glClearBufferfv(GL_COLOR, 1, new float[]{ 1, 0, 0, 1 });
		}
		glDisable(GL_SCISSOR_TEST);
		ByteBuffer reference = original();
		ByteBuffer reflected = measure("ssr", reference, true);
		int wet = (96 * W + W / 2) * 4;
		int dry = (96 * W + W / 8) * 4;
		assertTrue((reflected.get(wet) & 255) > (reference.get(wet) & 255) + 20);
		assertEquals(rgb(reference, dry), rgb(reflected, dry));
		assertEquals(rgb(reference, wet + 200 * W * 4), rgb(reflected, wet + 200 * W * 4));
		settings.preview = HdExtendedConfig.Preview.REFLECTIONS;
		ByteBuffer hits = measure("ssr-mask", reference, true);
		assertTrue((hits.get(wet) & 255) > 0);
		assertEquals(0, rgb(hits, dry));
		settings.preview = HdExtendedConfig.Preview.NORMAL;
		settings.gi = 35;
		settings.ao = 40;
		measure("lighting", reference, true);
		glBindFramebuffer(GL_FRAMEBUFFER, scene);
		assertEquals(GL_COLOR_ATTACHMENT0, glGetInteger(GL_READ_BUFFER));
		settings.ssr = settings.gi = settings.ao = 0;
		pass.prepareScene(scene, SIZE, samples, true, 0, 0, 0, new float[]{ 0, -1, 0 });
		assertEquals(GL_NONE, glGetInteger(GL_DRAW_BUFFER1));
		assertFalse(draw(true));
		assertEquals(GL_NO_ERROR, glGetError());
	}

	// Sloped shore with two known bottom depths and a row of posts.
	private void drawPool(float time) {
		glBindFramebuffer(GL_FRAMEBUFFER, scene);
		pass.prepareScene(scene, SIZE, glGetInteger(GL_SAMPLES), true, 3200 * 128, 3200 * 128, time,
			new float[]{ 0.6f, -0.6f, 0.53f });
		glClearDepth(0.5 + 50.0 / 1024);
		glClear(GL_DEPTH_BUFFER_BIT);
		glClearBufferfv(GL_COLOR, 0, new float[]{ 0.43f, 0.53f, 0.50f, 1 });
		glEnable(GL_SCISSOR_TEST);
		for (int x = 0; x < W; x += 48) {
			glScissor(x, 0, 13, H);
			glClearBufferfv(GL_COLOR, 0, new float[]{ 0.21f, 0.24f, 0.20f, 1 });
		}
		for (int y = 0; y < H / 2 - 80; ++y) {
			double z = 160.0 * H / (H * 0.5 - y - 0.5);
			for (int side = 0; side < 2; ++side) {
				glScissor(side * W / 2, y, W / 2, 1);
				double dz = side == 0 ? 8.0 : 140.0 - 0.38 * y;
				glClearDepth(0.5 + 50.0 / (z * (160.0 + dz) / 160.0));
				glClear(GL_DEPTH_BUFFER_BIT);
			}
		}
		glDisable(GL_SCISSOR_TEST);
		var commands = new rs117.hd.utils.CommandBuffer("Water bed");
		commands.CaptureScene(() -> pass.captureBeforeWater(scene, GL_RGBA8, SIZE));
		commands.execute(new rs117.hd.utils.RenderState());
		assertEquals(scene, glGetInteger(GL_READ_FRAMEBUFFER_BINDING));
		assertEquals(scene, glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING));
		glEnable(GL_SCISSOR_TEST);
		for (int y = 0; y < H / 2 - 80; ++y) {
			glScissor(48, y, W - 96, 1);
			double z = 160.0 * H / (H * 0.5 - y - 0.5);
			glClearDepth(0.5 + 50.0 / z);
			glClear(GL_DEPTH_BUFFER_BIT);
			glClearBufferfv(GL_COLOR, 0, new float[]{ 0.28f, 0.57f, 0.69f, 1 });
			glClearBufferfv(GL_COLOR, 1, new float[]{ 1, 0, 0, 1 });
		}
		glDisable(GL_SCISSOR_TEST);
	}

	private void checkMaterial() throws Exception {
		settings.water = 100;
		settings.waves = 55;
		drawPool(0);
		ByteBuffer base = original();
		ByteBuffer still = measure("water-no-ssr", base, true);
		int shallow = 0, deep = 0;
		for (int x = 96; x < W / 2 - 96; ++x) {
			int k = (W * 90 + x) * 4;
			shallow += still.get(k) & 255;
			deep += still.get(k + W * 2) & 255;
		}
		assertTrue("red absorption with depth", shallow > deep + 8 * (W / 2 - 192));
		settings.foam = 100;
		ByteBuffer foam = measure("water-foam", still, true);
		assertEquals(rgb(still, 0), rgb(foam, 0));
		drawPool(1.2f);
		ByteBuffer moved = measure("water-moving", foam, true);
		assertNotEquals(foam, moved);
		for (int i = 0; i < W * H; i++) {
			if (i / W >= H / 2 - 80 || i % W < 48 || i % W >= W - 48)
				assertEquals(rgb(base, i * 4), rgb(moved, i * 4));
		}
		settings.trace = true;
		ByteBuffer traced = measure("water-traced", moved, true);
		assertNotEquals(traced, moved);
		settings.preview = HdExtendedConfig.Preview.WATER_ONLY;
		ByteBuffer isolated = measure("water-only", base, true);
		assertEquals(0, rgb(isolated, 0));
		assertEquals(rgb(traced, W * 4), rgb(moved, W * 4));
		assertTrue(rgb(isolated, (W * 80 + 230) * 4) != 0);
		settings.preview = HdExtendedConfig.Preview.NORMAL;
		settings.ssr = 100;
		measure("water-reflected", base, true);
		settings.ssr = settings.water = 0;
		assertFalse(draw(true));
	}

	private int stripePosition() {
		ByteBuffer scan = BufferUtils.createByteBuffer(W * 4);
		glReadPixels(0, H / 2, W, 1, GL_RGBA, GL_UNSIGNED_BYTE, scan);
		for (int i = 0; i < W; ++i)
			if ((scan.get(4 * i) & 255) > 128)
				return i;
		return -1;
	}

	private void motionScene(int shift, float time, int origin, Integer... positions) {
		glBindFramebuffer(GL_FRAMEBUFFER, scene);
		pass.prepareScene(scene, SIZE, glGetInteger(GL_SAMPLES), true, origin, 0, time, new float[]{ 0, -1, 0 });
		glClearDepth(0.65);
		glClear(GL_DEPTH_BUFFER_BIT);
		glClearBufferfv(GL_COLOR, 0, new float[]{ 0, 0, 0, 1 });
		glEnable(GL_SCISSOR_TEST);
		glScissor(160 + shift, 0, 64, H);
		glClearBufferfv(GL_COLOR, 0, new float[]{ 1, 1, 1, 1 });
		glDisable(GL_SCISSOR_TEST);
		float[] matrix = { 1,0,0,0, 0,1,0,0, 0,0,1,0, 2f * shift / W,0,0,1 };
		glBindFramebuffer(GL_FRAMEBUFFER, 0);
		assertTrue(glGetBoolean(GL_DOUBLEBUFFER));
		glReadBuffer(GL_BACK);
		glDrawBuffer(GL_BACK);
		var measured = new java.util.ArrayList<Integer>();
		assertTrue(pass.draw(scene, GL_RGBA8, SIZE, VIEWPORT, 0, vao, GL_LINEAR, true,
			Mat4.inverse(matrix), matrix, new float[3], () -> {
				measured.add(stripePosition());
				// Simulate a UI pass overwriting the output. History must remain pristine.
				glClearBufferfv(GL_COLOR, 0, new float[]{ 1, 0, 0, 1 });
				glUseProgram(0);
				glBindVertexArray(0);
				glViewport(0, 0, 25, 25);
				assertTrue(chain.SwapBuffers(dc));
			}));
		System.out.println("Local " + settings.generation + " intermediates " + measured + ", real " + stripePosition());
		assertEquals(java.util.Arrays.asList(positions), measured);
		assertEquals(160 + shift, stripePosition());
		assertTrue(chain.SwapBuffers(dc));
		assertEquals(GL_NO_ERROR, glGetError());
	}

	private void checkFrames() {
		settings.generation = HdExtendedConfig.FrameGeneration.X4;
		settings.method = HdExtendedConfig.Reconstruction.OPTI_FSR;
		assertTrue(pass.wantsIntermediateFrames());
		motionScene(0, 0, 0);
		motionScene(24, 0.016f, 0, 166, 172, 178);
		motionScene(48, 0.032f, 0, 190, 196, 202);
		motionScene(72, 0.3f, 0); // stale history
		motionScene(96, 0.31f, 128); // region change
		settings.generation = HdExtendedConfig.FrameGeneration.X2;
		motionScene(0, 0.32f, 128);
		motionScene(24, 0.33f, 128, 172);
		assertTrue(draw(true)); // no presentation callback
		motionScene(48, 0.34f, 128);
		settings.preview = HdExtendedConfig.Preview.SPLIT;
		assertFalse(pass.wantsIntermediateFrames());
		settings.preview = HdExtendedConfig.Preview.NORMAL;
		settings.generation = HdExtendedConfig.FrameGeneration.OFF;
		settings.method = HdExtendedConfig.Reconstruction.STANDARD;
		assertFalse(pass.wantsIntermediateFrames());
		assertFalse(draw(true));
	}

	private void checkCombinedFrames() {
		settings.generation = HdExtendedConfig.FrameGeneration.X4;
		settings.method = HdExtendedConfig.Reconstruction.OPTI_FSR;
		settings.ssr = 70;
		settings.water = 90;
		settings.bloom = 20;
		settings.ao = 40;
		settings.gi = 35;
		int[] viewport = { 0, 0, W + 80, H + 40 };
		int[] count = { 0 };
		for (int frame = 0; frame < 3; ++frame) {
			drawPool(3f + frame * 0.016f);
			assertTrue(pass.draw(scene, GL_RGBA8, SIZE, viewport, output, vao, GL_LINEAR, true,
				INVERSE, PROJECTION, new float[3], () -> count[0]++));
			ByteBuffer result = BufferUtils.createByteBuffer(W * H * 4);
			glReadPixels(0, 0, W, H, GL_RGBA, GL_UNSIGNED_BYTE, result);
			if (frame == 2) {
				// The last real frame must equal the native single-presentation output.
				assertTrue(pass.draw(scene, GL_RGBA8, SIZE, viewport, output, vao, GL_LINEAR, true,
					INVERSE, PROJECTION, new float[3], null));
				ByteBuffer reference = BufferUtils.createByteBuffer(W * H * 4);
				glReadPixels(0, 0, W, H, GL_RGBA, GL_UNSIGNED_BYTE, reference);
				assertEquals(reference, result);
			}
		}
		assertEquals(6, count[0]);
		assertEquals(GL_NO_ERROR, glGetError());
		System.out.println("MFG 4x + EASU + water: 3 real, 6 intermediate, final frame matches");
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
