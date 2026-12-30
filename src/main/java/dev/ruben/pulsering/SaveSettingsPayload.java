package dev.ruben.pulsering;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client to server: the player closed the menu of this projector. */
public record SaveSettingsPayload(BlockPos pos, String settings) implements CustomPacketPayload {
	static final int MAX_LENGTH = 2000;
	public static final CustomPacketPayload.Type<SaveSettingsPayload> TYPE = new CustomPacketPayload.Type<>(PulseRing.id("save_settings"));
	public static final StreamCodec<RegistryFriendlyByteBuf, SaveSettingsPayload> CODEC = StreamCodec.composite(
			BlockPos.STREAM_CODEC, SaveSettingsPayload::pos,
			ByteBufCodecs.STRING_UTF8, SaveSettingsPayload::settings,
			SaveSettingsPayload::new);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
