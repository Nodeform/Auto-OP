package com.example.selfop;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.PlayerManager;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * SelfOp - lets a whitelisted set of players op/deop themselves at any time,
 * even while currently deopped, via /selfop.
 *
 * Whitelist is stored in config/selfop.json as a list of player names or UUIDs.
 * Edit that file (or use /selfop-add, see below) to control who can use the command.
 */
public class SelfOpMod implements ModInitializer {
	public static final String MOD_ID = "selfop";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static Path configPath;
	private static SelfOpConfig config;

	@Override
	public void onInitialize() {
		configPath = FabricLoader.getInstance().getConfigDir().resolve("selfop.json");
		config = loadConfig();

		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
			dispatcher.register(
				CommandManager.literal("selfop")
					// No .requires(...) permission check on purpose: this must work
					// even when the caller is currently deopped. Access control is
					// handled manually inside the command via the whitelist file.
					.executes(SelfOpMod::toggleSelf)
			);

			// Convenience command for an already-op'd admin to add/remove names
			// from the whitelist without hand-editing the JSON file.
			dispatcher.register(
				CommandManager.literal("selfop-admin")
					.requires(source -> source.hasPermissionLevel(4))
					.then(CommandManager.literal("add")
						.then(CommandManager.argument("player", com.mojang.brigadier.arguments.StringArgumentType.word())
							.executes(ctx -> addToWhitelist(ctx))))
					.then(CommandManager.literal("remove")
						.then(CommandManager.argument("player", com.mojang.brigadier.arguments.StringArgumentType.word())
							.executes(ctx -> removeFromWhitelist(ctx))))
					.then(CommandManager.literal("list")
						.executes(ctx -> listWhitelist(ctx)))
			);
		});

		LOGGER.info("[SelfOp] Loaded. Whitelisted players: {}", config.whitelistedNames);
	}

	private static int toggleSelf(CommandContext<ServerCommandSource> ctx) {
		ServerCommandSource source = ctx.getSource();
		ServerPlayerEntity player = source.getPlayer();

		if (player == null) {
			source.sendError(Text.literal("Only players can use /selfop (not console)."));
			return 0;
		}

		String name = player.getGameProfile().getName();
		UUID uuid = player.getGameProfile().getId();

		boolean allowed = config.whitelistedNames.stream().anyMatch(n -> n.equalsIgnoreCase(name))
				|| config.whitelistedUuids.contains(uuid.toString());

		if (!allowed) {
			source.sendError(Text.literal("You are not whitelisted to use /selfop."));
			LOGGER.warn("[SelfOp] {} attempted to use /selfop but is not whitelisted.", name);
			return 0;
		}

		PlayerManager playerManager = source.getServer().getPlayerManager();
		GameProfile profile = player.getGameProfile();

		if (playerManager.isOperator(profile)) {
			playerManager.getOpList().remove(profile);
			source.sendFeedback(() -> Text.literal("You have been de-opped."), false);
			LOGGER.info("[SelfOp] {} de-opped themselves.", name);
		} else {
			playerManager.getOpList().add(new net.minecraft.server.OperatorEntry(
					profile, source.getServer().getOpPermissionLevel(), false));
			source.sendFeedback(() -> Text.literal("You have been opped."), false);
			LOGGER.info("[SelfOp] {} opped themselves.", name);
		}

		// Refresh the player's command tree / permissions client-side.
		playerManager.sendCommandTree(player);
		return 1;
	}

	private static int addToWhitelist(CommandContext<ServerCommandSource> ctx) {
		String name = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "player");
		config.whitelistedNames.add(name);
		saveConfig();
		ctx.getSource().sendFeedback(() -> Text.literal("Added " + name + " to the /selfop whitelist."), true);
		return 1;
	}

	private static int removeFromWhitelist(CommandContext<ServerCommandSource> ctx) {
		String name = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "player");
		config.whitelistedNames.removeIf(n -> n.equalsIgnoreCase(name));
		saveConfig();
		ctx.getSource().sendFeedback(() -> Text.literal("Removed " + name + " from the /selfop whitelist."), true);
		return 1;
	}

	private static int listWhitelist(CommandContext<ServerCommandSource> ctx) {
		ctx.getSource().sendFeedback(() -> Text.literal("Whitelisted: " + String.join(", ", config.whitelistedNames)), false);
		return 1;
	}

	private static SelfOpConfig loadConfig() {
		try {
			if (Files.exists(configPath)) {
				try (Reader reader = Files.newBufferedReader(configPath, StandardCharsets.UTF_8)) {
					SelfOpConfig loaded = GSON.fromJson(reader, SelfOpConfig.class);
					if (loaded != null) {
						if (loaded.whitelistedNames == null) loaded.whitelistedNames = new HashSet<>();
						if (loaded.whitelistedUuids == null) loaded.whitelistedUuids = new HashSet<>();
						return loaded;
					}
				}
			}
		} catch (IOException e) {
			LOGGER.error("[SelfOp] Failed to load config, creating a new one.", e);
		}

		// Default config: put your own Minecraft username here on first run,
		// or use /selfop-admin add <name> once, or edit config/selfop.json directly.
		SelfOpConfig def = new SelfOpConfig();
		def.whitelistedNames = new HashSet<>();
		def.whitelistedNames.add("PUT_YOUR_USERNAME_HERE");
		def.whitelistedUuids = new HashSet<>();
		saveConfigInternal(def);
		return def;
	}

	private static void saveConfig() {
		saveConfigInternal(config);
	}

	private static void saveConfigInternal(SelfOpConfig cfg) {
		try {
			Files.createDirectories(configPath.getParent());
			try (Writer writer = Files.newBufferedWriter(configPath, StandardCharsets.UTF_8)) {
				GSON.toJson(cfg, writer);
			}
		} catch (IOException e) {
			LOGGER.error("[SelfOp] Failed to save config.", e);
		}
	}

	private static class SelfOpConfig {
		Set<String> whitelistedNames = new HashSet<>();
		Set<String> whitelistedUuids = new HashSet<>();
	}
}
