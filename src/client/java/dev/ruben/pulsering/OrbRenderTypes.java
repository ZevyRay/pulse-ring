package dev.ruben.pulsering;

import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;

import java.util.Optional;

import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;

import net.fabricmc.loader.api.FabricLoader;

final class OrbRenderTypes {
	/**
	 * Solid dots. They write depth and are drawn with the solid geometry, so water and clouds behind the orb, which are
	 * drawn later, stay behind it.
	 */
	private static final RenderPipeline SOLID_PIPELINE = RenderPipelines.register(RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
			.withLocation(Identifier.fromNamespaceAndPath("pulsering", "pipeline/solid_dots"))
			.withColorTargetState(ColorTargetState.DEFAULT)
			.withDepthStencilState(Optional.of(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true)))
			.withCull(false)
			.build());

	static final RenderType SOLID = RenderType.create("pulsering_solid_dots", RenderSetup.builder(SOLID_PIPELINE).createRenderSetup());
	/** For the glow, and for dots when the opacity is below 1. */
	static final RenderType SEE_THROUGH = RenderTypes.debugFilledBox();

	private OrbRenderTypes() { }

	/** Creates the pipeline, and tells Iris (if installed) how shader packs should draw it. */
	static void init() {
		if (!FabricLoader.getInstance().isModLoaded("iris")) return;

		try {
			Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
			Class<?> program = Class.forName("net.irisshaders.iris.api.v0.IrisProgram");
			Object basic = program.getField("BASIC").get(null);
			api.getMethod("assignPipeline", RenderPipeline.class, program).invoke(api.getMethod("getInstance").invoke(null), SOLID_PIPELINE, basic);
		} catch (ReflectiveOperationException | LinkageError e) {
			System.err.println("[Pulse Ring] Could not register with Iris: " + e);
		}
	}
}
