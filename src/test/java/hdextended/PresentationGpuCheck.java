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
	private static final float[] PROJECTION = Mat4.perspectiveInfiniteReverseZ(1.5f, 1, 50);
	private static final float[] INVERSE = Mat4.inverse(PROJECTION);
	private static final class Settings implements HdExtendedConfig {
		int sharp, ao, clarity, bloom, gi, ssr, water, waves, foam;
		int mist, start = 28, clouds, wetness, cinematic, rays, relief, trees, grass, plants;
		public int sunRays() { return rays; }
		public int materialDetail() { return relief; }
		public int trees3d() { return trees; }
		public int grass3d() { return grass; }
		public int plants3d() { return plants; }
		public int volumetricClouds() { return clouds; }
		public int wetSurfaces() { return wetness; }
		public int cinematicLighting() { return cinematic; }
		public int softMist() { return mist; }
		public int mistStart() { return start; }
		boolean trace;
		public boolean traceBed() { return trace; }
		RenderScale scale = RenderScale.INHERIT;
		public RenderScale renderScale() { return scale; }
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
				rs117.hd.HdPlugin.GL_CAPS = GL.createCapabilities();
				assertTrue(rs117.hd.HdPlugin.GL_CAPS.OpenGL33);
				System.out.println(glGetString(GL_RENDERER));
				BufferedImage image = args.length == 0 ? null : ImageIO.read(new File(args[0]));
				if (args.length > 0 && (image == null || image.getWidth() < W || image.getHeight() < H))
					throw new IllegalArgumentException("Provide a readable scene image of at least 768 x 512 pixels.");
				new PresentationGpuCheck().check(image);
			} finally {
				rs117.hd.HdPlugin.GL_CAPS = null;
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
		return target(samples, depth, W, H);
	}

	private static int target(int samples, boolean depth, int width, int height) {
		int fbo = glGenFramebuffers();
		glBindFramebuffer(GL_FRAMEBUFFER, fbo);
		glBindRenderbuffer(GL_RENDERBUFFER, glGenRenderbuffers());
		glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, GL_RGBA8, width, height);
		glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, glGetInteger(GL_RENDERBUFFER_BINDING));
		if (depth) {
			glBindRenderbuffer(GL_RENDERBUFFER, glGenRenderbuffers());
			glRenderbufferStorageMultisample(GL_RENDERBUFFER, samples, GL_DEPTH_COMPONENT32F, width, height);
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
		return pass.draw(scene, GL_RGBA8, SIZE, VIEWPORT, output, vao, GL_LINEAR, depth, INVERSE, PROJECTION, new float[3]);
	}

	private void checkReconstruction(ByteBuffer input) throws Exception {
		settings.method = HdExtendedConfig.Reconstruction.NEURAL;
		measure("neural", input, false);
		settings.method = HdExtendedConfig.Reconstruction.OPTI_FSR;
		measure("opti-rcas", input, false);
		settings.method = HdExtendedConfig.Reconstruction.LANCZOS;
		assertFalse(draw(false)); // 1:1 bypass
		int[] larger = { 0, 0, W + 80, H + 40 };
		assertTrue(pass.draw(scene, GL_RGBA8, SIZE, larger, output, vao, GL_LINEAR, false, INVERSE, PROJECTION, new float[3]));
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
		assertTrue(pass.draw(scene, GL_RGBA8, SIZE, larger, output, vao, GL_LINEAR, false, INVERSE, PROJECTION, new float[3]));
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

	private void checkScale(HdExtendedConfig.RenderScale mode, int sw, int sh, int w, int h) {
		settings.scale = mode;
		float scale = pass.renderScale(1, h);
		assertEquals(sw, Math.round(w * scale));
		assertEquals(sh, Math.round(h * scale));
		pass.destroyTarget();
		int out = target(0, false, w, h);
		int outBuffer = glGetInteger(GL_RENDERBUFFER_BINDING);
		int source = target(0, false, sw, sh);
		int sourceBuffer = glGetInteger(GL_RENDERBUFFER_BINDING);
		try {
			glClearColor(.8f, .1f, .1f, 1f);
			glClear(GL_COLOR_BUFFER_BIT);
			glEnable(GL_SCISSOR_TEST);
			glScissor(sw / 2, 0, sw / 2, sh);
			glClearColor(.1f, .8f, .1f, 1f);
			glClear(GL_COLOR_BUFFER_BIT);
			glDisable(GL_SCISSOR_TEST);
			settings.method = HdExtendedConfig.Reconstruction.OPTI_FSR;
			assertTrue(pass.draw(source, GL_RGBA8, new int[]{sw, sh}, new int[]{0, 0, w, h},
				out, vao, GL_LINEAR, false, INVERSE, PROJECTION, new float[3]));
			glBindFramebuffer(GL_READ_FRAMEBUFFER, out);
			ByteBuffer pixel = BufferUtils.createByteBuffer(4);
			glReadPixels(1, 1, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
			assertTrue((pixel.get(0) & 255) > 150 && (pixel.get(1) & 255) < 60);
			glReadPixels(w - 2, h - 2, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
			assertTrue((pixel.get(1) & 255) > 150 && (pixel.get(0) & 255) < 60);
			assertEquals(GL_NO_ERROR, glGetError());
			System.out.printf("GPU render scale %dx%d -> %dx%d OK%n", sw, sh, w, h);
		} finally {
			pass.destroyTarget();
			settings.method = HdExtendedConfig.Reconstruction.STANDARD;
			settings.scale = HdExtendedConfig.RenderScale.INHERIT;
			glDeleteFramebuffers(source);
			glDeleteFramebuffers(out);
			glDeleteRenderbuffers(sourceBuffer);
			glDeleteRenderbuffers(outBuffer);
			glViewport(0, 0, W, H);
		}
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
			checkScale(HdExtendedConfig.RenderScale.HD, 1280, 720, 1920, 1080);
			checkScale(HdExtendedConfig.RenderScale.QHD, 1920, 1080, 2560, 1440);
			checkScale(HdExtendedConfig.RenderScale.UHD, 2560, 1440, 3840, 2160);
			settings.sharp = 20;
			measure("sharp20", input, false);
			settings.sharp = 100;
			measure("sharp100", input, true);
			settings.sharp = 0;
			settings.ao = 100;
			assertFalse(draw(false));
			ByteBuffer ao = measure("ao100", input, true);
			assertEquals(input.get(0), ao.get(0));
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
			for (int i = 0; i < W * H; i++) {
				int x = i % W;
				for (int c = 0; c < 3; c++) {
					int k = i * 4 + c;
					if (x < W / 2 - 1)
						assertEquals(input.get(k), comparison.get(k));
					if (x > W / 2)
						assertEquals(full.get(k), comparison.get(k));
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
			assertTrue(pass.draw(scene, GL_RGBA8, SIZE, VIEWPORT, output, vao, GL_NEAREST, false, INVERSE, PROJECTION, new float[3]));
			ByteBuffer nearest = BufferUtils.createByteBuffer(W * H * 4);
			glReadPixels(0, 0, W, H, GL_RGBA, GL_UNSIGNED_BYTE, nearest);
			assertEquals(full, nearest);
			checkLighting();
			checkWater();
			checkMaterial();
			checkPond();
			checkRefractionOcclusion();
			checkMist();
			checkHorizon();
			checkWeather();
			checkNature();
		} finally {
			pass.destroyTarget();
			pass.destroyShader();
		}
	}

	private void checkWeather() throws Exception {
		glBindFramebuffer(GL_FRAMEBUFFER, scene);
		glClearColor(.28f, .43f, .62f, 1f);
		glClearDepth(0);
		glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
		pass.setAtmosphere(new float[]{ .28f, .43f, .62f });
		settings.clouds = 100;
		pass.prepareScene(scene, SIZE, glGetInteger(GL_SAMPLES), true, 3200 * 128, 3200 * 128, 0,
			new float[]{ .3f, -.9f, .3f });
		ByteBuffer sky = original();
		ByteBuffer cloudy = measure("volumetric-clouds", sky, true);
		assertEquals(rgb(sky, 0), rgb(cloudy, 0));
		glBindFramebuffer(GL_FRAMEBUFFER, scene);
		glEnable(GL_SCISSOR_TEST);
		glScissor(W / 4, 3 * H / 4, W / 2, H / 4);
		glClearDepth(.6);
		glClear(GL_DEPTH_BUFFER_BIT);
		glDisable(GL_SCISSOR_TEST);
		assertTrue(draw(true));
		ByteBuffer blocked = BufferUtils.createByteBuffer(W * H * 4);
		glReadPixels(0, 0, W, H, GL_RGBA, GL_UNSIGNED_BYTE, blocked);
		int foreground = ((H - 12) * W + W / 2) * 4;
		assertEquals(rgb(sky, foreground), rgb(blocked, foreground));
		settings.clouds = 0;
		pass.setAtmosphere(null);
		settings.wetness = 100;
		glBindFramebuffer(GL_FRAMEBUFFER, scene);
		pass.prepareScene(scene, SIZE, glGetInteger(GL_SAMPLES), true, 0, 0, 0,
			new float[]{ .3f, -.9f, .3f });
		glClearBufferfv(GL_COLOR, 0, new float[]{ .9f, .1f, .1f, 1 });
		glClearDepth(.5 + 50.0 / 850);
		glClear(GL_DEPTH_BUFFER_BIT);
		glEnable(GL_SCISSOR_TEST);
		for (int y = 0; y < H / 3; y++) {
			double z = 160.0 * H / (H * .5 - y - .5);
			if (z >= 850) break;
			glScissor(0, y, W, 1);
			glClearDepth(.5 + 50.0 / z);
			glClear(GL_DEPTH_BUFFER_BIT);
			glClearBufferfv(GL_COLOR, 0, new float[]{ .55f, .5f, .4f, 1 });
			glScissor(0, y, W / 2, 1);
			glClearBufferfv(GL_COLOR, 1, new float[]{ 1, 0, 0, 1 });
		}
		glDisable(GL_SCISSOR_TEST);
		ByteBuffer dry = original();
		ByteBuffer wet = measure("wet-terrain", dry, true);
		assertEquals(rgb(dry, (80 * W + W / 4) * 4), rgb(wet, (80 * W + W / 4) * 4));
		assertNotEquals(rgb(dry, (80 * W + 3 * W / 4) * 4), rgb(wet, (80 * W + 3 * W / 4) * 4));
		assertEquals(rgb(dry, foreground), rgb(wet, foreground));
		int reflectedPixels = 0;
		for (int y = 12; y < 110; y++) {
			for (int x = W / 2 + 4; x < W - 4; x++) {
				int k = (y * W + x) * 4;
				int red = (wet.get(k) & 255) - (wet.get(k + 1) & 255);
				int originalRed = (dry.get(k) & 255) - (dry.get(k + 1) & 255);
				if (red > originalRed + 8) reflectedPixels++;
			}
		}
		assertTrue("wet terrain reflects the red wall", reflectedPixels > 30);
		System.out.printf("Wet terrain: %d pixels reflect red wall; existing water and vertical foreground unchanged%n", reflectedPixels);
		settings.wetness = 0;
		glBindFramebuffer(GL_FRAMEBUFFER, scene);
		pass.prepareScene(scene, SIZE, glGetInteger(GL_SAMPLES), true, 0, 0, 0, new float[]{0,-1,0});
		assertFalse(draw(true));
		settings.cinematic = 100;
		measure("cinematic-lighting", dry, false);
		glBindFramebuffer(GL_FRAMEBUFFER, scene);
		glEnable(GL_SCISSOR_TEST);
		glScissor(0, H / 2, W, H / 2);
		glClearDepth(0);
		glClear(GL_DEPTH_BUFFER_BIT);
		glClearBufferfv(GL_COLOR, 0, new float[]{ .75f, .83f, .92f, 1 });
		glDisable(GL_SCISSOR_TEST);
		pass.setAtmosphere(new float[]{ .28f, .43f, .62f });
		pass.prepareScene(scene, SIZE, glGetInteger(GL_SAMPLES), true, 0, 0, 0,
			new float[]{ 0, -.2f, .98f });
		ByteBuffer shaftsBase = original();
		ByteBuffer graded = measure("cinematic-grade", shaftsBase, false);
		settings.rays = 100;
		ByteBuffer shafts = measure("cinematic-sun-scattering", graded, true);
		int edge = ((H / 2 - 16) * W + W / 2) * 4;
		assertTrue("visible sunlight scatters along the foreground edge",
			(shafts.get(edge + 1) & 255) > (graded.get(edge + 1) & 255));
		pass.setAtmosphere(null);
		settings.cinematic = settings.rays = 0;
		assertFalse(draw(true));
	}


	private void checkNature() throws Exception {
		settings.trees = settings.grass = settings.plants = 100;
		glBindFramebuffer(GL_FRAMEBUFFER, scene);
		glClearColor(.31f,.37f,.40f,1);
		glClearDepth(0);
		glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
		pass.setAtmosphere(new float[]{.32f,.45f,.65f});
		pass.prepareScene(scene,SIZE,glGetInteger(GL_SAMPLES),true,0,0,0,new float[]{.3f,-.9f,.3f});
		var anchors=java.util.List.of(
			new NatureScene.Anchor(NatureScene.Kind.TREE,-100,100,700,320,95,12,0,0x577638),
			new NatureScene.Anchor(NatureScene.Kind.GRASS,90,140,550,40,25,35,0,0x698c3f),
			new NatureScene.Anchor(NatureScene.Kind.SHRUB,140,140,700,90,35,67,0,0x698c3f),
			new NatureScene.Anchor(NatureScene.Kind.FLOWER,0,140,500,55,25,23,0,0x698c3f));
		pass.updateNature(new NatureScene.Snapshot(0,0,anchors));
		ByteBuffer bare=original();
		ByteBuffer grown=measure("nature-3d",bare,true);
		assertNotEquals(bare,grown);
		glBindFramebuffer(GL_FRAMEBUFFER,scene);
		pass.prepareScene(scene,SIZE,glGetInteger(GL_SAMPLES),true,0,0,2.0f,new float[]{.3f,-.9f,.3f});
		ByteBuffer moving=measure("nature-wind",grown,true);
		assertNotEquals(grown,moving);
		settings.preview=HdExtendedConfig.Preview.SPLIT;
		ByteBuffer compared=measure("nature-compare",bare,true);
		for (int y=0;y<H;y++) for (int x=0;x<W/2-2;x++)
			assertEquals(rgb(bare,(y*W+x)*4),rgb(compared,(y*W+x)*4));
		settings.preview=HdExtendedConfig.Preview.NORMAL;

		// A nearer opaque plane hides every additional triangle.
		glBindFramebuffer(GL_FRAMEBUFFER,scene);
		glClearDepth(.95);
		glClear(GL_DEPTH_BUFFER_BIT);
		assertTrue(draw(true));
		ByteBuffer hidden=BufferUtils.createByteBuffer(W*H*4);
		glReadPixels(0,0,W,H,GL_RGBA,GL_UNSIGNED_BYTE,hidden);
		assertEquals(bare,hidden);
		settings.trees=settings.grass=settings.plants=0;
		pass.updateNature(NatureScene.Snapshot.EMPTY);
		settings.relief=100;
		glBindFramebuffer(GL_FRAMEBUFFER,scene);
		pass.prepareScene(scene,SIZE,glGetInteger(GL_SAMPLES),true,0,0,0,new float[]{.3f,-.9f,.3f});
		glClearDepth(.5+50.0/540);
		glClear(GL_DEPTH_BUFFER_BIT);
		measure("material-relief",bare,true);
		settings.relief=0;
		pass.setAtmosphere(null);
		glBindFramebuffer(GL_FRAMEBUFFER,scene);
		pass.prepareScene(scene,SIZE,glGetInteger(GL_SAMPLES),true,0,0,0,new float[]{0,-1,0});
		assertFalse(draw(true));
	}

	private int mistSample(double tiles, int x) {
		glBindFramebuffer(GL_FRAMEBUFFER, scene);
		glClearColor(.2f, .2f, .2f, 1f);
		glClearDepth(tiles == 0 ? 0 : .5 + 50.0 / (128 * tiles));
		glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
		assertTrue(draw(true));
		ByteBuffer pixel = BufferUtils.createByteBuffer(4);
		glReadPixels(x, H / 2, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
		assertEquals(GL_NO_ERROR, glGetError());
		return pixel.get(2) & 255;
	}

	private void checkMist() {
		int center = W / 2;
		pass.setAtmosphere(new float[] { .32f, .45f, .65f });
		settings.mist = 18;
		assertFalse(draw(false));
		int near = mistSample(10, center);
		assertEquals(51, near);
		assertEquals(near, mistSample(0, center));
		int far = mistSample(90, center);
		assertTrue(far > near);
		settings.start = 110;
		assertEquals(near, mistSample(90, center));
		settings.start = 28;
		settings.mist = 100;
		int dense = mistSample(90, center);
		assertTrue(dense > far);
		settings.preview = HdExtendedConfig.Preview.SPLIT;
		assertEquals(near, mistSample(90, W / 4));
		assertTrue(mistSample(90, 3 * W / 4) > near);
		settings.preview = HdExtendedConfig.Preview.NORMAL;
		pass.setAtmosphere(null);
		assertFalse(draw(true));
		settings.mist = 0;
		System.out.printf("GPU mist near/sky=%d, far 18%%=%d, far 100%%=%d, start and split OK%n", near, far, dense);
	}

	private static String shaderBody(String path) throws Exception {
		try (var input = PresentationGpuCheck.class.getResourceAsStream("/rs117/hd/" + path)) {
			assertNotNull(path, input);
			return new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
				.replaceAll("(?m)^#(?:pragma|include).*", "");
		}
	}

	private static void attach(int program, int type, String source) {
		int shader = glCreateShader(type);
		glShaderSource(shader, source);
		glCompileShader(shader);
		assertEquals(glGetShaderInfoLog(shader), GL_TRUE, glGetShaderi(shader, GL_COMPILE_STATUS));
		glAttachShader(program, shader);
		glDeleteShader(shader);
	}

	// Use the real 117 HD uniform layout and fog function. Each channel samples
	// one distance, with the left and right pixels representing Compare mode.
	private void checkHorizon() throws Exception {
		var globals = new rs117.hd.opengl.uniforms.UBOGlobal();
		int program = glCreateProgram();
		try {
			attach(program, GL_VERTEX_SHADER, "#version 330\nlayout(location=0) in vec2 p;\n"
				+ "void main(){ gl_Position=vec4(p,0,1); }");
			attach(program, GL_FRAGMENT_SHADER, "#version 330\n#define TILE_SIZE 128\n"
				+ shaderBody("uniforms/global.glsl") + "\n" + shaderBody("utils/fog.glsl")
				+ "\nout vec4 result;\nfloat fogAt(float d){return calculateFogAmount(uboGlobal.cameraPos+vec3(d*128,0,0));}\n"
				+ "void main(){result=vec4(fogAt(10),fogAt(60),fogAt(90),fogAt(123));}");
			glLinkProgram(program);
			assertEquals(glGetProgramInfoLog(program), GL_TRUE, glGetProgrami(program, GL_LINK_STATUS));
			glUseProgram(program);
			glUniformBlockBinding(program, glGetUniformBlockIndex(program, "UBOGlobal"), 0);
			glBindFramebuffer(GL_FRAMEBUFFER, output);
			glViewport(0, 0, 2, 1);
			glColorMask(true, true, true, true);
			glDisable(GL_BLEND);
			glDisable(GL_DEPTH_TEST);
			glBindVertexArray(vao);
			globals.initialize(0);
			globals.drawDistance.set(184f);
			globals.expandedMapLoadingChunks.set(5);
			globals.sceneResolution.set(2, 1);
			globals.cameraPos.set(20f * 128, 0f, 52f * 128);
			globals.useFog.set(1);
			globals.fogDepth.set(270f);
			settings.preview = HdExtendedConfig.Preview.SPLIT;
			globals.horizonClarity.set(pass.horizonClarity());
			globals.compareHorizon.set(pass.compareHorizon() ? 1 : 0);
			ByteBuffer pair = BufferUtils.createByteBuffer(8);
			globals.upload();
			glDrawArrays(GL_TRIANGLES, 0, 3);
			glReadPixels(0, 0, 2, 1, GL_RGBA, GL_UNSIGNED_BYTE, pair);
			assertEquals(0, pair.get(0));
			assertEquals(0, pair.get(4));
			assertEquals(255, pair.get(3) & 255);
			assertEquals(255, pair.get(7) & 255);
			assertTrue((pair.get(1) & 255) > (pair.get(5) & 255));
			int original = pair.get(2) & 255, adjusted = pair.get(6) & 255;
			assertEquals(238, original, 1);
			assertTrue(adjusted > 0 && adjusted < 110);
			System.out.printf("Horizon fog at 90 tiles: %d/255 -> %d/255; near and map edge unchanged%n", original, adjusted);
			globals.horizonClarity.set(0f);
			globals.upload();
			glDrawArrays(GL_TRIANGLES, 0, 3);
			glReadPixels(0, 0, 2, 1, GL_RGBA, GL_UNSIGNED_BYTE, pair);
			assertEquals(pair.getInt(0), pair.getInt(4));
			assertEquals(GL_NO_ERROR, glGetError());
		} finally {
			settings.preview = HdExtendedConfig.Preview.NORMAL;
			glUseProgram(0);
			glDeleteProgram(program);
			glBindVertexArray(0);
			globals.destroy();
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
		assertEquals(rgb(traced, W * 4), rgb(moved, W * 4));
		settings.ssr = 100;
		measure("water-reflected", base, true);
		settings.ssr = settings.water = 0;
		assertFalse(draw(true));
	}

	// A flat lake viewed at a shallow angle, with a small foreground
	// silhouette, a deep uniform bed and a contrasting bank 28 tiles away.
	private void pond(float time) {
		pond(time, 160, true);
	}

	private void silhouette() {
		for (int y = -11; y <= 11; ++y) {
			int span = (int) (23 * Math.sqrt(1 - y * y / 144.0));
			glScissor(W / 2 - span, 80 + y, 2 * span, 1);
			glClearDepth(.5 + 50.0 / 1090);
			glClear(GL_DEPTH_BUFFER_BIT);
			glClearBufferfv(GL_COLOR, 0, new float[]{ .96f, .90f, .65f, 1 });
			glClearBufferfv(GL_COLOR, 1, new float[]{ 0, 0, 0, 1 });
		}
	}

	private void pond(float time, int depth, boolean actor) {
		glBindFramebuffer(GL_FRAMEBUFFER, scene);
		pass.prepareScene(scene, SIZE, glGetInteger(GL_SAMPLES), true, 3200 * 128, 3200 * 128, time,
			new float[]{ 0.6f, -0.6f, 0.53f });
		glClearDepth(.5 + 50.0 / 3650);
		glClear(GL_DEPTH_BUFFER_BIT);
		glClearBufferfv(GL_COLOR, 0, new float[]{ .29f, .26f, .17f, 1 });
		glEnable(GL_SCISSOR_TEST);
		for (int y = 0; y < 200; ++y) {
			double z = (400.0 + depth) * H / (H * .5 - y - .5);
			glScissor(0, y, W, 1);
			glClearDepth(.5 + 50.0 / z);
			glClear(GL_DEPTH_BUFFER_BIT);
			glClearBufferfv(GL_COLOR, 0, new float[]{ .16f, .31f, .36f, 1 });
		}
		if (actor) silhouette();
		glDisable(GL_SCISSOR_TEST);
		pass.captureBeforeWater(scene, GL_RGBA8, SIZE);
		glEnable(GL_SCISSOR_TEST);
		for (int y = 0; y < 200; ++y) {
			double z = 400.0 * H / (H * .5 - y - .5);
			glScissor(0, y, W, 1);
			glClearDepth(.5 + 50.0 / z);
			glClear(GL_DEPTH_BUFFER_BIT);
			glClearBufferfv(GL_COLOR, 0, new float[]{ .42f, .69f, .82f, 1 });
			glClearBufferfv(GL_COLOR, 1, new float[]{ 1, 0, 0, 1 });
		}
		if (actor) silhouette();
		glDisable(GL_SCISSOR_TEST);
	}

	private void checkPond() throws Exception {
		settings.water = 100;
		settings.waves = 75;
		settings.trace = false;
		settings.foam = 0;
		pond(.25f);
		ByteBuffer base = original();
		ByteBuffer noFoam = measure("pond-clean", base, true);
		settings.foam = 100;
		ByteBuffer foam = measure("pond-foam", base, true);
		settings.ssr = 100;
		ByteBuffer reflected = measure("pond-reflection", base, true);
		int halo = 0, bands = 0, peak = 0;
		for (int y = 0; y < 200; y++) for (int x = 64; x < W - 64; x++) {
			int k = (y * W + x) * 4;
			if (Math.abs(x - W / 2) < 36 && Math.abs(y - 80) < 24 && rgb(foam, k) != rgb(noFoam, k)) halo++;
			if (y > 171 && y < 199) {
				int jump = Math.abs((reflected.get(k + 2) & 255) - (reflected.get(k + 2 - W * 4) & 255));
				if (jump > 24) bands++;
				peak = Math.max(peak, jump);
			}
		}
		System.out.printf("Pond: foam halo pixels=%d, distant jumps=%d, max blue step=%d%n", halo, bands, peak);
		assertEquals("no false shoreline around an object in deep water", 0, halo);
		assertEquals("no distant alternating bands", 0, bands);
		assertTrue("distant water stays smooth", peak <= 12);
		int bank = (198 * W + W / 2) * 4 + 2;
		assertTrue("bank reflection remains visible", (foam.get(bank) & 255) - (reflected.get(bank) & 255) > 20);
		int center = (80 * W + W / 2) * 4;
		assertEquals(rgb(base, center), rgb(reflected, center));
		// Upscale the same depth texture and vary the wave phase. The
		// foreground must still be dry and the far reflection continuous.
		pond(2.7f);
		settings.trace = true;
		int[] large = {0, 0, W * 2, H * 2};
		int out = target(0, false, large[2], large[3]);
		int buffer = glGetInteger(GL_RENDERBUFFER_BINDING);
		try {
			assertTrue(pass.draw(scene, GL_RGBA8, SIZE, large, out, vao, GL_LINEAR, true,
				INVERSE, PROJECTION, new float[3]));
			ByteBuffer result = BufferUtils.createByteBuffer(W * H * 16);
			glReadPixels(0, 0, W * 2, H * 2, GL_RGBA, GL_UNSIGNED_BYTE, result);
			assertEquals(rgb(base, center), rgb(result, (160 * W * 2 + W) * 4));
			int maxStep = 0;
			for (int y = 346; y < 397; y++) for (int x = 128; x < W * 2 - 128; x++) {
				int k = (y * W * 2 + x) * 4 + 2;
				int step = Math.abs((result.get(k) & 255) - (result.get(k - W * 8) & 255));
				maxStep = Math.max(maxStep, step);
			}
			System.out.printf("Pond 2x: max blue step=%d%n", maxStep);
			assertTrue("no upscaled distant bands", maxStep <= 12);
		} finally {
			glDeleteFramebuffers(out);
			glDeleteRenderbuffers(buffer);
			glViewport(0, 0, W, H);
		}
		settings.water = settings.ssr = settings.foam = 0;
		assertFalse(draw(true));
	}

	// Compare with and without a floating object over the exact same bed.
	// Reflection belongs below it. The water behind it should not brighten.
	private void checkRefractionOcclusion() throws Exception {
		settings.water = 100;
		settings.waves = 55;
		for (String label : new String[]{"planar", "traced", "combined"}) {
			settings.trace = !label.equals("planar");
			boolean combined = label.equals("combined");
			if (combined) {
				settings.ssr = 80;
				settings.foam = 55;
				settings.ao = 26;
				settings.gi = 50;
			}
			pond(.25f, 80, false);
			ByteBuffer clear = measure("clear-" + label, original(), true);
			pond(.25f, 80, true);
			ByteBuffer source = original();
			ByteBuffer occluded = measure("occluded-" + label, source, true);
			int peak = 0, changed = 0;
			// Leave room for real contact shadows when lighting is enabled.
			for (int y = combined ? 100 : 92; y < 156; ++y) for (int x = W/2 - 45; x < W/2 + 45; ++x) {
				int k = (y * W + x) * 4;
				int delta = 0;
				for (int c = 0; c < 3; c++)
					delta = Math.max(delta, Math.abs((clear.get(k+c) & 255) - (occluded.get(k+c) & 255)));
				if (delta > 4) changed++;
				peak = Math.max(peak, delta);
			}
			System.out.printf("Pond %s: bright trail pixels=%d, max delta=%d%n", label, changed, peak);
			int center = (80 * W + W / 2) * 4;
			assertEquals("no projected bright silhouette on a uniform bed", 0, changed);
			if (!combined) {
				assertEquals(rgb(source, center), rgb(occluded, center));
			} else {
				int below = (62 * W + W / 2) * 4;
				assertNotEquals("the reflection under the object remains", rgb(clear, below), rgb(occluded, below));
			}
		}
		settings.water = settings.foam = settings.ssr = settings.ao = settings.gi = 0;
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
