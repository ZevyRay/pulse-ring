package dev.ruben.pulsering;

import java.util.function.Function;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;

public final class PulseRing implements ModInitializer {
	private static final int SEARCH = 24;

	/** The craftable block. */
	public static final Block PROJECTOR = block("projector", ProjectorBlock::new, BlockBehaviour.Properties.of()
			.strength(2.5f, 6).sound(SoundType.METAL).lightLevel(state -> 7));
	/** An invisible block that holds an orb made with /pulsering spawn. */
	public static final Block FREE_ORB = block("free_orb", FreeOrbBlock::new, BlockBehaviour.Properties.of()
			.strength(-1, 3_600_000).noCollision().noOcclusion().noLootTable());

	public static final Item PROJECTOR_ITEM = projectorItem();

	public static final BlockEntityType<ProjectorBlockEntity> PROJECTOR_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE,
			id("projector"), FabricBlockEntityTypeBuilder.<ProjectorBlockEntity>create(ProjectorBlockEntity::new, PROJECTOR, FREE_ORB).build());

	static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath("pulsering", path);
	}

	private static Block block(String name, Function<BlockBehaviour.Properties, Block> factory, BlockBehaviour.Properties properties) {
		ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id(name));
		return Registry.register(BuiltInRegistries.BLOCK, key, factory.apply(properties.setId(key)));
	}

	private static Item projectorItem() {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id("projector"));
		return Registry.register(BuiltInRegistries.ITEM, key,
				new BlockItem(PROJECTOR, new Item.Properties().useBlockDescriptionPrefix().setId(key)));
	}

	@Override
	public void onInitialize() {
		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(tab -> tab.accept(PROJECTOR_ITEM));

		PayloadTypeRegistry.serverboundPlay().register(SaveSettingsPayload.TYPE, SaveSettingsPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(OpenMenuPayload.TYPE, OpenMenuPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(SaveSettingsPayload.TYPE, (payload, context) -> saveSettings(context.player(), payload));

		CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> dispatcher.register(Commands.literal("pulsering")
				.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
				.then(Commands.literal("spawn")
						.executes(c -> spawn(c.getSource(), inFrontOf(c.getSource())))
						.then(Commands.argument("pos", BlockPosArgument.blockPos())
								.executes(c -> spawn(c.getSource(), BlockPosArgument.getLoadedBlockPos(c, "pos")))))
				.then(Commands.literal("edit").executes(c -> edit(c.getSource())))
				.then(Commands.literal("remove").executes(c -> remove(c.getSource())))));
	}

	/** The client may ask for anything, so check that this player can really change this block. */
	private static void saveSettings(ServerPlayer player, SaveSettingsPayload payload) {
		if (payload.settings().length() > SaveSettingsPayload.MAX_LENGTH || !player.getAbilities().mayBuild) return;
		boolean operator = Commands.LEVEL_GAMEMASTERS.check(player.permissions());
		double reach = operator ? 2 * SEARCH : 12;
		if (player.position().distanceTo(Vec3.atCenterOf(payload.pos())) > reach || !player.level().isLoaded(payload.pos())) return;

		if (player.level().getBlockEntity(payload.pos()) instanceof ProjectorBlockEntity projector && (operator || !projector.isFree())) {
			projector.change(payload.settings());
		}
	}

	private static BlockPos inFrontOf(CommandSourceStack source) {
		ServerPlayer player = source.getPlayer();
		return BlockPos.containing(player == null ? source.getPosition() : player.getEyePosition().add(player.getLookAngle().scale(3)));
	}

	private static int spawn(CommandSourceStack source, BlockPos pos) {
		ServerLevel level = source.getLevel();

		if (!level.getBlockState(pos).isAir() || !level.setBlockAndUpdate(pos, FREE_ORB.defaultBlockState())) {
			source.sendFailure(Component.translatable("pulsering.command.blocked"));
			return 0;
		}

		if (source.getPlayer() != null && level.getBlockEntity(pos) instanceof ProjectorBlockEntity orb) {
			// Turn the ring towards the player.
			orb.change("rotation=" + ((source.getPlayer().getYRot() % 360) + 360) % 360);
		}

		source.sendSuccess(() -> Component.translatable("pulsering.command.spawned"), true);
		return 1;
	}

	private static int edit(CommandSourceStack source) {
		ProjectorBlockEntity nearest = nearest(source, false);

		if (nearest == null || source.getPlayer() == null) {
			source.sendFailure(Component.translatable("pulsering.command.none"));
			return 0;
		}

		ServerPlayNetworking.send(source.getPlayer(), new OpenMenuPayload(nearest.getBlockPos()));
		return 1;
	}

	private static int remove(CommandSourceStack source) {
		ProjectorBlockEntity nearest = nearest(source, true);

		if (nearest == null) {
			source.sendFailure(Component.translatable("pulsering.command.none"));
			return 0;
		}

		source.getLevel().removeBlock(nearest.getBlockPos(), false);
		source.sendSuccess(() -> Component.translatable("pulsering.command.removed"), true);
		return 1;
	}

	private static ProjectorBlockEntity nearest(CommandSourceStack source, boolean onlyFree) {
		ServerLevel level = source.getLevel();
		BlockPos centre = BlockPos.containing(source.getPosition());
		ProjectorBlockEntity best = null;
		double bestDistance = Double.MAX_VALUE;

		for (BlockPos pos : BlockPos.betweenClosed(centre.offset(-SEARCH, -SEARCH, -SEARCH), centre.offset(SEARCH, SEARCH, SEARCH))) {
			Block block = level.getBlockState(pos).getBlock();
			if (block != FREE_ORB && (onlyFree || block != PROJECTOR)) continue;
			double distance = source.getPosition().distanceTo(Vec3.atCenterOf(pos));

			if (distance < bestDistance && level.getBlockEntity(pos) instanceof ProjectorBlockEntity found) {
				best = found;
				bestDistance = distance;
			}
		}

		return best;
	}
}
