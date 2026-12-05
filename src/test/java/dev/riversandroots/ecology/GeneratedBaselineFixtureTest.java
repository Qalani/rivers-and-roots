package dev.riversandroots.ecology;

import static org.junit.jupiter.api.Assertions.*;

import dev.riversandroots.NbtFixtures;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtOps;
import org.junit.jupiter.api.Test;

/** The generated river baseline chunk attachment keeps its saved layout and meaning. */
final class GeneratedBaselineFixtureTest {
    private static final String FIXTURE = "generated_river_baseline_v1.snbt";

    private static List<RiverEcology.GeneratedBaseline> baselines() {
        List<RiverEcology.GeneratedBaseline> list = new ArrayList<>();
        int n = 0;
        for (var form : RiverForm.values())
            list.add(new RiverEcology.GeneratedBaseline(1, 17 * n % 101, 43 * n++ % 257, form));
        list.add(new RiverEcology.GeneratedBaseline(1, 0, 0, RiverForm.MEADOW));
        list.add(new RiverEcology.GeneratedBaseline(1, 100, 256, RiverForm.WETLAND));
        return list;
    }

    private static NbtCompound encode(List<RiverEcology.GeneratedBaseline> baselines) {
        NbtList list = new NbtList();
        for (var baseline : baselines)
            list.add(RiverEcology.GeneratedBaseline.CODEC
                    .encodeStart(NbtOps.INSTANCE, baseline)
                    .getOrThrow());
        NbtCompound root = new NbtCompound();
        root.put("Baselines", list);
        return root;
    }

    @Test
    void baselinesEncodeExactlyAsSaved() {
        if (NbtFixtures.updating()) {
            NbtFixtures.write(FIXTURE, encode(baselines()));
            return;
        }
        assertEquals(NbtFixtures.read(FIXTURE), encode(baselines()));
    }

    @Test
    void savedBaselinesDecodeToTheSameValues() {
        NbtList list = NbtFixtures.read(FIXTURE).getList("Baselines", NbtElement.COMPOUND_TYPE);
        List<RiverEcology.GeneratedBaseline> decoded = new ArrayList<>();
        for (var element : list)
            decoded.add(RiverEcology.GeneratedBaseline.CODEC
                    .parse(NbtOps.INSTANCE, element)
                    .getOrThrow());
        assertEquals(baselines(), decoded);
    }

    @Test
    void aNewerBaselineVersionIsRejectedAndAnUnknownFormFallsBackToMeadow() {
        NbtCompound newer = new NbtCompound();
        newer.putInt("version", RiverEcology.BASELINE_VERSION + 1);
        newer.putInt("quality", 50);
        newer.putInt("water_columns", 10);
        newer.putString("form", "gravel");
        assertTrue(RiverEcology.GeneratedBaseline.CODEC
                .parse(NbtOps.INSTANCE, newer)
                .isError());
        NbtCompound unknown = newer.copy();
        unknown.putInt("version", 1);
        unknown.putString("form", "fjord");
        assertEquals(
                RiverForm.MEADOW,
                RiverEcology.GeneratedBaseline.CODEC
                        .parse(NbtOps.INSTANCE, unknown)
                        .getOrThrow()
                        .form());
    }
}
