package dev.puddles.client;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.Optional;
import java.util.OptionalDouble;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.resources.Identifier;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Draws water (puddles, edge bands, corners) with a screen-space reflection shader, after the
 * world's solid and translucent geometry is done. The shader mirrors the actual rendered frame:
 * trees, walls, mobs and sky show up upside-down in the water, with rippling distortion.
 *
 * If anything about the shader fails on this machine it switches itself off and the puddles fall
 * back to the plain particle look.
 */
public final class WaterRenderer {
	private static final Logger LOGGER = LoggerFactory.getLogger("puddles");

	private static final BindGroupLayout SAMPLERS = BindGroupLayout.builder()
		.withUniform("Sampler0", UniformType.COMBINED_IMAGE_SAMPLER)
		.withUniform("SceneColor", UniformType.COMBINED_IMAGE_SAMPLER)
		.withUniform("SceneDepth", UniformType.COMBINED_IMAGE_SAMPLER)
		.withUniform("Impacts", UniformType.COMBINED_IMAGE_SAMPLER)
		.build();

	private static RenderPipeline pipeline(String name, boolean dampPass) {
		RenderPipeline.Builder builder = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
			.withLocation(Identifier.fromNamespaceAndPath("puddles", "pipeline/" + name))
			.withVertexShader(Identifier.fromNamespaceAndPath("puddles", "core/water"))
			.withFragmentShader(Identifier.fromNamespaceAndPath("puddles", "core/water"))
			.withBindGroupLayout(SAMPLERS)
			.withVertexBinding(0, DefaultVertexFormat.PARTICLE)
			.withPrimitiveTopology(PrimitiveTopology.QUADS)
			.withCull(false)
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
			.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false));
		if (dampPass) {
			builder.withShaderDefine("DAMP_PASS");
		}
		return builder.build();
	}

	/** All the soaked-ground fringes go down first, then all the water on top, so overlapping puddles merge. */
	private static final RenderPipeline DAMP_PIPELINE = pipeline("water_damp", true);
	private static final RenderPipeline PIPELINE = pipeline("water_reflection", false);

	private static boolean failed;
	private static StagedVertexBuffer buffer;
	private static GpuTexture colorCopy;
	private static GpuTextureView colorCopyView;
	private static GpuTexture depthCopy;
	private static GpuTextureView depthCopyView;

	// Quads queued this frame: 4 vertices each, camera-relative.
	private static float[] pos = new float[4096 * 12];
	private static float[] uv = new float[4096 * 8];
	private static int[] col = new int[4096 * 4];
	private static int[] extra = new int[4096 * 4];
	private static int quads;
	private static final Vector3f SCRATCH = new Vector3f();

	private WaterRenderer() {
	}

	/** Whether water should be queued here instead of drawn as ordinary particles. */
	public static boolean active() {
		return PuddlesConfig.reflections && !failed;
	}

	public static void beginFrame() {
		quads = 0;
	}

	/** Queue one flat water quad (same vertex layout as a particle quad). spec: 0..255 sun glare. */
	/**
	 * Queue one flat water quad. info: seed | type << 8. The last footstep (camera-relative x/z,
	 * seconds since, strength) is packed into the vertex colour as an offset from each corner, so
	 * after interpolation every pixel knows where the ripples come from.
	 */
	public static void addQuad(
		Quaternionf rotation, float x, float y, float z, float size, float u0, float u1, float v0, float v1, float fill, int info,
		float impactX, float impactZ, float impactSeconds, float impactStrength
	) {
		impX = impactX;
		impZ = impactZ;
		int b = (int) (Math.clamp(impactSeconds / 3.0F, 0.0F, 1.0F) * 255.0F);
		impB = b;
		impStrength = impactStrength;
		int a = (int) (Math.clamp(fill, 0.0F, 1.0F) * 255.0F);
		int argb = (a << 24) | b;
		int spec = info;
		if (quads * 4 >= col.length) {
			int n = col.length * 2;
			pos = java.util.Arrays.copyOf(pos, n * 3);
			uv = java.util.Arrays.copyOf(uv, n * 2);
			col = java.util.Arrays.copyOf(col, n);
			extra = java.util.Arrays.copyOf(extra, n);
		}
		vertex(rotation, x, y, z, 1.0F, -1.0F, size, u1, v1, argb, spec);
		vertex(rotation, x, y, z, 1.0F, 1.0F, size, u1, v0, argb, spec);
		vertex(rotation, x, y, z, -1.0F, 1.0F, size, u0, v0, argb, spec);
		vertex(rotation, x, y, z, -1.0F, -1.0F, size, u0, v1, argb, spec);
		quads++;
	}

	private static int vi;
	private static float impX;
	private static float impZ;
	private static int impB;
	private static float impStrength;

	private static void vertex(Quaternionf rotation, float x, float y, float z, float nx, float ny, float size, float u, float v, int argb, int spec) {
		int i = quads * 4 + (vi++ & 3);
		SCRATCH.set(nx, ny, 0.0F).rotate(rotation).mul(size).add(x, y, z);
		pos[i * 3] = SCRATCH.x;
		pos[i * 3 + 1] = SCRATCH.y;
		pos[i * 3 + 2] = SCRATCH.z;
		uv[i * 2] = u;
		uv[i * 2 + 1] = v;
		// Offset from this corner to the impact, +-7 blocks mapped to 0..255 (r, g).
		int r = (int) (Math.clamp((impX - SCRATCH.x) / 14.0F + 0.5F, 0.0F, 1.0F) * 255.0F);
		int g = (int) (Math.clamp((impZ - SCRATCH.z) / 14.0F + 0.5F, 0.0F, 1.0F) * 255.0F);
		col[i] = (argb & 0xFF000000) | (r << 16) | (g << 8) | impB;
		extra[i] = spec | ((int) (impStrength * 15.0F) << 9) | ((i & 3) << 20); // corner, so the shader knows where the middle is
	}

	// The camera as the world was drawn with it, saved mid-frame: when a shader pack is on, the water is
	// drawn after the level render has ended and the world's matrices are gone again.
	private static org.joml.Matrix4f capturedModelView;
	private static com.mojang.renderpearl.api.buffers.GpuBufferSlice capturedProjection;
	private static com.mojang.renderpearl.api.buffers.GpuBufferSlice capturedFog;

	/** Remember this frame's world camera (called while the world is being drawn). */
	public static void captureCamera() {
		capturedModelView = RenderSystem.getModelViewMatrixCopy();
		capturedProjection = RenderSystem.getProjectionMatrixBuffer();
		capturedFog = RenderSystem.getShaderFog();
	}

	/** Called right after the world's translucent pass (or after a shader pack's final pass). */
	public static void render() {
		if (failed || quads == 0) {
			return;
		}
		try {
			draw();
		} catch (Throwable t) {
			failed = true;
			LOGGER.error("Puddle reflection shader failed; falling back to simple puddles", t);
		} finally {
			quads = 0;
			capturedModelView = null;
			capturedProjection = null;
			capturedFog = null;
		}
	}

	/** Recent footsteps / landings in water, so their waves can all run at once: x, z, start time (ns), strength. */
	private static final int MAX_IMPACTS = 96;
	private static final double[] IMPACT_X = new double[MAX_IMPACTS];
	private static final double[] IMPACT_Z = new double[MAX_IMPACTS];
	private static final long[] IMPACT_T = new long[MAX_IMPACTS];
	private static final float[] IMPACT_S = new float[MAX_IMPACTS];
	private static int nextImpact;
	private static GpuTexture impactTexture;
	private static GpuTextureView impactView;
	private static java.nio.ByteBuffer impactData;

	private static final java.util.ArrayList<double[]> SCHEDULED = new java.util.ArrayList<>();

	/** A drop that will land in water at (x, z) in a few ticks: ripple it when it gets there. */
	public static void scheduleImpact(double x, double z, float strength, int ticks) {
		if (SCHEDULED.size() < 64) {
			SCHEDULED.add(new double[] {x, z, strength, ticks});
		}
	}

	/** Once per client tick. */
	public static void tick() {
		for (int i = SCHEDULED.size() - 1; i >= 0; i--) {
			double[] d = SCHEDULED.get(i);
			if (--d[3] <= 0) {
				impact(d[0], d[1], (float) d[2]);
				SCHEDULED.remove(i);
			}
		}
	}

	/** Something stepped or landed in water at (x, z): its wave runs alongside any earlier ones. */
	public static void impact(double x, double z, float strength) {
		int i = nextImpact;
		nextImpact = (nextImpact + 1) % MAX_IMPACTS;
		IMPACT_X[i] = x;
		IMPACT_Z[i] = z;
		IMPACT_T[i] = System.nanoTime();
		IMPACT_S[i] = strength;
	}

	private static void uploadImpacts(CommandEncoder encoder, net.minecraft.world.phys.Vec3 cam) {
		var device = RenderSystem.getDevice();
		if (impactTexture == null) {
			impactTexture = device.createTexture("Puddles impacts", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, GpuFormat.RGBA32_FLOAT, MAX_IMPACTS, 2, 1, 1);
			impactView = device.createTextureView(impactTexture);
			impactData = org.lwjgl.system.MemoryUtil.memAlloc(MAX_IMPACTS * 2 * 16);
		}
		long now = System.nanoTime();
		impactData.clear();
		for (int i = 0; i < MAX_IMPACTS; i++) {
			float age = (now - IMPACT_T[i]) / 1.0E9F;
			boolean live = IMPACT_S[i] > 0.0F && age < 20.0F; // waves last ~3 s, wet splash marks ~20 s
			impactData.putFloat((float) (IMPACT_X[i] - cam.x()));
			impactData.putFloat((float) (IMPACT_Z[i] - cam.z()));
			impactData.putFloat(live ? age : 99.0F);
			impactData.putFloat(live ? IMPACT_S[i] : 0.0F);
		}
		// Second row: the player's settings for the shader.
		impactData.putFloat((float) PuddlesConfig.reflectionStrength);
		impactData.putFloat((float) PuddlesConfig.surfaceRipples);
		impactData.putFloat((float) PuddlesConfig.rainRipples);
		impactData.putFloat((float) PuddlesConfig.footstepWaves);
		impactData.putFloat((float) PuddlesConfig.puddleDepth);
		impactData.putFloat(PuddlesConfig.nightLights ? (float) PuddlesConfig.nightLightStrength : 0.0F);
		impactData.putFloat(PuddlesConfig.splashMarks ? (float) PuddlesConfig.splashMarkStrength : 0.0F);
		impactData.putFloat((float) PuddlesConfig.shimmer);
		for (int i = 2; i < MAX_IMPACTS; i++) {
			impactData.putFloat(0.0F).putFloat(0.0F).putFloat(0.0F).putFloat(0.0F);
		}
		impactData.flip();
		encoder.writeToTexture(impactTexture, impactData, 0, 0, 0, 0, MAX_IMPACTS, 2);
	}

	private static void draw() {
		Minecraft mc = Minecraft.getInstance();
		RenderTarget main = mc.gameRenderer.mainRenderTarget();
		GpuTexture mainColor = main.getColorTexture();
		GpuTexture mainDepth = main.getDepthTexture();
		if (mainColor == null || mainDepth == null) {
			return;
		}
		int w = mainColor.getWidth(0);
		int h = mainColor.getHeight(0);
		var device = RenderSystem.getDevice();
		if (colorCopy == null || colorCopy.getWidth(0) != w || colorCopy.getHeight(0) != h) {
			if (colorCopy != null) {
				colorCopyView.close();
				colorCopy.close();
				depthCopyView.close();
				depthCopy.close();
			}
			int usage = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING;
			colorCopy = device.createTexture("Puddles scene copy", usage, mainColor.getFormat(), w, h, 1, 1);
			colorCopyView = device.createTextureView(colorCopy);
			depthCopy = device.createTexture("Puddles depth copy", usage, mainDepth.getFormat(), w, h, 1, 1);
			depthCopyView = device.createTextureView(depthCopy);
		}
		if (buffer == null) {
			buffer = new StagedVertexBuffer(() -> "Puddles water", 1 << 16);
		}

		CommandEncoder encoder = device.createCommandEncoder();
		encoder.copyTextureToTexture(mainColor, colorCopy, 0, 0, 0, 0, 0, w, h);
		encoder.copyTextureToTexture(mainDepth, depthCopy, 0, 0, 0, 0, 0, w, h);
		uploadImpacts(encoder, mc.gameRenderer.mainCamera().position());

		StagedVertexBuffer.Draw drawCall = buffer.appendDraw(DefaultVertexFormat.PARTICLE, PrimitiveTopology.QUADS);
		VertexConsumer builder = buffer.getVertexBuilder(drawCall);
		int vertices = quads * 4;
		for (int i = 0; i < vertices; i++) {
			builder.addVertex(pos[i * 3], pos[i * 3 + 1], pos[i * 3 + 2]).setUv(uv[i * 2], uv[i * 2 + 1]).setColor(col[i]).setUv2(extra[i] & 0xFF, extra[i] >> 8);
		}
		buffer.requestIndexCount(drawCall);
		buffer.upload();
		StagedVertexBuffer.ExecuteInfo info = buffer.getExecuteInfo(drawCall);
		if (info == null) {
			buffer.endFrame();
			return;
		}
		var transforms = RenderSystem.getDynamicUniforms().writeTransform(capturedModelView != null ? capturedModelView : RenderSystem.getModelViewMatrixCopy());
		TextureHandle atlas = mc.getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES);
		try (RenderPass pass = encoder.createRenderPass(
			() -> "Puddle reflections", RenderPassLayouts.COLOR_DEPTH, main.getColorTextureView(), Optional.empty(), main.getDepthTextureView(), OptionalDouble.empty()
		)) {
			RenderSystem.bindDefaultUniforms(pass);
			if (capturedProjection != null) {
				pass.setUniform("Projection", capturedProjection);
			}
			if (capturedFog != null) {
				pass.setUniform("Fog", capturedFog);
			}
			pass.setUniform("DynamicTransforms", transforms);
			for (RenderPipeline p : new RenderPipeline[] {PIPELINE}) {
				pass.setPipeline(RenderSystem.getCompiledPipeline(p, pass.activeSubpass()));
				pass.setUniform("Sampler0", atlas.textureView(), atlas.sampler());
				pass.setUniform("SceneColor", colorCopyView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
				pass.setUniform("SceneDepth", depthCopyView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
				pass.setUniform("Impacts", impactView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
				pass.setVertexBuffer(0, info.vertexBuffer().slice());
				pass.setIndexBuffer(info.indexBuffer(), info.indexType());
				pass.drawIndexed(info.indexCount(), 1, info.firstIndex(), info.baseVertex(), 0);
			}
		}
		buffer.endFrame();
		if (!announced) {
			announced = true;
			LOGGER.info("Puddle reflection shader running ({} water quads)", quads);
		}
	}

	private static boolean announced;
}
