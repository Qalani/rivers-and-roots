package dev.riversandroots.restoration.woodland;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.riversandroots.restoration.core.HabitatForm;
import java.util.List;

/**
 * One woodland form: the biomes it covers and the targets its habitat is scored against. Percentages are shares of
 * the form's cells, except veteran trees (a share of canopy cells) and soft edges (a share of edge cells).
 *
 * @param biomes biome IDs or {@code #tags}
 * @param priority breaks ties between forms that match a biome equally specifically; higher wins
 * @param connectionGap how far, in blocks along the cell lattice, a cell without canopy may be from canopy and still
 *     belong to the wood
 */
public record WoodlandForm(
        String id, String title, List<String> biomes, int priority, int connectionGap, Targets targets)
        implements HabitatForm {
    public WoodlandForm {
        biomes = List.copyOf(biomes);
    }

    /** Game-design targets, not measurements of real woods. */
    public record Targets(
            double canopyMin,
            double canopyMax,
            double glades,
            double understorey,
            double fieldLayer,
            double groundLayer,
            int species,
            double deadWood,
            double veteranTrees,
            double softEdges) {
        static final Codec<Double> SHARE = Codec.doubleRange(0, 1);
        public static final Codec<Targets> CODEC = RecordCodecBuilder.<Targets>create(i -> i.group(
                                SHARE.fieldOf("canopy_min").forGetter(Targets::canopyMin),
                                SHARE.fieldOf("canopy_max").forGetter(Targets::canopyMax),
                                SHARE.fieldOf("glades").forGetter(Targets::glades),
                                SHARE.fieldOf("understorey").forGetter(Targets::understorey),
                                SHARE.fieldOf("field_layer").forGetter(Targets::fieldLayer),
                                SHARE.fieldOf("ground_layer").forGetter(Targets::groundLayer),
                                Codec.intRange(1, 8).fieldOf("species").forGetter(Targets::species),
                                SHARE.fieldOf("dead_wood").forGetter(Targets::deadWood),
                                SHARE.fieldOf("veteran_trees").forGetter(Targets::veteranTrees),
                                SHARE.fieldOf("soft_edges").forGetter(Targets::softEdges))
                        .apply(i, Targets::new))
                .validate(t -> t.canopyMin() > 0 && t.canopyMin() < t.canopyMax() && t.canopyMax() < 1
                        ? com.mojang.serialization.DataResult.success(t)
                        : com.mojang.serialization.DataResult.error(
                                () -> "canopy_min must be above 0 and below canopy_max, which must be below 1"));
    }

    /** The data file's fields; the ID is the file name. */
    public record Data(String title, List<String> biomes, int priority, int connectionGap, Targets targets) {
        public static final Codec<Data> CODEC = RecordCodecBuilder.create(i -> i.group(
                        Codec.string(1, 64).fieldOf("title").forGetter(Data::title),
                        Codec.STRING.listOf().fieldOf("biomes").forGetter(Data::biomes),
                        Codec.intRange(-1000, 1000)
                                .optionalFieldOf("priority", 0)
                                .forGetter(Data::priority),
                        Codec.intRange(1, 16).fieldOf("connection_gap").forGetter(Data::connectionGap),
                        Targets.CODEC.fieldOf("targets").forGetter(Data::targets))
                .apply(i, Data::new));

        public WoodlandForm form(String id) {
            return new WoodlandForm(id, title, biomes, priority, connectionGap, targets);
        }
    }

    public Data data() {
        return new Data(title, biomes, priority, connectionGap, targets);
    }
}
