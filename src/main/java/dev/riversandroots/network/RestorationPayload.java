package dev.riversandroots.network;

import dev.riversandroots.RiversAndRoots;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.math.BlockPos;

/**
 * A server-owned survey of one ecosystem and its objective markers, viewed in the live world. {@code water} holds the
 * selected ecosystem's measured outline: water columns for rivers, cells for woodland.
 */
public record RestorationPayload(
        UUID session,
        BlockPos table,
        BlockPos seed,
        int range,
        int status,
        int progress,
        int quality,
        long revision,
        boolean open,
        boolean limited,
        boolean unloadedEdges,
        boolean rewardClaimed,
        String message,
        List<BlockPos> water,
        List<TaskView> tasks,
        boolean tierEligible,
        String tierMessage,
        String rewardTitle,
        String rewardDescription,
        String trackedKey,
        int marks,
        int baselineQuality,
        int uplift,
        int availableMarks,
        String ecosystem,
        List<Choice> ecosystems,
        List<SizeOption> sizes,
        String surveyTitle,
        String unitLabel,
        int outlineColour,
        boolean riverTabs)
        implements CustomPayload {
    public static final int SCANNING = 0, READY = 1, NO_WATER = 2, CLOSED = 3;
    public static final int TASK_REWARD_NONE = 0,
            TASK_REWARD_PENDING = 1,
            TASK_REWARD_VERIFYING = 2,
            TASK_REWARD_EARNED = 3,
            TASK_REWARD_COVERED = 4,
            TASK_REWARD_STORAGE_FULL = 5,
            TASK_REWARD_WALLET_FULL = 6;
    public static final Id<RestorationPayload> ID = new Id<>(RiversAndRoots.id("restoration_view_v2"));
    public static final int RIVER_OUTLINE = 0x68D5D0;

    /** An ecosystem the table offers. */
    public record Choice(String id, String title) {
        public Choice {
            id = bounded(id, 32);
            title = bounded(title, 64);
        }
    }

    /** A project size of the selected ecosystem: its name and the range sent back to choose it. */
    public record SizeOption(String name, int range) {
        public SizeOption {
            name = bounded(name, 32);
            range = Math.clamp(range, 8, 300);
        }
    }

    public static final List<Choice> RIVER_ONLY = List.of(new Choice("river", "River"));
    public static final List<SizeOption> RIVER_SIZES = List.of(
            new SizeOption("Small", 50),
            new SizeOption("Medium", 100),
            new SizeOption("Large", 175),
            new SizeOption("Huge", 300));

    public record TaskView(
            String key,
            String title,
            String instructions,
            int current,
            int required,
            boolean complete,
            int color,
            List<BlockPos> targets,
            int rewardMarks,
            int rewardState) {
        public TaskView {
            key = bounded(key, 80);
            title = bounded(title, 120);
            instructions = bounded(instructions, 1600);
            current = Math.clamp(current, 0, 100000);
            required = Math.clamp(required, 1, 100000);
            targets = targets.stream().limit(64).map(BlockPos::toImmutable).toList();
            rewardMarks = Math.clamp(rewardMarks, 0, 100);
            rewardState = Math.clamp(rewardState, 0, TASK_REWARD_WALLET_FULL);
        }

        public TaskView(
                String key,
                String title,
                String instructions,
                int current,
                int required,
                boolean complete,
                int color,
                List<BlockPos> targets) {
            this(key, title, instructions, current, required, complete, color, targets, 0, TASK_REWARD_NONE);
        }

        public TaskView withReward(int marks, int state) {
            return new TaskView(key, title, instructions, current, required, complete, color, targets, marks, state);
        }

        public String rewardText() {
            return switch (rewardState) {
                case TASK_REWARD_PENDING -> "+" + rewardMarks + " Marks on completion";
                case TASK_REWARD_VERIFYING -> "Verifying +" + rewardMarks + " Marks";
                case TASK_REWARD_EARNED -> "+" + rewardMarks + " Marks awarded";
                case TASK_REWARD_COVERED -> "This habitat already rewarded";
                case TASK_REWARD_STORAGE_FULL -> "Reward record limit reached";
                case TASK_REWARD_WALLET_FULL -> "Spend Marks to receive +" + rewardMarks;
                default -> "";
            };
        }
    }

    public RestorationPayload {
        table = table.toImmutable();
        seed = seed.toImmutable();
        range = Math.clamp(range, 8, 300);
        status = Math.clamp(status, 0, 3);
        progress = Math.clamp(progress, 0, 100);
        quality = Math.clamp(quality, 0, 100);
        message = bounded(message, 1600);
        tierMessage = bounded(tierMessage, 800);
        rewardTitle = bounded(rewardTitle, 120);
        rewardDescription = bounded(rewardDescription, 800);
        trackedKey = bounded(trackedKey, 80);
        water = water.stream().limit(98304).map(BlockPos::toImmutable).toList();
        tasks = List.copyOf(tasks.subList(0, Math.min(24, tasks.size())));
        marks = Math.clamp(marks, 0, 100000000);
        baselineQuality = Math.clamp(baselineQuality, 0, 100);
        uplift = Math.clamp(uplift, 0, 100);
        availableMarks = Math.clamp(availableMarks, 0, 100000000);
        ecosystem = bounded(ecosystem, 32);
        ecosystems = List.copyOf(ecosystems.subList(0, Math.min(8, ecosystems.size())));
        sizes = List.copyOf(sizes.subList(0, Math.min(8, sizes.size())));
        surveyTitle = bounded(surveyTitle, 64);
        unitLabel = bounded(unitLabel, 64);
    }

    /** A river view, as sent before the ecosystem selector existed. */
    public RestorationPayload(
            UUID session,
            BlockPos table,
            BlockPos seed,
            int range,
            int status,
            int progress,
            int quality,
            long revision,
            boolean open,
            boolean limited,
            boolean unloadedEdges,
            boolean rewardClaimed,
            String message,
            List<BlockPos> water,
            List<TaskView> tasks,
            boolean tierEligible,
            String tierMessage,
            String rewardTitle,
            String rewardDescription,
            String trackedKey,
            int marks,
            int baselineQuality,
            int uplift,
            int availableMarks) {
        this(
                session,
                table,
                seed,
                range,
                status,
                progress,
                quality,
                revision,
                open,
                limited,
                unloadedEdges,
                rewardClaimed,
                message,
                water,
                tasks,
                tierEligible,
                tierMessage,
                rewardTitle,
                rewardDescription,
                trackedKey,
                marks,
                baselineQuality,
                uplift,
                availableMarks,
                "river",
                RIVER_ONLY,
                RIVER_SIZES,
                "RIVER SURVEY",
                "water blocks",
                RIVER_OUTLINE,
                true);
    }

    public boolean isRiver() {
        return "river".equals(ecosystem);
    }

    public RestorationPayload(
            UUID session,
            BlockPos table,
            BlockPos seed,
            int range,
            int status,
            int progress,
            int quality,
            long revision,
            boolean open,
            boolean limited,
            boolean unloadedEdges,
            boolean rewardClaimed,
            String message,
            List<BlockPos> water,
            List<TaskView> tasks,
            boolean tierEligible,
            String tierMessage,
            String rewardTitle,
            String rewardDescription,
            String trackedKey) {
        this(
                session,
                table,
                seed,
                range,
                status,
                progress,
                quality,
                revision,
                open,
                limited,
                unloadedEdges,
                rewardClaimed,
                message,
                water,
                tasks,
                tierEligible,
                tierMessage,
                rewardTitle,
                rewardDescription,
                trackedKey,
                0,
                quality,
                0,
                0);
    }

    public RestorationPayload(
            UUID session,
            BlockPos table,
            BlockPos seed,
            int range,
            int status,
            int progress,
            int quality,
            long revision,
            boolean open,
            boolean limited,
            boolean unloadedEdges,
            boolean rewardClaimed,
            String message,
            List<BlockPos> water,
            List<TaskView> tasks) {
        this(
                session,
                table,
                seed,
                range,
                status,
                progress,
                quality,
                revision,
                open,
                limited,
                unloadedEdges,
                rewardClaimed,
                message,
                water,
                tasks,
                true,
                "",
                "River Steward Plaque",
                "",
                "");
    }

    public static void writeTask(RegistryByteBuf b, TaskView task) {
        b.writeString(task.key, 80);
        b.writeString(task.title, 120);
        b.writeString(task.instructions, 1600);
        b.writeVarInt(task.current);
        b.writeVarInt(task.required);
        b.writeBoolean(task.complete);
        b.writeInt(task.color);
        b.writeVarInt(task.targets.size());
        for (BlockPos pos : task.targets) b.writeBlockPos(pos);
        b.writeVarInt(task.rewardMarks);
        b.writeByte(task.rewardState);
    }

    public static TaskView readTask(RegistryByteBuf b) {
        String key = b.readString(80), title = b.readString(120), instruction = b.readString(1600);
        int current = b.readVarInt(), required = b.readVarInt();
        boolean complete = b.readBoolean();
        int color = b.readInt();
        List<BlockPos> targets = new ArrayList<>();
        for (int t = count(b, 64); t > 0; t--) targets.add(b.readBlockPos());
        return new TaskView(
                key,
                title,
                instruction,
                current,
                required,
                complete,
                color,
                targets,
                b.readVarInt(),
                b.readUnsignedByte());
    }

    private static String bounded(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static int count(RegistryByteBuf buf, int max) {
        int n = buf.readVarInt();
        if (n < 0 || n > max) throw new IllegalArgumentException("Invalid restoration payload count");
        return n;
    }

    public static final PacketCodec<RegistryByteBuf, RestorationPayload> CODEC = PacketCodec.of(
            (p, b) -> {
                b.writeUuid(p.session);
                b.writeBlockPos(p.table);
                b.writeBlockPos(p.seed);
                b.writeVarInt(p.range);
                b.writeByte(p.status);
                b.writeByte(p.progress);
                b.writeByte(p.quality);
                b.writeLong(p.revision);
                b.writeBoolean(p.open);
                b.writeBoolean(p.limited);
                b.writeBoolean(p.unloadedEdges);
                b.writeBoolean(p.rewardClaimed);
                b.writeString(p.message, 1600);
                b.writeVarInt(p.water.size());
                for (BlockPos pos : p.water) b.writeBlockPos(pos);
                b.writeVarInt(p.tasks.size());
                for (TaskView task : p.tasks) writeTask(b, task);
                b.writeBoolean(p.tierEligible);
                b.writeString(p.tierMessage, 800);
                b.writeString(p.rewardTitle, 120);
                b.writeString(p.rewardDescription, 800);
                b.writeString(p.trackedKey, 80);
                b.writeVarInt(p.marks);
                b.writeByte(p.baselineQuality);
                b.writeByte(p.uplift);
                b.writeVarInt(p.availableMarks);
                b.writeString(p.ecosystem, 32);
                b.writeVarInt(p.ecosystems.size());
                for (Choice choice : p.ecosystems) {
                    b.writeString(choice.id, 32);
                    b.writeString(choice.title, 64);
                }
                b.writeVarInt(p.sizes.size());
                for (SizeOption size : p.sizes) {
                    b.writeString(size.name, 32);
                    b.writeVarInt(size.range);
                }
                b.writeString(p.surveyTitle, 64);
                b.writeString(p.unitLabel, 64);
                b.writeInt(p.outlineColour);
                b.writeBoolean(p.riverTabs);
            },
            b -> {
                UUID session = b.readUuid();
                BlockPos table = b.readBlockPos(), seed = b.readBlockPos();
                int range = b.readVarInt(),
                        status = b.readUnsignedByte(),
                        progress = b.readUnsignedByte(),
                        quality = b.readUnsignedByte();
                long revision = b.readLong();
                boolean open = b.readBoolean(),
                        limited = b.readBoolean(),
                        unloaded = b.readBoolean(),
                        claimed = b.readBoolean();
                String message = b.readString(1600);
                List<BlockPos> water = new ArrayList<>();
                for (int n = count(b, 98304); n > 0; n--) water.add(b.readBlockPos());
                List<TaskView> tasks = new ArrayList<>();
                for (int n = count(b, 24); n > 0; n--) tasks.add(readTask(b));
                boolean tierEligible = b.readBoolean();
                String tierMessage = b.readString(800),
                        rewardTitle = b.readString(120),
                        rewardDescription = b.readString(800),
                        trackedKey = b.readString(80);
                int marks = b.readVarInt(),
                        baseline = b.readUnsignedByte(),
                        uplift = b.readUnsignedByte(),
                        available = b.readVarInt();
                String ecosystem = b.readString(32);
                List<Choice> ecosystems = new ArrayList<>();
                for (int n = count(b, 8); n > 0; n--) ecosystems.add(new Choice(b.readString(32), b.readString(64)));
                List<SizeOption> sizes = new ArrayList<>();
                for (int n = count(b, 8); n > 0; n--) sizes.add(new SizeOption(b.readString(32), b.readVarInt()));
                return new RestorationPayload(
                        session,
                        table,
                        seed,
                        range,
                        status,
                        progress,
                        quality,
                        revision,
                        open,
                        limited,
                        unloaded,
                        claimed,
                        message,
                        water,
                        tasks,
                        tierEligible,
                        tierMessage,
                        rewardTitle,
                        rewardDescription,
                        trackedKey,
                        marks,
                        baseline,
                        uplift,
                        available,
                        ecosystem,
                        ecosystems,
                        sizes,
                        b.readString(64),
                        b.readString(64),
                        b.readInt(),
                        b.readBoolean());
            });

    @Override
    public Id<? extends CustomPayload> getId() {
        return ID;
    }
}
