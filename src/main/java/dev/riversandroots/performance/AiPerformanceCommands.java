package dev.riversandroots.performance;

import static net.minecraft.server.command.CommandManager.literal;

import com.google.gson.Gson;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.riversandroots.RiversAndRoots;
import java.util.Locale;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.Text;

/** Opt-in support commands. No automatic logging or extra scan is performed. */
public final class AiPerformanceCommands {
    private AiPerformanceCommands() {}

    public static LiteralArgumentBuilder<ServerCommandSource> commands() {
        return literal("performance")
                .requires(source -> source.hasPermissionLevel(2))
                .executes(context -> status(context.getSource()))
                .then(literal("status").executes(context -> status(context.getSource())))
                .then(literal("start").executes(context -> {
                    var source = context.getSource();
                    AiDiagnostics.reset(source.getWorld());
                    AiDiagnostics.setEnabled(source.getWorld(), true);
                    source.sendFeedback(
                            () -> Text.literal(
                                    "AI counters started for this dimension. Movement and animations continue at their normal tick rate."),
                            false);
                    return 1;
                }))
                .then(literal("stop").executes(context -> {
                    AiDiagnostics.setEnabled(context.getSource().getWorld(), false);
                    return status(context.getSource());
                }))
                .then(literal("reset").executes(context -> {
                    AiDiagnostics.reset(context.getSource().getWorld());
                    context.getSource().sendFeedback(() -> Text.literal("AI counter totals reset."), false);
                    return 1;
                }))
                .then(literal("dump").executes(context -> {
                    var source = context.getSource();
                    RiversAndRoots.LOGGER.info(
                            "RIVERS_AND_ROOTS_AI world={} {}",
                            source.getWorld().getRegistryKey().getValue(),
                            new Gson().toJson(AiDiagnostics.snapshot(source.getWorld())));
                    source.sendFeedback(
                            () -> Text.literal("AI counter snapshot written to the server log (RIVERS_AND_ROOTS_AI)."),
                            false);
                    return 1;
                }));
    }

    private static int status(ServerCommandSource source) {
        var snapshot = AiDiagnostics.snapshot(source.getWorld());
        StringBuilder text = new StringBuilder("AI diagnostics: ")
                .append(snapshot.enabled() ? "recording" : "stopped")
                .append(" · ")
                .append(snapshot.elapsedTicks())
                .append(" elapsed ticks")
                .append(" · path budget ")
                .append(RiversAndRoots.CONFIG.aiPathfindingBudgetPerWorldTick)
                .append("/world tick");
        snapshot.counters().entrySet().stream()
                .sorted(java.util.Map.Entry.comparingByKey())
                .forEach(entry ->
                        text.append('\n').append(entry.getKey()).append(": ").append(entry.getValue()));
        snapshot.timers().entrySet().stream()
                .sorted(java.util.Map.Entry.comparingByKey())
                .forEach(entry -> {
                    var timing = entry.getValue();
                    text.append('\n')
                            .append(String.format(
                                    Locale.ROOT,
                                    "%s: %d calls, %.1f μs mean, %.3f ms max",
                                    entry.getKey(),
                                    timing.count(),
                                    timing.meanMicros(),
                                    timing.maxNanos() / 1_000_000.0));
                });
        if (snapshot.counters().isEmpty()) text.append("\nUse /riversandroots performance start to collect counters.");
        source.sendFeedback(() -> Text.literal(text.toString()), false);
        return 1;
    }
}
