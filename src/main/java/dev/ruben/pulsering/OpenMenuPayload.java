package dev.ruben.pulsering;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server to client: open the menu of this projector or orb (after /pulsering edit). */
public record OpenMenuPayload(BlockPos pos) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<OpenMenuPayload> TYPE = new CustomPacketPayload.Type<>(PulseRing.id("open_menu"));
	public static final StreamCodec<RegistryFriendlyByteBuf, OpenMenuPayload> CODEC = StreamCodec.composite(
			BlockPos.STREAM_CODEC, OpenMenuPayload::pos, OpenMenuPayload::new);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
