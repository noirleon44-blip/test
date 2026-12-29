package de.nachbarschaft.cb;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.vosk.Model;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CommandBlockMod implements ModInitializer {
    static final Logger LOG = LoggerFactory.getLogger("commandblockvoice");
    static volatile MinecraftServer server;
    static volatile Model model;
    private static JsonArray commands = new JsonArray();
    private int ticks;

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(this::start);
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
            server = null;
            VoiceListener.clear();
        });
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            if (++ticks % 5 == 0) VoiceListener.tick(s);
        });
        UseBlockCallback.EVENT.register((player, world, hand, hit) ->
                isSpecial(player.getItemInHand(hand)) ? InteractionResult.FAIL : InteractionResult.PASS);
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> dispatcher.register(
                Commands.literal("commandblock")
                        .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(c -> give(c.getSource().getPlayerOrException()))
                        .then(Commands.argument("spieler", EntityArgument.player())
                                .executes(c -> give(EntityArgument.getPlayer(c, "spieler"))))));
    }

    private void start(MinecraftServer started) {
        try {
            Path dir = FabricLoader.getInstance().getConfigDir().resolve("commandblock");
            Files.createDirectories(dir);
            Path file = dir.resolve("befehle.json");
            if (!Files.exists(file)) {
                try (InputStream in = CommandBlockMod.class.getResourceAsStream("/befehle.json")) {
                    Files.copy(in, file);
                }
            }
            commands = JsonParser.parseString(Files.readString(file)).getAsJsonArray();
            if (!Files.isDirectory(dir.resolve("model"))) {
                LOG.error("Sprachmodell fehlt: {}", dir.resolve("model"));
                return;
            }
            model = new Model(dir.resolve("model").toString());
            server = started;
        } catch (Exception e) {
            LOG.error("Command Block konnte nicht starten", e);
        }
    }

    private static int give(ServerPlayer player) {
        ItemStack item = new ItemStack(Items.COMMAND_BLOCK);
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("commandblock", true);
        item.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        item.set(DataComponents.CUSTOM_NAME, Component.literal("Command Block der Macht"));
        item.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("In die Hand nehmen und sprechen"))));
        item.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        player.getInventory().add(item);
        return 1;
    }

    static boolean isSpecial(ItemStack item) {
        return item.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag().getBooleanOr("commandblock", false);
    }

    static void run(ServerPlayer player, String heard) {
        if (!isSpecial(player.getMainHandItem())) return;
        String text = Numbers.replace(heard);
        for (JsonElement element : commands) {
            JsonObject entry = element.getAsJsonObject();
            Matcher m = Pattern.compile(entry.get("satz").getAsString()).matcher(text);
            if (!m.matches()) continue;
            String command = entry.get("befehl").getAsString().replace("{name}", player.getScoreboardName());
            for (int i = 1; i <= m.groupCount(); i++) {
                if (m.group(i) != null) command = command.replace("$" + i, m.group(i));
            }
            MinecraftServer s = server;
            s.getCommands().performPrefixedCommand(s.createCommandSourceStack(), command);
            player.displayClientMessage(Component.literal("✔ " + heard), true);
            return;
        }
        player.displayClientMessage(Component.literal("Nicht verstanden: " + heard), true);
    }
}
