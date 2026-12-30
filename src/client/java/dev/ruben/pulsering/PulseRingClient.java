package dev.ruben.pulsering;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.joml.Vector3f;

import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientBlockEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.loader.api.FabricLoader;

public final class PulseRingClient implements ClientModInitializer {
	private static final double VIEW_DISTANCE = 128;
	/** Every orb is tens of thousands of dots, so only the nearest ones are drawn. */
	private static final int MAX_ORBS = 8;

	private record Visible(ProjectorBlockEntity projector, OrbShape shape, float dx, float dy, float dz, float distance) { }

	private final SystemAudio audio = new SystemAudio();
	/** Every projector in the loaded part of the world. Only used on the client thread. */
	private final Map<ProjectorBlockEntity, OrbShape> orbs = new IdentityHashMap<>();
	private boolean listening;
	private long lastFrame = System.nanoTime();

	@Override
	public void onInitializeClient() {
		OrbRenderTypes.init();
		Clipboard clipboard = new Clipboard(FabricLoader.getInstance().getConfigDir().resolve("pulsering.properties"));
		ProjectorBlock.menuOpener = projector -> openMenu(projector, clipboard);

		ClientPlayNetworking.registerGlobalReceiver(OpenMenuPayload.TYPE, (payload, context) -> {
			Minecraft client = context.client();
			if (client.level != null && client.level.getBlockEntity(payload.pos()) instanceof ProjectorBlockEntity projector) {
				openMenu(projector, clipboard);
			}
		});

		ClientBlockEntityEvents.BLOCK_ENTITY_LOAD.register((entity, level) -> {
			if (entity instanceof ProjectorBlockEntity projector) orbs.put(projector, new OrbShape(projector.settings));
		});
		ClientBlockEntityEvents.BLOCK_ENTITY_UNLOAD.register((entity, level) -> {
			if (entity instanceof ProjectorBlockEntity projector) orbs.remove(projector);
		});

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			orbs.keySet().removeIf(projector -> projector.isRemoved() || projector.getLevel() != client.level);
			// Only listen to the sound card while there is something to show.
			if (listening == orbs.isEmpty()) {
				listening = !listening;
				if (listening) audio.start();
				else audio.stop();
			}
		});

		LevelRenderEvents.COLLECT_SUBMITS.register(this::render);
	}

	private void openMenu(ProjectorBlockEntity projector, Clipboard clipboard) {
		Minecraft client = Minecraft.getInstance();
		client.execute(() -> client.gui.setScreen(new SettingsScreen(projector, clipboard, audio)));
	}

	private void render(LevelRenderContext context) {
		long now = System.nanoTime();
		float seconds = (now - lastFrame) / 1e9f;
		lastFrame = now;
		if (orbs.isEmpty()) return;

		Vec3 camera = context.levelState().cameraRenderState.pos;
		List<Visible> visible = new ArrayList<>();

		orbs.forEach((projector, shape) -> {
			Settings settings = projector.settings;
			float dx = (float) (projector.getBlockPos().getX() + 0.5 + settings.offsetX.get() - camera.x);
			float dy = (float) (projector.getBlockPos().getY() + 0.5 + settings.offsetY.get() - camera.y);
			float dz = (float) (projector.getBlockPos().getZ() + 0.5 + settings.offsetZ.get() - camera.z);
			float distance = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
			if (distance < VIEW_DISTANCE && distance > 0.01f) visible.add(new Visible(projector, shape, dx, dy, dz, distance));
		});

		visible.sort(Comparator.comparingDouble(Visible::distance));
		SpectrumAnalyzer.Frame frame = audio.frame();

		for (Visible orb : visible.subList(0, Math.min(MAX_ORBS, visible.size()))) {
			orb.shape().update(frame, seconds, -orb.dx() / orb.distance(), -orb.dy() / orb.distance(), -orb.dz() / orb.distance());
			draw(context, orb);
		}
	}

	private static void draw(LevelRenderContext context, Visible orb) {
		Settings settings = orb.projector().settings;
		OrbShape shape = orb.shape();
		float dx = orb.dx(), dy = orb.dy(), dz = orb.dz();

		// The square dots always face the camera, except on a fixed ring, where they lie in the ring.
		Vector3f front = new Vector3f(-dx, -dy, -dz);

		if (!settings.ball && !settings.facePlayer) {
			ringFront(orb.projector(), front);
			// Always build the side that is towards the camera, so the ring is visible from both sides.
			if (front.x * dx + front.z * dz > 0) front.negate();
		} else if (dx * dx + dz * dz < 1e-4f) {
			front.set(0.01f, -dy, 0); // Straight above or below: keep a usable direction.
		}

		front.normalize();
		Vector3f right = new Vector3f(0, 1, 0).cross(front).normalize();
		Vector3f up = new Vector3f(front).cross(right);
		float size = settings.size.get();
		boolean ball = settings.ball;

		PoseStack poseStack = context.poseStack();
		poseStack.pushPose();
		poseStack.translate(dx, dy, dz);
		context.submitNodeCollector().submitCustomGeometry(poseStack,
				settings.opacity.get() < 0.999f ? OrbRenderTypes.SEE_THROUGH : OrbRenderTypes.SOLID,
				(pose, buffer) -> shape.dots(squares(pose, buffer, right, up, front, size, ball)));

		if (settings.glow.get() > 0) {
			context.submitNodeCollector().submitCustomGeometry(poseStack, OrbRenderTypes.SEE_THROUGH,
					(pose, buffer) -> shape.glow(squares(pose, buffer, right, up, front, size, ball)));
		}

		poseStack.popPose();
	}

	/** The way the front of the projector points, turned by the rotation setting. */
	private static void ringFront(ProjectorBlockEntity projector, Vector3f front) {
		Direction facing = projector.isFree() ? Direction.NORTH : projector.getBlockState().getValue(ProjectorBlock.FACING);
		double angle = Math.toRadians(projector.settings.rotation.get());
		float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
		front.set(facing.getStepX() * cos - facing.getStepZ() * sin, 0, facing.getStepX() * sin + facing.getStepZ() * cos);
	}

	/** Turns dots into squares. A ring dot is placed along right/up/front, a ball dot along the world axes. */
	private static OrbShape.Output squares(PoseStack.Pose pose, VertexConsumer buffer, Vector3f right, Vector3f up, Vector3f front,
			float size, boolean ball) {
		return (x, y, z, half, argb) -> {
			float cx = size * (ball ? x : right.x * x + up.x * y + front.x * z);
			float cy = size * (ball ? y : right.y * x + up.y * y + front.y * z);
			float cz = size * (ball ? z : right.z * x + up.z * y + front.z * z);
			float h = size * half;
			float ax = (right.x + up.x) * h, ay = (right.y + up.y) * h, az = (right.z + up.z) * h;
			float bx = (right.x - up.x) * h, by = (right.y - up.y) * h, bz = (right.z - up.z) * h;
			buffer.addVertex(pose, cx - ax, cy - ay, cz - az).setColor(argb);
			buffer.addVertex(pose, cx + bx, cy + by, cz + bz).setColor(argb);
			buffer.addVertex(pose, cx + ax, cy + ay, cz + az).setColor(argb);
			buffer.addVertex(pose, cx - bx, cy - by, cz - bz).setColor(argb);
		};
	}
}
