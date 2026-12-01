package dev.riversandroots.client.survey;

import static dev.riversandroots.util.Columns.column;

import dev.riversandroots.network.FisherySurveyPayload;
import dev.riversandroots.network.RestorationPayload;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

/** Scanner evidence belongs only to its current table session, range and revision. */
public final class SurveyFishPatches {
    public static final int COLOR = SurveyHighlightPalette.alpha(SurveyHighlightPalette.GOLD, 255),
            SELECTED_COLOR = 0xFFFFF0B2;
    private static FisherySurveyPayload latest;
    private static BlockPos selected;
    private static boolean visible;
    private static List<List<BlockPos>> footprint = List.of();

    private SurveyFishPatches() {}

    public static boolean belongsTo(FisherySurveyPayload payload, RestorationPayload survey) {
        return survey != null
                && survey.status() != RestorationPayload.CLOSED
                && payload.session().equals(survey.session())
                && payload.revision() == survey.revision()
                && payload.range() == survey.range();
    }

    public static void accept(FisherySurveyPayload payload) {
        var survey = SurveyCameraController.data();
        if (!belongsTo(payload, survey) || payload.equals(latest)) return;
        latest = payload;
        if (selectedIndex() < 0)
            selected = payload.patches().isEmpty()
                    ? null
                    : payload.patches().getFirst().pos();
        Map<Long, BlockPos> water = new HashMap<>();
        for (BlockPos pos : survey.water()) water.put(column(pos.getX(), pos.getZ()), pos);
        List<List<BlockPos>> outlines = new ArrayList<>();
        for (var patch : payload.patches()) {
            List<BlockPos> cells = new ArrayList<>();
            for (int x = -patch.radius(); x <= patch.radius(); x++)
                for (int z = -patch.radius(); z <= patch.radius(); z++) {
                    if (x * x + z * z > patch.radius() * patch.radius()) continue;
                    BlockPos cell =
                            water.get(column(patch.pos().getX() + x, patch.pos().getZ() + z));
                    if (cell != null && cell.getY() == patch.pos().getY()) cells.add(cell);
                }
            outlines.add(List.copyOf(cells));
        }
        footprint = List.copyOf(outlines);
        SurveyCameraController.fishPatchesUpdated();
    }

    public static void surveyUpdated(RestorationPayload survey) {
        if (latest != null && !belongsTo(latest, survey)) {
            latest = null;
            footprint = List.of();
        }
    }

    public static void invalidate() {
        latest = null;
        footprint = List.of();
    }

    public static void clear() {
        invalidate();
        selected = null;
        visible = false;
    }

    public static void setVisible(boolean value) {
        visible = value;
    }

    public static boolean visible() {
        return visible && SurveyCameraController.isActive();
    }

    @Nullable
    public static FisherySurveyPayload data() {
        return latest != null && belongsTo(latest, SurveyCameraController.data()) ? latest : null;
    }

    public static List<FisherySurveyPayload.PatchView> patches() {
        var data = data();
        return data == null ? List.of() : data.patches();
    }

    public static List<BlockPos> cells(int index) {
        return data() == null || index < 0 || index >= footprint.size() ? List.of() : footprint.get(index);
    }

    public static int selectedIndex() {
        if (selected == null) return -1;
        var patches = patches();
        for (int i = 0; i < patches.size(); i++) if (patches.get(i).pos().equals(selected)) return i;
        return -1;
    }

    @Nullable
    public static FisherySurveyPayload.PatchView selected() {
        int i = selectedIndex();
        return i < 0 ? null : patches().get(i);
    }

    public static void select(int index) {
        var patches = patches();
        if (index < 0 || index >= patches.size()) return;
        selected = patches.get(index).pos();
        SurveyCameraController.focusFishPatch(selected);
    }

    public static void focusNext() {
        if (!patches().isEmpty()) select((selectedIndex() + 1) % patches().size());
    }

    public static String label(FisherySurveyPayload.PatchView patch) {
        return patch.score() >= 70 ? "Abundant pool" : "Good fishing patch";
    }

    public static String bonus(FisherySurveyPayload.PatchView patch) {
        return String.format(java.util.Locale.ROOT, "%.2f× catch rate", patch.multiplierPermille() / 1000.0);
    }
}
