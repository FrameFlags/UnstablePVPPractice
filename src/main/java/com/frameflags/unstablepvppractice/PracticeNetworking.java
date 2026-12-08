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

    private static Identifier id(String path) {
        return Identifier.of(UnstablePVPPractice.MOD_ID, path);
    }

    /** Sent when the player confirms arena, kit and bot count. */
    public record StartMatchPayload(String arenaId, String kitId, int botCount) implements CustomPayload {
        public static final Id<StartMatchPayload> ID = new Id<>(id("start_match"));
        public static final PacketCodec<PacketByteBuf, StartMatchPayload> CODEC =
                PacketCodec.of(StartMatchPayload::write, StartMatchPayload::read);

        private static StartMatchPayload read(PacketByteBuf buf) {
            return new StartMatchPayload(buf.readString(64), buf.readString(64), buf.readInt());
        }

        private void write(PacketByteBuf buf) {
            buf.writeString(arenaId);
            buf.writeString(kitId);
            buf.writeInt(botCount);
        }

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Pause (true) or resume (false) the sender's match. */
    public record PauseMatchPayload(boolean paused) implements CustomPayload {
        public static final Id<PauseMatchPayload> ID = new Id<>(id("pause_match"));
        public static final PacketCodec<PacketByteBuf, PauseMatchPayload> CODEC =
                PacketCodec.of(PauseMatchPayload::write, PauseMatchPayload::read);

        private static PauseMatchPayload read(PacketByteBuf buf) {
            return new PauseMatchPayload(buf.readBoolean());
        }

        private void write(PacketByteBuf buf) {
            buf.writeBoolean(paused);
        }

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Ends the sender's match and restores their original inventory. */
    public record StopMatchPayload() implements CustomPayload {
        public static final Id<StopMatchPayload> ID = new Id<>(id("stop_match"));
        public static final PacketCodec<PacketByteBuf, StopMatchPayload> CODEC =
                PacketCodec.of((StopMatchPayload value, PacketByteBuf buf) -> {
                }, buf -> new StopMatchPayload());

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Server -> client match state for the P menu. */
    public record StatusPayload(boolean active, boolean paused, String arenaId, String kitId,
                                int alive, int total, int defeated, int ticks) implements CustomPayload {
        public static final Id<StatusPayload> ID = new Id<>(id("status"));
        public static final PacketCodec<PacketByteBuf, StatusPayload> CODEC =
                PacketCodec.of(StatusPayload::write, StatusPayload::read);

        private static StatusPayload read(PacketByteBuf buf) {
            return new StatusPayload(buf.readBoolean(), buf.readBoolean(), buf.readString(64),
                    buf.readString(64), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt());
        }

        private void write(PacketByteBuf buf) {
            buf.writeBoolean(active);
            buf.writeBoolean(paused);
            buf.writeString(arenaId);
            buf.writeString(kitId);
            buf.writeInt(alive);
            buf.writeInt(total);
            buf.writeInt(defeated);
            buf.writeInt(ticks);
        }

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Sent when every opponent is defeated. */
    public record WinPayload(String arenaId, String kitId, int ticks, int bots) implements CustomPayload {
        public static final Id<WinPayload> ID = new Id<>(id("win"));
        public static final PacketCodec<PacketByteBuf, WinPayload> CODEC =
                PacketCodec.of(WinPayload::write, WinPayload::read);

        private static WinPayload read(PacketByteBuf buf) {
            return new WinPayload(buf.readString(64), buf.readString(64), buf.readInt(), buf.readInt());
        }

        private void write(PacketByteBuf buf) {
            buf.writeString(arenaId);
            buf.writeString(kitId);
            buf.writeInt(ticks);
            buf.writeInt(bots);
        }

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    /** Sent when the player dies during a match. */
    public record DefeatPayload(String arenaId, String kitId, int ticks) implements CustomPayload {
        public static final Id<DefeatPayload> ID = new Id<>(id("defeat"));
        public static final PacketCodec<PacketByteBuf, DefeatPayload> CODEC =
                PacketCodec.of(DefeatPayload::write, DefeatPayload::read);

        private static DefeatPayload read(PacketByteBuf buf) {
            return new DefeatPayload(buf.readString(64), buf.readString(64), buf.readInt());
        }

        private void write(PacketByteBuf buf) {
            buf.writeString(arenaId);
            buf.writeString(kitId);
            buf.writeInt(ticks);
        }

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    public static void register() {
        PayloadTypeRegistry.playC2S().register(StartMatchPayload.ID, StartMatchPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(PauseMatchPayload.ID, PauseMatchPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(StopMatchPayload.ID, StopMatchPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(StatusPayload.ID, StatusPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(WinPayload.ID, WinPayload.CODEC);
        PayloadTypeRegistry.playS2C().register(DefeatPayload.ID, DefeatPayload.CODEC);

        ServerPlayNetworking.registerGlobalReceiver(StartMatchPayload.ID, (payload, context) ->
                context.server().execute(() -> PracticeSession.start(
                        context.player(), payload.arenaId(), payload.kitId(), payload.botCount())));
        ServerPlayNetworking.registerGlobalReceiver(PauseMatchPayload.ID, (payload, context) ->
                context.server().execute(() -> PracticeSession.setPaused(
                        context.player(), payload.paused())));
        ServerPlayNetworking.registerGlobalReceiver(StopMatchPayload.ID, (payload, context) ->
                context.server().execute(() -> PracticeSession.stop(context.player(), true)));
    }
}
