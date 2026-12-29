package de.nachbarschaft.cb;

import com.google.gson.JsonParser;
import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.opus.OpusDecoder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.vosk.Recognizer;

import java.util.*;
import java.util.concurrent.*;

public final class VoiceListener implements VoicechatPlugin {
    private static final int MAX_SAMPLES = 16000 * 8; // hoechstens 8 Sekunden

    private static final class Speech {
        final OpusDecoder decoder;
        final short[] samples = new short[MAX_SAMPLES];
        int length;
        long last;
        Speech(OpusDecoder decoder) { this.decoder = decoder; }
    }

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "commandblock-voice");
        t.setDaemon(true);
        return t;
    });
    private static final Set<UUID> HOLDERS = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, Speech> SPEECHES = new ConcurrentHashMap<>();
    private static volatile VoicechatApi api;

    @Override public String getPluginId() { return "commandblockvoice"; }
    @Override public void initialize(VoicechatApi api) { VoiceListener.api = api; }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(MicrophonePacketEvent.class, this::onMic);
    }

    // Laeuft im Voice-Chat-Thread: hier keine Bukkit-Aufrufe
    private void onMic(MicrophonePacketEvent event) {
        VoicechatConnection connection = event.getSenderConnection();
        if (connection == null) return;
        UUID id = connection.getPlayer().getUuid();
        if (!HOLDERS.contains(id)) return;
        byte[] data = event.getPacket().getOpusEncodedData();
        if (data.length == 0) return;
        Speech speech = SPEECHES.computeIfAbsent(id, k -> new Speech(api.createDecoder()));
        synchronized (speech) {
            if (speech.decoder.isClosed()) return;
            short[] pcm = speech.decoder.decode(data);
            // 48 kHz auf 16 kHz fuer Vosk
            for (int i = 0; i + 2 < pcm.length && speech.length < MAX_SAMPLES; i += 3) {
                speech.samples[speech.length++] = (short) ((pcm[i] + pcm[i + 1] + pcm[i + 2]) / 3);
            }
            speech.last = System.currentTimeMillis();
        }
    }

    // Laeuft im Server-Thread
    static void tick(MinecraftServer server) {
        HOLDERS.clear();
        if (CommandBlockMod.server == null) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (CommandBlockMod.isSpecial(p.getMainHandItem())) HOLDERS.add(p.getUUID());
        }
        long now = System.currentTimeMillis();
        SPEECHES.forEach((id, speech) -> {
            synchronized (speech) {
                if (now - speech.last < 700) return;
                SPEECHES.remove(id);
                speech.decoder.close();
            }
            WORKER.submit(() -> recognize(server, id, speech));
        });
    }

    private static void recognize(MinecraftServer server, UUID id, Speech speech) {
        try (Recognizer recognizer = new Recognizer(CommandBlockMod.model, 16000)) {
            recognizer.acceptWaveForm(speech.samples, speech.length);
            String text = JsonParser.parseString(recognizer.getFinalResult())
                    .getAsJsonObject().get("text").getAsString();
            if (text.isBlank()) return;
            server.execute(() -> {
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                if (p != null) CommandBlockMod.run(p, text);
            });
        } catch (Exception e) {
            CommandBlockMod.LOG.warn("Spracherkennung fehlgeschlagen", e);
        }
    }

    static void clear() {
        HOLDERS.clear();
        SPEECHES.values().forEach(s -> {
            synchronized (s) { s.decoder.close(); }
        });
        SPEECHES.clear();
    }
}
