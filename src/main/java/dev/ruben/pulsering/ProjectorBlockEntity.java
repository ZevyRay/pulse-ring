package dev.ruben.pulsering;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** Keeps the settings of one orb, saves them in the world and shares them with every player nearby. */
public final class ProjectorBlockEntity extends BlockEntity {
	public final Settings settings;

	public ProjectorBlockEntity(BlockPos pos, BlockState state) {
		super(PulseRing.PROJECTOR_ENTITY, pos, state);
		settings = new Settings(isFree() ? 0 : 2);
	}

	/** True for an orb without a visible projector. */
	public boolean isFree() {
		return getBlockState().getBlock() == PulseRing.FREE_ORB;
	}

	/** Server side: takes over new settings, saves them and tells the players. */
	void change(String text) {
		settings.load(text);
		setChanged();
		if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		output.putString("settings", settings.save());
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		settings.load(input.getStringOr("settings", ""));
	}

	@Override
	public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
		return saveWithoutMetadata(registries);
	}

	@Override
	public Packet<ClientGamePacketListener> getUpdatePacket() {
		return ClientboundBlockEntityDataPacket.create(this);
	}
}
