package com.frameflags.unstablepvppractice;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Client/server messages. The server owns the session; the client only displays it. */
public final class PracticeNetworking {
    private PracticeNetworking() {
    }

    /** Sent by the level-select screen after the player picks a level and a kit. */
    public record StartLevelPayload(int levelId, int mapId, String kitId) implements CustomPayload {
        public static final Id<StartLevelPayload> ID =
                new Id<>(Identifier.of(UnstablePVPPractice.MOD_ID, "start_level"));
        public static final PacketCodec<PacketByteBuf, StartLevelPayload> CODEC =
                PacketCodec.of(StartLevelPayload::write, StartLevelPayload::read);

        private static StartLevelPayload read(PacketByteBuf buf) {
            return new StartLevelPayload(buf.readInt(), buf.readInt(), buf.readString(64));
        }

        private void write(PacketByteBuf buf) {
            buf.writeInt(levelId);
            buf.writeInt(mapId);
            buf.writeString(kitId);
        }

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Sent when every tracked soldier is dead. */
    public record WinPayload(int levelId, int mapId, String kitId, int ticks) implements CustomPayload {
        public static final Id<WinPayload> ID =
                new Id<>(Identifier.of(UnstablePVPPractice.MOD_ID, "win"));
        public static final PacketCodec<PacketByteBuf, WinPayload> CODEC =
                PacketCodec.of(WinPayload::write, WinPayload::read);

        private static WinPayload read(PacketByteBuf buf) {
            return new WinPayload(buf.readInt(), buf.readInt(), buf.readString(64), buf.readInt());
        }

        private void write(PacketByteBuf buf) {
            buf.writeInt(levelId);
            buf.writeInt(mapId);
            buf.writeString(kitId);
            buf.writeInt(ticks);
        }

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    public static void register() {
        PayloadTypeRegistry.playC2S().register(StartLevelPayload.ID, StartLevelPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(WinPayload.ID, WinPayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(StartLevelPayload.ID, (payload, context) ->
                context.server().execute(() ->
                        PracticeSession.start(context.player(), payload.levelId(), payload.mapId(), payload.kitId())));
    }
}
