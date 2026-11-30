package dev.riversandroots;

import static net.minecraft.server.command.CommandManager.literal;

import dev.riversandroots.journal.RiverJournal;
import dev.riversandroots.watershed.WatershedManager;
import java.util.Locale;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;

public final class RiverCommands {
    private RiverCommands() {}

    public static void register() {
        CommandRegistrationCallback.EVENT.register(
                (dispatcher, registryAccess, environment) -> dispatcher.register(literal("riversandroots")
                        .executes(context -> inspect(context.getSource()))
                        .then(dev.riversandroots.performance.AiPerformanceCommands.commands())
                        .then(literal("journal").executes(context -> {
                            RiverJournal.openJournal(context.getSource().getPlayerOrThrow());
                            return 1;
                        }))
                        .then(literal("survey").executes(context -> {
                            var player = context.getSource().getPlayerOrThrow();
                            RiverJournal.survey(player, player.getBlockPos(), false);
                            return 1;
                        }))
                        .then(literal("restoration")
                                .executes(context -> {
                                    RiverJournal.showProject(context.getSource().getPlayerOrThrow());
                                    return 1;
                                })
                                .then(literal("status").executes(context -> {
                                    RiverJournal.showProject(context.getSource().getPlayerOrThrow());
                                    return 1;
                                }))
                                .then(literal("start").executes(context -> {
                                    var player = context.getSource().getPlayerOrThrow();
                                    return RiverJournal.startProject(player, player.getBlockPos()) ? 1 : 0;
                                }))
                                .then(literal("abandon")
                                        .executes(context -> RiverJournal.abandonProject(
                                                        context.getSource().getPlayerOrThrow())
                                                ? 1
                                                : 0)))
                        .then(literal("watershed")
                                .executes(context -> inspect(context.getSource()))
                                .then(literal("inspect").executes(context -> inspect(context.getSource())))
                                .then(literal("rescan")
                                        .requires(source -> source.hasPermissionLevel(2))
                                        .executes(context -> {
                                            var source = context.getSource();
                                            WatershedManager.requestRescan(
                                                    source.getWorld(), BlockPos.ofFloored(source.getPosition()));
                                            source.sendFeedback(
                                                    () -> Text.literal(
                                                                    "Watershed scan queued. Recheck with /riversandroots watershed inspect.")
                                                            .formatted(Formatting.AQUA),
                                                    false);
                                            return 1;
                                        })))));
    }

    private static int inspect(ServerCommandSource source) {
        var snapshot = WatershedManager.inspect(source.getWorld(), BlockPos.ofFloored(source.getPosition()));
        if (!snapshot.assessed()) {
            source.sendFeedback(
                    () -> Text.literal("Reading this stretch of water… a habitat scan is queued.")
                            .formatted(Formatting.GRAY),
                    false);
            return 0;
        }
        if (!snapshot.applicable()) {
            source.sendFeedback(
                    () -> Text.literal("No freshwater habitat was found in the sampled part of this chunk.")
                            .formatted(Formatting.GRAY),
                    false);
            return 0;
        }
        Formatting color =
                switch (snapshot.state()) {
                    case THRIVING -> Formatting.GREEN;
                    case NORMAL -> Formatting.AQUA;
                    case SPARSE -> Formatting.GOLD;
                };
        String detail = String.format(
                Locale.ROOT,
                "%s · habitat %.0f/100 · water %d · open %d · vegetated %d · barriers %d · coverage %.0f%%",
                snapshot.state().name(),
                snapshot.score() * 100.0,
                snapshot.waterSamples(),
                snapshot.openWaterSamples(),
                snapshot.vegetationSamples(),
                snapshot.barrierSamples(),
                snapshot.coverage() * 100.0);
        source.sendFeedback(() -> Text.literal(detail).formatted(color), false);
        return 1;
    }
}
