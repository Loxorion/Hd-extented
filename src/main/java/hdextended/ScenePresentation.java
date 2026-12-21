package hdextended;

import java.io.IOException;
import lombok.extern.slf4j.Slf4j;
import rs117.hd.api.ScenePresentationEffect;
import rs117.hd.opengl.shader.ShaderException;
import rs117.hd.opengl.shader.ShaderIncludes;
import rs117.hd.opengl.shader.ShaderProgram;
import rs117.hd.utils.ResourcePath;

import static rs117.hd.HdPlugin.TEXTURE_UNIT_SCENE_PRESENTATION;
import static rs117.hd.HdPlugin.TEXTURE_UNIT_SCENE_DEPTH;
import static rs117.hd.HdPlugin.TEXTURE_UNIT_SCENE_WATER;
import static rs117.hd.HdPlugin.TEXTURE_UNIT_BED_COLOR;
import static rs117.hd.HdPlugin.TEXTURE_UNIT_BED_DEPTH;
import static hdextended.HdExtendedConfig.Preview;
import static org.lwjgl.opengl.GL33C.*;

/** Owns the GPU-resident, single-sample scene image used before UI composition. */
@Slf4j
public class ScenePresentation implements ScenePresentationEffect {
	private final HdExtendedConfig config;
	private final ExternalController display;
	private final WaterMask water = new WaterMask();
	private final WaterBed bed = new WaterBed();
	private final TemporalHistory history = new TemporalHistory();
	private final ExposureMeter exposureMeter = new ExposureMeter();
	private java.util.function.Supplier<java.util.List<FireSources.Source>> fireSources = FireSources.NONE;
	private boolean fireSourceUnavailable;
	private int originX, originZ;
	private float time;
	private static final float[] NO_HORIZON = new float[3];
	private final float[] mistColor = new float[3];
	private boolean hasHorizon;
	private final float[] sunlight = { 0, -1, 0 };
	private int lastWaterSettings = -1;
	private PresentationProgram program = new PresentationProgram(false);
	private int framebuffer;
	private int colorTexture;
	private int depthTexture;
	private boolean targetUnavailable;
	private boolean depthUnavailable;
	private long lastSettings = -1;
	private int lastPriorError;
	private int inputWidth, inputHeight, outputWidth, outputHeight;
	private final java.util.function.Consumer<String> onResolution;

	public ScenePresentation(HdExtendedConfig config) {
		this(config, ignored -> {}, null);
	}

	ScenePresentation(HdExtendedConfig config, java.util.function.Consumer<String> onResolution, ExternalController display) {
		this.display = display;
		this.config = config;
		this.onResolution = onResolution;
	}

	void fireSources(java.util.function.Supplier<java.util.List<FireSources.Source>> supplier) {
		fireSources = supplier == null ? FireSources.NONE : supplier;
		fireSourceUnavailable = false;
	}

	private java.util.List<FireSources.Source> visibleFires(boolean enabled) {
		if (!enabled || fireSourceUnavailable) return java.util.Collections.emptyList();
		try {
			return fireSources.get();
		} catch (RuntimeException ex) {
			fireSourceUnavailable = true;
			log.warn("HD Extended fire lights unavailable. Continuing without supplemental fire effects.", ex);
			return java.util.Collections.emptyList();
		}
	}

	@Override public void protectInterface(java.awt.Canvas canvas, int[] pixels, int width, int height) {
		if (display != null) display.protectInterface(canvas, pixels, width, height);
	}

	@Override public float renderScale(float original, int viewportHeight) {
		var mode = config.renderScale();
		return mode.factor(original, viewportHeight, mode == HdExtendedConfig.RenderScale.CUSTOM ? config.customScale() : 100);
	}

	@Override public float horizonClarity() { return percent(config.horizonClarity()) / 100f; }
	@Override public boolean compareHorizon() { return config.preview() == Preview.SPLIT; }

	@Override public FrameRate frameRate() {
		switch (config.frameMode()) {
			case VSYNC: return new FrameRate(true, 0);
			case UNLOCKED: return new FrameRate(false, 0);
			case LIMITED: return new FrameRate(false, Math.max(1, Math.min(999, config.fpsLimit())));
			default: return null;
		}
	}

	@Override public void setAtmosphere(float[] horizon) {
		hasHorizon = horizon != null;
		if (hasHorizon) System.arraycopy(horizon, 0, mistColor, 0, 3);
	}

	private void reportResolution(int[] scene, int[] viewport) {
		if (scene[0] == inputWidth && scene[1] == inputHeight && viewport[2] == outputWidth && viewport[3] == outputHeight) return;
		inputWidth = scene[0];
		inputHeight = scene[1];
		outputWidth = viewport[2];
		outputHeight = viewport[3];
		onResolution.accept(inputWidth + "×" + inputHeight + " → " + outputWidth + "×" + outputHeight);
	}

	@Override
	public void initialize() {
		program.destroy();
		if (org.lwjgl.opengl.GL.getCapabilities().OpenGL42 && compile(true))
			return;
		compile(false);
	}

	private boolean compile(boolean fsr) {
		program = new PresentationProgram(fsr);
		try {
			program.compile(new ShaderIncludes().addIncludePath(ResourcePath.path(ScenePresentation.class))
				.addInclude("HD_VERSION", fsr ? "#version 420\n#define HD_FSR 1\n" : "#version 330\n"));
			return true;
		} catch (ShaderException | IOException ex) {
			log.warn(fsr ? "FSR 1 unavailable. Retrying without Opti." : "HD Extended scene effects unavailable.", ex);
			return false;
		}
	}

	@Override
	public void destroyShader() {
		exposureMeter.destroy();
		program.destroy();
	}

	@Override
	public void destroyTarget() {
		water.destroy();
		bed.destroy();
		releaseTarget();
		targetUnavailable = false;
		depthUnavailable = false;
		lastSettings = -1;
	}

	private void releaseTarget() {
		history.destroy();
		exposureMeter.destroy();
		if (framebuffer != 0)
			glDeleteFramebuffers(framebuffer);
		if (colorTexture != 0)
			glDeleteTextures(colorTexture);
		if (depthTexture != 0)
			glDeleteTextures(depthTexture);
		framebuffer = 0;
		colorTexture = 0;
		depthTexture = 0;
	}

	private boolean ensureTarget(int format, int[] resolution) {
		if (targetUnavailable)
			return false;
		if (framebuffer != 0)
			return true;

		colorTexture = glGenTextures();
		glActiveTexture(TEXTURE_UNIT_SCENE_PRESENTATION);
		glBindTexture(GL_TEXTURE_2D, colorTexture);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 5);
		glTexImage2D(GL_TEXTURE_2D, 0, format, resolution[0], resolution[1],
			0, GL_RGBA, GL_UNSIGNED_BYTE, 0L);

		framebuffer = glGenFramebuffers();
		glBindFramebuffer(GL_DRAW_FRAMEBUFFER, framebuffer);
		glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, colorTexture, 0);
		int status = glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER);
		int error = glGetError();
		if (status != GL_FRAMEBUFFER_COMPLETE || error != GL_NO_ERROR) {
			log.warn("HD Extended scene target unavailable (framebuffer {}, OpenGL error {}). Using standard scene presentation.", status, error);
			releaseTarget();
			targetUnavailable = true;
			return false;
		}
		return true;
	}

	/** The modern renderer uses a 32-bit floating-point depth buffer. Resolve it only when needed. */
	private boolean ensureDepth(int[] resolution) {
		if (depthUnavailable)
			return false;
		if (depthTexture != 0)
			return true;

		depthTexture = glGenTextures();
		glActiveTexture(TEXTURE_UNIT_SCENE_DEPTH);
		glBindTexture(GL_TEXTURE_2D, depthTexture);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
		glTexImage2D(GL_TEXTURE_2D, 0, GL_DEPTH_COMPONENT32F, resolution[0], resolution[1],
			0, GL_DEPTH_COMPONENT, GL_FLOAT, 0L);
		glBindFramebuffer(GL_DRAW_FRAMEBUFFER, framebuffer);
		glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, depthTexture, 0);
		int status = glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER);
		int error = glGetError();
		if (status == GL_FRAMEBUFFER_COMPLETE && error == GL_NO_ERROR)
			return true;

		log.warn("HD Extended depth target unavailable (framebuffer {}, OpenGL error {}). Depth effects disabled for this scene.", status, error);
		releaseDepth();
		depthUnavailable = true;
		return false;
	}

	private void releaseDepth() {
		if (depthTexture == 0)
			return;
		glBindFramebuffer(GL_DRAW_FRAMEBUFFER, framebuffer);
		glFramebufferTexture2D(GL_DRAW_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, 0, 0);
		glDeleteTextures(depthTexture);
		depthTexture = 0;
	}

	@Override
	public void prepareScene(int sceneFramebuffer, int[] resolution, int samples, boolean perspective,
		int originX, int originZ, float time, float[] lightDirection) {
		this.originX = originX;
		this.originZ = originZ;
		this.time = time;
		System.arraycopy(lightDirection, 0, sunlight, 0, 3);
		boolean material = config.naturalWater() > 0;
		boolean wantsWater = material || config.waterReflections() > 0 || config.temporalAa() > 0 || config.fireReflections() > 0 || config.fireLighting() > 0;
		water.prepare(sceneFramebuffer, resolution, samples,
			wantsWater && perspective && program.isValid() && !targetUnavailable && !depthUnavailable);
		bed.begin(material && water.ready());
	}

	@Override
	public void captureBeforeWater(int sceneFramebuffer, int format, int[] resolution) {
		bed.capture(sceneFramebuffer, format, resolution);
	}

	/** Resolves the scene and draws it to the canvas without touching the interface texture. */
	@Override
	public boolean draw(int sceneFramebuffer, int format, int[] resolution, int[] viewport,
		int targetFramebuffer, int fullscreenVao, int filter, boolean hasSceneDepth,
		float[] inverseViewProjection, float[] viewProjection, float[] cameraPosition) {
		reportResolution(resolution, viewport);
		Preview preview = config.preview();
		int sharpness = percent(config.extendedSharpness());
		int clarity = percent(config.clarity());
		int bloom = percent(config.bloom());
		int contactOcclusion = hasSceneDepth ? percent(config.extendedContactOcclusion()) : 0;
		int indirect = hasSceneDepth ? percent(config.indirectLight()) : 0;
		int reflections = hasSceneDepth && water.ready() ? percent(config.waterReflections()) : 0;
		int material = hasSceneDepth && water.ready() ? percent(config.naturalWater()) : 0;
		int waves = percent(config.waves());
		int foam = percent(config.foam());
		int mist = hasSceneDepth && hasHorizon ? percent(config.softMist()) : 0;
		int clouds = hasSceneDepth && hasHorizon ? percent(config.volumetricClouds()) : 0;
		int cinematic = percent(config.cinematicLighting());
		int exposure = percent(config.autoExposure());
		int night = hasHorizon ? percent(config.nightLighting()) : 0;
		int fireLight = percent(config.fireLighting()), fireGlow = percent(config.fireGlow());
		int fireHeat = percent(config.fireHeat()), fireShadow = percent(config.fireShadows());
		int fireSparks = percent(config.fireSparks()), fireSmoke = percent(config.fireSmoke());
		int fireReflection = percent(config.fireReflections());
		var fires = visibleFires(hasSceneDepth && fireLight + fireGlow + fireHeat + fireSparks + fireSmoke + fireReflection > 0);
		boolean hasFires = !fires.isEmpty();
		int rays = hasSceneDepth && hasHorizon ? percent(config.sunRays()) : 0;
		int temporal = hasSceneDepth && water.ready() ? percent(config.temporalAa()) : 0;
		float quality = config.adaptiveQuality() && (long) viewport[2] * viewport[3] >= 6_000_000L ? 0.70f : 1f;
		boolean lightShafts = rays > 0;
		boolean needsDepth = contactOcclusion + indirect + reflections + material + mist + clouds + temporal > 0 || lightShafts || hasFires;
		boolean traceBed = material > 0 && config.traceBed();
		HdExtendedConfig.Reconstruction method = config.reconstruction();
		if (method == HdExtendedConfig.Reconstruction.OPTI_FSR && program.outputSize == null)
			method = HdExtendedConfig.Reconstruction.LANCZOS;
		if (method == HdExtendedConfig.Reconstruction.LANCZOS && resolution[0] >= viewport[2] && resolution[1] >= viewport[3])
			method = HdExtendedConfig.Reconstruction.STANDARD;
		boolean colorEffects = sharpness + clarity + bloom + cinematic + exposure + night > 0 || method != HdExtendedConfig.Reconstruction.STANDARD;
		if (!colorEffects && !needsDepth && preview == Preview.NORMAL) {
			if (framebuffer != 0 || targetUnavailable)
				destroyTarget();
			return false;
		}
		if (!program.isValid() || targetUnavailable)
			return false;
		// Do not permanently disable this pass for errors left by a previous render stage.
		int priorError = glGetError();
		for (int i = 0; i < 8 && priorError != GL_NO_ERROR; i++) {
			if (priorError != lastPriorError)
				log.warn("OpenGL error {} before HD Extended presentation.", priorError);
			lastPriorError = priorError;
			priorError = glGetError();
		}
		if (!ensureTarget(format, resolution))
			return false;
		if (!needsDepth) {
			releaseDepth();
			depthUnavailable = false;
		}
		boolean useDepth = needsDepth && ensureDepth(resolution);
		// Resolve multisampling and keep the scene at its internal render resolution.
		glBindFramebuffer(GL_READ_FRAMEBUFFER, sceneFramebuffer);
		glBindFramebuffer(GL_DRAW_FRAMEBUFFER, framebuffer);
		glBlitFramebuffer(0, 0, resolution[0], resolution[1],
			0, 0, resolution[0], resolution[1], GL_COLOR_BUFFER_BIT, GL_NEAREST);
		int colorError = glGetError();
		if (colorError != GL_NO_ERROR) {
			log.warn("HD Extended color resolve failed (OpenGL error {}). Using standard scene presentation.", colorError);
			releaseTarget();
			targetUnavailable = true;
			return false;
		}
		if (useDepth) {
			glBlitFramebuffer(0, 0, resolution[0], resolution[1],
				0, 0, resolution[0], resolution[1], GL_DEPTH_BUFFER_BIT, GL_NEAREST);
			int error = glGetError();
			if (error != GL_NO_ERROR) {
				log.warn("HD Extended depth resolve failed (OpenGL error {}). Depth effects disabled for this scene.", error);
				releaseDepth();
				depthUnavailable = true;
				useDepth = false;
			}
		}
		boolean needsWaterMask = reflections + material + temporal > 0 || (hasFires && water.ready());
		boolean resolvedWater = needsWaterMask && useDepth && water.resolve(resolution);
		if (needsWaterMask && !resolvedWater) {
			temporal = 0;
			material = 0;
			reflections = 0;
		}
		if (!colorEffects && !useDepth && preview == Preview.NORMAL)
			return false;

		boolean useHistory = useDepth && temporal > 0 &&
			history.ready(resolution, originX, originZ, cameraPosition);
		if (temporal == 0 || !useDepth) history.destroy();
		glBindFramebuffer(GL_FRAMEBUFFER, targetFramebuffer);
		glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
		glColorMask(true, true, true, true);
		glDisable(GL_BLEND);
		glDisable(GL_CULL_FACE);
		glDisable(GL_DEPTH_TEST);

		glActiveTexture(TEXTURE_UNIT_SCENE_PRESENTATION);
		glBindTexture(GL_TEXTURE_2D, colorTexture);
		// Use a bounded pyramid for broad detail and glow. Level zero always uses
		// the same scaling filter as 117 HD, even when downsampling the scene.
		boolean pyramid = clarity > 0 || bloom > 0 || cinematic > 0 || exposure > 0 || night > 0;
		int minFilter = filter;
		if (pyramid) {
			glGenerateMipmap(GL_TEXTURE_2D);
			minFilter = GL_LINEAR_MIPMAP_NEAREST;
		}
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, minFilter);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
		boolean exposureReady = exposure > 0 && exposureMeter.update(targetFramebuffer, viewport, fullscreenVao);
		if (exposure == 0) exposureMeter.destroy();
		program.use();
		program.exposureStrength.set(exposureReady ? exposure / 100f : 0f);
		program.nightLighting.set(night / 100f);
		program.fireControls.set(fireLight / 100f, fireGlow / 100f, fireShadow / 100f, fireHeat / 100f);
		program.fireExtras.set(fireSparks / 100f, fireSmoke / 100f, fireReflection / 100f);
		program.fireWaterMask.set(resolvedWater && hasFires);
		program.fireClock.set(time);
		program.setFires(useDepth ? fires : java.util.Collections.emptyList(), viewProjection);
		program.sharpness.set(sharpness / 100f);
		program.quality.set(quality);
		program.neuralUpscale.set(resolution[0] < viewport[2] || resolution[1] < viewport[3]);
		program.temporalStrength.set(useHistory ? temporal / 100f : 0f);
		if (useHistory) {
			program.previousProjection.set(history.projection());
			program.previousInverse.set(history.inverse());
		}
		program.clarity.set(clarity / 100f);
		program.bloom.set(bloom / 100f);
		program.preview.set(preview.ordinal());
		program.pixelated.set(filter == GL_NEAREST);
		program.indirect.set(useDepth ? indirect / 100f : 0f);
		program.reflections.set(reflections / 100f);
		program.material.set(material / 100f);
		program.traceBed.set(traceBed);
		program.reconstruction.set(method.ordinal());
		if (program.outputSize != null)
			program.outputSize.set(viewport[2], viewport[3]);
		program.hasBed.set(material > 0 && bed.bind());
		program.mistParams.set(useDepth ? mist / 100f : 0f, Math.max(5, Math.min(120, config.mistStart())));
		program.weather.set(useDepth ? clouds / 100f : 0f, 0f, cinematic / 100f);
		program.sunRays.set(useDepth ? rays / 100f : 0f);
		program.lightShafts.set(useDepth && lightShafts);
		if (mist + clouds + material + reflections + night > 0 || lightShafts) program.mistColor.set(hasHorizon ? mistColor : NO_HORIZON);
		if (material + reflections + mist + clouds > 0 || lightShafts || hasFires) {
			program.waterParams.set(waves / 100f, foam / 100f, time);
			program.origin.set(originX, originZ);
			program.sunlight.set(sunlight);
		}
		program.contactOcclusion.set(useDepth ? contactOcclusion / 100f : 0f);
		if (useDepth) {
			glActiveTexture(TEXTURE_UNIT_SCENE_DEPTH);
			glBindTexture(GL_TEXTURE_2D, depthTexture);
			program.inverseViewProjection.set(inverseViewProjection);
			program.viewProjection.set(viewProjection);
			program.cameraPosition.set(cameraPosition);
		}
		glBindVertexArray(fullscreenVao);
		glDrawArrays(GL_TRIANGLES, 0, 3);
		glBindVertexArray(0);
		glUseProgram(0);
		int drawError = glGetError();
		if (drawError != GL_NO_ERROR) {
			log.warn("HD Extended presentation failed (OpenGL error {}). Using standard scene presentation.", drawError);
			releaseTarget();
			targetUnavailable = true;
			return false;
		}
		if (useDepth && temporal > 0)
			history.capture(framebuffer, targetFramebuffer, format, resolution, originX, originZ,
				viewProjection, inverseViewProjection, cameraPosition);
		long settings = sharpness | (clarity << 8) | (bloom << 16) | (contactOcclusion << 24)
			| ((long) preview.ordinal() << 32) | (useDepth ? 1L << 40 : 0)
			| ((long) indirect << 41) | ((long) reflections << 48);
		int waterSettings = material | (waves << 8) | (foam << 16) | (traceBed ? 1 << 24 : 0) | (method.ordinal() << 25);
		if (settings != lastSettings || waterSettings != lastWaterSettings) {
			log.info("HD Extended presented {}x{}: mode={}, sharpness={}, clarity={}, bloom={}, GTAO={}, SSGI={}, SSR={}, depth={}, water={}, waves={}, foam={}, traceBed={}, reconstruction={}",
				resolution[0], resolution[1], preview, sharpness, clarity, bloom, contactOcclusion, indirect, reflections, useDepth, material, waves, foam, traceBed, method);
			lastWaterSettings = waterSettings;
			lastSettings = settings;
		}
		return true;
	}

	private static int percent(int value) {
		return Math.max(0, Math.min(100, value));
	}

	private static class PresentationProgram extends ShaderProgram {
		private final Uniform1i fireCount = addUniform1i("fireCount");
		private final Uniform4f fireControls = addUniform4f("fireControls");
		private final Uniform3f fireExtras = addUniform3f("fireExtras");
		private final UniformBool fireWaterMask = addUniformBool("fireWaterMask");
		private final Uniform1f fireClock = addUniform1f("fireClock");
		private final Uniform4f[] firePositions = new Uniform4f[FireSources.LIMIT];
		private final Uniform4f[] fireColors = new Uniform4f[FireSources.LIMIT];
		private final Uniform4f[] fireScreens = new Uniform4f[FireSources.LIMIT];
		private final UniformTexture adaptedExposure = addUniformTexture("adaptedExposure");
		private final Uniform1f exposureStrength = addUniform1f("exposureStrength");
		private final Uniform1f nightLighting = addUniform1f("nightLighting");
		private final Uniform1f quality = addUniform1f("qualityLevel");
		private final UniformBool neuralUpscale = addUniformBool("neuralUpscale");
		private final Uniform1f temporalStrength = addUniform1f("temporalStrength");
		private final UniformTexture previousColor = addUniformTexture("previousColor");
		private final UniformTexture previousDepth = addUniformTexture("previousDepth");
		private final UniformMat4 previousProjection = addUniformMat4("previousProjection");
		private final UniformMat4 previousInverse = addUniformMat4("previousInverse");
		private final UniformTexture bedColor = addUniformTexture("bedColor");
		private final UniformTexture bedDepth = addUniformTexture("bedDepth");
		private final UniformBool traceBed = addUniformBool("traceBed");
		private final Uniform1i reconstruction = addUniform1i("reconstruction");
		private final UniformBool hasBed = addUniformBool("hasBed");
		private final Uniform1f material = addUniform1f("naturalWater");
		private final Uniform3f waterParams = addUniform3f("waterParams");
		private final Uniform2f origin = addUniform2f("worldOrigin");
		private final Uniform1f sunRays = addUniform1f("sunRays");
		private final UniformBool lightShafts = addUniformBool("lightShafts");
		private final Uniform3f weather = addUniform3f("weather");
		private final Uniform2f mistParams = addUniform2f("mistParams");
		private final Uniform3f mistColor = addUniform3f("mistColor");
		private final Uniform3f sunlight = addUniform3f("sunlight");
		private final UniformTexture sceneColor = addUniformTexture("sceneColor");
		private final UniformTexture waterCoverage = addUniformTexture("waterCoverage");
		private final Uniform1f indirect = addUniform1f("indirectLight");
		private final Uniform1f reflections = addUniform1f("waterReflections");
		private final UniformMat4 viewProjection = addUniformMat4("viewProjection");
		private final UniformTexture sceneDepth = addUniformTexture("sceneDepth");
		private final UniformBool pixelated = addUniformBool("pixelated");
		private final Uniform1i preview = addUniform1i("preview");
		private final Uniform1f clarity = addUniform1f("clarity");
		private final Uniform1f bloom = addUniform1f("bloom");
		private final Uniform1f sharpness = addUniform1f("sharpness");
		private final Uniform1f contactOcclusion = addUniform1f("contactOcclusion");
		private final UniformMat4 inverseViewProjection = addUniformMat4("inverseViewProjection");
		private final Uniform3f cameraPosition = addUniform3f("cameraPosition");

		private final Uniform2f outputSize;

		private PresentationProgram(boolean fsr) {
			super(template -> template
				.add(GL_VERTEX_SHADER, "scene_present_vert.glsl")
				.add(GL_FRAGMENT_SHADER, "scene_present_frag.glsl"));
			outputSize = fsr ? addUniform2f("outputSize") : null;
			for (int i=0;i<FireSources.LIMIT;i++) {
				firePositions[i]=addUniform4f("firePositions["+i+"]");
				fireColors[i]=addUniform4f("fireColors["+i+"]");
				fireScreens[i]=addUniform4f("fireScreens["+i+"]");
			}
		}

		private void setFires(java.util.List<FireSources.Source> sources, float[] projection) {
			int count=0;
			for (var source:sources) {
				if(count>=FireSources.LIMIT) break;
				float[] screen=source.screen(projection);
				if(screen==null) continue;
				firePositions[count].set(source.x,source.y,source.z,source.radius);
				fireColors[count].set(source.r,source.g,source.b,source.power);
				fireScreens[count].set(screen);
				count++;
			}
			fireCount.set(count);
		}

		@Override
		protected void initialize() {
			sceneColor.set(TEXTURE_UNIT_SCENE_PRESENTATION);
			sceneDepth.set(TEXTURE_UNIT_SCENE_DEPTH);
			waterCoverage.set(TEXTURE_UNIT_SCENE_WATER);
			bedColor.set(TEXTURE_UNIT_BED_COLOR);
			bedDepth.set(TEXTURE_UNIT_BED_DEPTH);
			previousColor.set(TemporalHistory.COLOR_UNIT);
			previousDepth.set(TemporalHistory.DEPTH_UNIT);
			adaptedExposure.set(ExposureMeter.UNIT);
		}
	}
}
