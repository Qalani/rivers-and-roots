package dev.riversandroots.client.survey;

import dev.riversandroots.network.BeaverSitesPayload;
import dev.riversandroots.network.RestorationActionPayload;
import dev.riversandroots.network.RestorationPayload;
import dev.riversandroots.restoration.RiverkeeperRewardService;
import dev.riversandroots.restoration.SurveyCameraRig;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

/** Transparent strategy-style controls over the actual Minecraft world camera. */
public final class RiverSurveyScreen extends Screen {
    private static final String REWARDS_INTRO =
            "Local tasks pay 5 Marks automatically; A living river reach pays 10. Each habitat task pays once. Quality uplift adds a separate bonus to collect. Your first 10 earned Marks also give beaver forage. Scroll for the Riverkeeper building collection: bundles from 1 Mark, also craftable.";
    private static final int INK = SurveyStyle.INK, MUTED = SurveyStyle.MUTED, GOLD = SurveyStyle.GOLD;

    private enum Panel {
        CHALLENGES,
        REWARDS,
        BEAVERS,
        FISH
    }

    private final RestorationPayload opening;
    private final SurveyCameraInput cameraInput =
            new SurveyCameraInput(SurveyCameraController::view, this::updateButtons);
    private final List<ButtonWidget> sizeOptions = new ArrayList<>();
    private SurveyScreenLayout layout;
    private int sideX, sideWidth, contentTop, contentBottom, contentHeight, scroll, controlHalf;
    private int actionCooldown;
    private boolean sizeMenuOpen, pendingBeaverRequest;
    private Panel panel = Panel.CHALLENGES;
    private ButtonWidget refresh, claim, focus, track, size, ecosystem, challengesTab, rewardsTab, beaversTab, fishTab;

    public RiverSurveyScreen(RestorationPayload payload) {
        super(Text.literal("River Survey Table"));
        opening = payload;
    }

    @Override
    protected void init() {
        sizeOptions.clear();
        sizeMenuOpen = false;
        layout = SurveyScreenLayout.at(width, height);
        sideWidth = layout.sideWidth();
        sideX = layout.sideX();
        contentTop = layout.contentTop();
        contentBottom = layout.contentBottom();
        boolean initialView = !SurveyCameraController.isActive();
        SurveyCameraController.begin(client, this, opening);
        SurveyBeaverSites.setVisible(panel == Panel.BEAVERS);
        SurveyFishPatches.setVisible(panel == Panel.FISH);
        if (SurveyCameraController.view() != null)
            SurveyCameraController.view()
                    .framing(viewport(), client.options.getFov().getValue(), initialView);
        cameraInput.addButtons(this::addDrawableChild, sideX);
        controlHalf = layout.controlHalf();
        focus = addButton(
                ButtonWidget.builder(Text.literal("Next [F]"), button -> focusNext())
                        .tooltip(Tooltip.of(Text.literal("Focus the next loaded site for this improvement."))),
                layout.focus(false));
        track = addButton(
                ButtonWidget.builder(Text.literal("Track task"), button -> {
                            SurveyTaskTracker.toggleSelected(client);
                            actionCooldown = 10;
                            updateButtons();
                        })
                        .tooltip(
                                Tooltip.of(
                                        Text.literal(
                                                "Keep this improvement's highlighted sites and progress visible after Close & work. J clears tracking; change that key in Controls."))),
                layout.track());
        var tabs = layout.tabs();
        if (layout.stackedTabs()) {
            challengesTab = addTab("Tasks", Panel.CHALLENGES, tabs.get(0), "Restoration challenges");
            rewardsTab = addTab("Rewards", Panel.REWARDS, tabs.get(1), "Riverkeeper rewards");
            beaversTab = addTab(
                    sideWidth < 150 ? "Sites" : "Beavers",
                    Panel.BEAVERS,
                    tabs.get(2),
                    "Find suitable places for a Beaver Forage Bundle");
        } else {
            challengesTab = addTab("Tasks", Panel.CHALLENGES, tabs.get(0), "Restoration challenges");
            rewardsTab =
                    addTab(sideWidth < 190 ? "Items" : "Rewards", Panel.REWARDS, tabs.get(1), "Riverkeeper rewards");
            beaversTab = addTab(
                    "Beavers", Panel.BEAVERS, tabs.get(2), "Beaver sites: find suitable places for a forage bundle");
        }
        fishTab = addTab(
                "Fish", Panel.FISH, tabs.get(3), "Abundant fishing patches charted by linked Fish Scanner Roofs");
        refresh = addButton(
                ButtonWidget.builder(Text.literal("Refresh [R]"), button -> requestRefresh()), layout.refresh(false));
        claim = addButton(
                ButtonWidget.builder(Text.literal("Claim reward"), button -> {
                    SurveyCameraController.sendAction(RestorationActionPayload.CLAIM);
                    actionCooldown = 20;
                    updateButtons();
                }),
                layout.claim());
        addButton(ButtonWidget.builder(Text.literal("Close & work [Esc]"), button -> close()), layout.close());
        size = addButton(
                ButtonWidget.builder(Text.literal("Choose size"), button -> setSizeMenu(!sizeMenuOpen))
                        .tooltip(
                                Tooltip.of(
                                        Text.literal(
                                                "Choose the project size. Each survey has its own sizes; changing size starts a new plan and clears tracking."))),
                layout.size());
        for (int i = 0; i < Math.min(4, opening.sizes().size()); i++) {
            final int index = i;
            var option = addButton(
                    ButtonWidget.builder(Text.literal(sizeLabel(opening.sizes().get(i))), button -> {
                        var data = SurveyCameraController.data();
                        if (data == null || index >= data.sizes().size()) return;
                        SurveyCameraController.chooseRange(
                                data.sizes().get(index).range());
                        setSizeMenu(false);
                        actionCooldown = 20;
                        scroll = 0;
                        updateButtons();
                    }),
                    layout.sizeOption(i));
            option.visible = false;
            sizeOptions.add(option);
        }
        ecosystem = addDrawableChild(ButtonWidget.builder(Text.literal("Survey"), button -> nextEcosystem())
                .tooltip(
                        Tooltip.of(
                                Text.literal(
                                        "Switch what this table surveys. Each survey keeps its own size and plan; switching clears task tracking at this table.")))
                .dimensions(sideX, 13, Math.max(60, Math.min(160, width - 12 - sideX)), 20)
                .build());
        updateButtons();
    }

    private static String sizeLabel(RestorationPayload.SizeOption option) {
        return option.name() + " · " + option.range() + " blocks";
    }

    private void nextEcosystem() {
        var data = SurveyCameraController.data();
        if (data == null || data.ecosystems().size() < 2 || actionCooldown > 0) return;
        int current = 0;
        for (int i = 0; i < data.ecosystems().size(); i++)
            if (data.ecosystems().get(i).id().equals(data.ecosystem())) current = i;
        var next = data.ecosystems().get((current + 1) % data.ecosystems().size());
        SurveyCameraController.chooseEcosystem(next.id());
        setSizeMenu(false);
        showPanel(Panel.CHALLENGES);
        actionCooldown = 20;
        scroll = 0;
        updateButtons();
    }

    private ButtonWidget addButton(ButtonWidget.Builder builder, SurveyScreenLayout.Rect rect) {
        return addDrawableChild(builder.dimensions(rect.x(), rect.y(), rect.width(), rect.height())
                .build());
    }

    private ButtonWidget addTab(String label, Panel view, SurveyScreenLayout.Rect rect, String tooltip) {
        return addButton(
                ButtonWidget.builder(Text.literal(label), button -> showPanel(view))
                        .tooltip(Tooltip.of(Text.literal(tooltip))),
                rect);
    }

    private void showPanel(Panel view) {
        panel = view;
        scroll = 0;
        SurveyBeaverSites.setVisible(view == Panel.BEAVERS);
        SurveyFishPatches.setVisible(view == Panel.FISH);
        if (view == Panel.FISH && actionCooldown == 0) {
            SurveyCameraController.sendAction(RestorationActionPayload.REQUEST_FISH_PATCHES);
            actionCooldown = 10;
        }
        var sites = SurveyBeaverSites.data();
        if (view == Panel.BEAVERS && (sites == null || sites.status() == BeaverSitesPayload.UNAVAILABLE))
            pendingBeaverRequest = true;
        requestBeaverSitesIfReady();
        updateButtons();
    }

    private void requestBeaverSitesIfReady() {
        if (!pendingBeaverRequest
                || panel != Panel.BEAVERS
                || actionCooldown > 0
                || SurveyCameraController.data() == null) return;
        SurveyCameraController.sendAction(RestorationActionPayload.REQUEST_BEAVER_SITES);
        pendingBeaverRequest = false;
        actionCooldown = 20;
    }

    private void focusNext() {
        if (panel == Panel.BEAVERS) {
            SurveyBeaverSites.focusNext();
            scrollToBeaverSelection();
        } else if (panel == Panel.FISH) {
            SurveyFishPatches.focusNext();
            scrollToFishSelection();
        } else SurveyCameraController.focusTarget(true);
        updateButtons();
    }

    public void updated() {
        updateButtons();
    }

    public SurveyCameraRig.Viewport viewport() {
        return new SurveyCameraRig.Viewport(width, height, 8, 40, sideX - 4, height - 42);
    }

    private void updateButtons() {
        var data = SurveyCameraController.data();
        if (data == null || refresh == null) return;
        boolean mapPanel = panel == Panel.BEAVERS || panel == Panel.FISH;
        refresh.active = actionCooldown == 0 && data.status() != RestorationPayload.SCANNING;
        refresh.setWidth(layout.refresh(mapPanel).width());
        claim.visible = !mapPanel;
        claim.active = actionCooldown == 0
                && data.status() == RestorationPayload.READY
                && data.tierEligible()
                && (data.availableMarks() > 0
                        || !data.rewardClaimed()
                                && !data.tasks().isEmpty()
                                && data.tasks().stream().allMatch(RestorationPayload.TaskView::complete));
        claim.setMessage(Text.literal(
                !data.tierEligible()
                        ? "Locked"
                        : data.availableMarks() > 0
                                ? "Bonus +" + data.availableMarks()
                                : data.rewardClaimed() ? "Collected" : "Collect plaque"));
        claim.setTooltip(Tooltip.of(Text.literal(data.rewardTitle()
                + (data.rewardDescription().isBlank() ? "" : "\n" + data.rewardDescription())
                + (data.tierMessage().isBlank() ? "" : "\n" + data.tierMessage()))));
        refresh.setMessage(Text.literal(
                panel == Panel.FISH
                        ? "Refresh patches [R]"
                        : panel == Panel.BEAVERS ? "Refresh sites [R]" : sideWidth < 190 ? "Refresh" : "Refresh [R]"));
        var selected = SurveyCameraController.selectedTask();
        focus.active = panel == Panel.FISH
                ? !SurveyFishPatches.patches().isEmpty()
                : panel == Panel.BEAVERS
                        ? !SurveyBeaverSites.sites().isEmpty()
                        : selected != null && !selected.targets().isEmpty();
        focus.setWidth(layout.focus(mapPanel).width());
        focus.setMessage(Text.literal(
                panel == Panel.FISH
                        ? "Next patch [F]"
                        : panel == Panel.BEAVERS
                                ? "Next site [F]"
                                : controlHalf < 90 ? "Next [F]" : "Next target [F]"));
        focus.setTooltip(Tooltip.of(Text.literal(
                panel == Panel.FISH
                        ? "Focus the next fishing patch used by your boats."
                        : panel == Panel.BEAVERS
                                ? "Inspect the next candidate bank and its marked forage position."
                                : "Focus the next loaded site for this improvement.")));
        boolean tracked = selected != null && SurveyTaskTracker.isTracking(data, selected);
        track.visible = !mapPanel;
        track.active = actionCooldown == 0 && selected != null;
        track.setMessage(Text.literal(tracked ? "Untrack" : "Track task"));
        String sizeName = data.sizes().stream()
                .filter(s -> s.range() == data.range())
                .map(RestorationPayload.SizeOption::name)
                .findFirst()
                .orElse("Custom");
        size.setMessage(Text.literal("Size: " + sizeName + " (" + data.range() + ")"));
        size.active = actionCooldown == 0;
        for (int i = 0; i < sizeOptions.size(); i++) {
            boolean known = i < data.sizes().size();
            if (known)
                sizeOptions
                        .get(i)
                        .setMessage(Text.literal(sizeLabel(data.sizes().get(i))));
            sizeOptions.get(i).active =
                    actionCooldown == 0 && known && data.sizes().get(i).range() != data.range();
        }
        String title = data.ecosystems().stream()
                .filter(e -> e.id().equals(data.ecosystem()))
                .map(RestorationPayload.Choice::title)
                .findFirst()
                .orElse(data.ecosystem());
        ecosystem.setMessage(Text.literal("Survey: " + title));
        ecosystem.visible = data.ecosystems().size() > 1;
        ecosystem.active = actionCooldown == 0 && data.status() != RestorationPayload.SCANNING;
        if (!data.riverTabs() && (panel == Panel.BEAVERS || panel == Panel.FISH)) {
            panel = Panel.CHALLENGES;
            SurveyBeaverSites.setVisible(false);
            SurveyFishPatches.setVisible(false);
        }
        cameraInput.refreshButtons();
        if (challengesTab != null) {
            challengesTab.active = panel != Panel.CHALLENGES;
            rewardsTab.active = panel != Panel.REWARDS;
            beaversTab.active = panel != Panel.BEAVERS;
            fishTab.active = panel != Panel.FISH;
            setTabsVisible(!sizeMenuOpen, data.riverTabs());
        }
    }

    private void setSizeMenu(boolean open) {
        sizeMenuOpen = open;
        for (var button : sizeOptions) button.visible = open;
        var data = SurveyCameraController.data();
        setTabsVisible(!open, data == null || data.riverTabs());
    }

    /** The Beavers and Fish tabs read river evidence, so they are shown only for river surveys. */
    private void setTabsVisible(boolean visible, boolean riverTabs) {
        challengesTab.visible = rewardsTab.visible = visible;
        beaversTab.visible = fishTab.visible = visible && riverTabs;
    }

    private void requestRefresh() {
        if (actionCooldown > 0) return;
        var data = SurveyCameraController.data();
        if (data == null || data.status() == RestorationPayload.SCANNING) return;
        if (panel == Panel.FISH) {
            SurveyCameraController.sendAction(RestorationActionPayload.REQUEST_FISH_PATCHES);
            actionCooldown = 20;
            updateButtons();
            return;
        }
        SurveyCameraController.sendAction(RestorationActionPayload.REFRESH);
        if (panel == Panel.BEAVERS) pendingBeaverRequest = true;
        actionCooldown = 20;
        updateButtons();
    }

    private void zoom(double amount) {
        cameraInput.zoom(amount);
    }

    @Override
    public void tick() {
        if (actionCooldown > 0 && --actionCooldown == 0) updateButtons();
        requestBeaverSitesIfReady();
        cameraInput.tick(client != null && client.isWindowFocused());
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // Deliberately no menu blur or dim layer: the scene behind this screen
        // is the live terrain rendered by GameRenderer from our view entity.
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        var data = SurveyCameraController.data();
        if (data == null) {
            super.render(context, mouseX, mouseY, delta);
            return;
        }
        context.fill(8, 8, width - 8, 39, 0xEA142D27);
        context.fill(8, 8, 11, 39, 0xFF72BA9C);
        context.drawText(textRenderer, data.surveyTitle(), 18, 14, INK, false);
        boolean river = data.isRiver();
        String status = data.status() == RestorationPayload.SCANNING
                ? river ? "Following connected water..." : "Reading the wood..."
                : data.status() == RestorationPayload.NO_WATER
                        ? data.water().isEmpty()
                                ? river ? "No river found nearby" : "No woodland found nearby"
                                : river ? "More river needs surveying" : "More wood needs surveying"
                        : river
                                ? data.water().size() + " " + data.unitLabel() + " · " + data.range() + "-block reach"
                                : data.water().size() / 2 + " " + data.unitLabel() + " · chunks within " + data.range()
                                        + " blocks";
        context.drawText(textRenderer, textRenderer.trimToWidth(status, sideX - 24), 18, 26, MUTED, false);

        context.fill(sideX, 45, width - 8, height - 8, SurveyStyle.PANEL);
        context.fill(sideX, 45, sideX + 2, height - 8, SurveyStyle.BORDER);
        String quality = data.status() == RestorationPayload.READY
                ? "Habitat quality: " + data.quality() + "/100"
                : "Surveying habitat";
        context.drawText(textRenderer, textRenderer.trimToWidth(quality, sideWidth - 20), sideX + 10, 55, GOLD, false);
        context.drawText(
                textRenderer,
                textRenderer.trimToWidth(
                        "Baseline " + data.baselineQuality() + " · uplift +" + data.uplift(), sideWidth - 20),
                sideX + 10,
                69,
                MUTED,
                false);
        context.drawText(
                textRenderer,
                textRenderer.trimToWidth(
                        "Marks: " + data.marks() + "   Uplift bonus: +" + data.availableMarks(), sideWidth - 20),
                sideX + 10,
                83,
                GOLD,
                false);
        if (panel == Panel.FISH) renderFishPatches(context, mouseX, mouseY);
        else if (panel == Panel.BEAVERS) renderBeaverSites(context, mouseX, mouseY);
        else if (panel == Panel.REWARDS) renderRewards(context, data, mouseX, mouseY);
        else renderTasks(context, data, mouseX, mouseY);

        int visibleWidth = Math.max(90, sideX - 24);
        fill(context, layout.help(), 0xB8142D27);
        context.drawText(
                textRenderer,
                textRenderer.trimToWidth(SurveyCameraInput.HELP_PAN, visibleWidth),
                12,
                height - 37,
                INK,
                false);
        context.drawText(
                textRenderer,
                textRenderer.trimToWidth(SurveyCameraInput.HELP_ZOOM, visibleWidth),
                12,
                height - 26,
                MUTED,
                false);
        context.drawText(
                textRenderer,
                textRenderer.trimToWidth(SurveyCameraInput.HELP_ORBIT, visibleWidth),
                12,
                height - 15,
                MUTED,
                false);
        var task = SurveyCameraController.selectedTask();
        var fishPatch = panel == Panel.FISH ? SurveyFishPatches.selected() : null;
        var beaverSite = panel == Panel.BEAVERS ? SurveyBeaverSites.selected() : null;
        if (fishPatch != null) {
            var target = fishPatch.pos();
            String coordinates = "Fish patch: X " + target.getX() + "  Y " + target.getY() + "  Z " + target.getZ();
            fill(context, layout.coordinates(), 0xB8142D27);
            context.drawText(
                    textRenderer,
                    textRenderer.trimToWidth(coordinates, visibleWidth),
                    12,
                    height - 79,
                    SurveyFishPatches.COLOR,
                    false);
        } else if (beaverSite != null) {
            var target = beaverSite.forage();
            String coordinates = "Forage: X " + target.getX() + "  Y " + target.getY() + "  Z " + target.getZ();
            fill(context, layout.coordinates(), 0xB8142D27);
            context.drawText(
                    textRenderer,
                    textRenderer.trimToWidth(coordinates, visibleWidth),
                    12,
                    height - 79,
                    SurveyBeaverSites.color(beaverSite.suitability()),
                    false);
        } else if (panel != Panel.BEAVERS
                && panel != Panel.FISH
                && task != null
                && !task.targets().isEmpty()) {
            var target = task.targets()
                    .get(Math.min(
                            SurveyCameraController.targetIndex(), task.targets().size() - 1));
            String coordinates = "Target " + (SurveyCameraController.targetIndex() + 1) + "/"
                    + task.targets().size() + "  X " + target.getX() + "  Z " + target.getZ();
            fill(context, layout.coordinates(), 0xB8142D27);
            context.drawText(
                    textRenderer, textRenderer.trimToWidth(coordinates, visibleWidth), 12, height - 79, GOLD, false);
        }
        String notice = SurveyCameraController.viewNotice();
        var rig = SurveyCameraController.rig();
        if (notice.isBlank() && rig != null && rig.overviewLimited())
            notice = "Full reach exceeds view distance. Pan or focus a target.";
        if (notice.isBlank())
            notice = panel == Panel.BEAVERS
                    ? "Beaver sites: select a bank. Blue: pool. Amber: dam/lodge. Brown: beaver earthworks."
                    : SurveyBeaverOverlay.notice();
        if (!notice.isBlank()) {
            int noticeY = SurveyCameraInput.noticeY(sideX), noticeWidth = Math.min(300, visibleWidth);
            var lines = wrapped(notice, noticeWidth);
            fill(context, layout.notice(lines.size()), 0xCE142D27);
            for (int i = 0; i < Math.min(4, lines.size()); i++)
                context.drawText(textRenderer, lines.get(i), 12, noticeY + i * 11, GOLD, false);
        }
        if (sizeMenuOpen) fill(context, layout.sizeMenu(), 0xFF142D27);
        super.render(context, mouseX, mouseY, delta);
    }

    private void fill(DrawContext context, SurveyScreenLayout.Rect rect, int color) {
        context.fill(rect.x(), rect.y(), rect.right(), rect.bottom(), color);
    }

    private void clipContent(DrawContext context) {
        var rect = layout.content();
        context.enableScissor(rect.x(), rect.y(), rect.right(), rect.bottom());
    }

    private int offerHeight(RiverkeeperRewardService.Offer offer, int inner) {
        return 37
                + wrapped(offer.title(), inner - 12).size() * 11
                + wrapped(offer.description(), inner - 12).size() * 11;
    }

    private void renderRewards(DrawContext context, RestorationPayload data, int mouseX, int mouseY) {
        int inner = sideWidth - 24;
        String intro = REWARDS_INTRO;
        int introHeight = wrapped(intro, inner).size() * 11 + 14;
        contentHeight = introHeight
                + RiverkeeperRewardService.OFFERS.stream()
                        .mapToInt(o -> offerHeight(o, inner))
                        .sum()
                + 10;
        scroll = Math.clamp(scroll, 0, Math.max(0, contentHeight - (contentBottom - contentTop)));
        clipContent(context);
        int y = drawWrapped(context, intro, sideX + 12, contentTop - scroll + 2, inner, MUTED) + 12;
        for (var offer : RiverkeeperRewardService.OFFERS) {
            int h = offerHeight(offer, inner);
            boolean can = data.marks() >= offer.cost();
            if (y + h >= contentTop && y < contentBottom) {
                context.fill(sideX + 7, y, width - 14, y + h - 5, 0xFF1D392F);
                context.fill(sideX + 7, y, sideX + 10, y + h - 5, can ? 0xFF91BE83 : 0xFF506154);
                int yy = drawWrapped(context, offer.title(), sideX + 15, y + 6, inner - 12, INK);
                drawWrapped(context, offer.description(), sideX + 15, yy + 3, inner - 12, MUTED);
                int by = y + h - 25;
                context.fill(sideX + 15, by, width - 22, by + 16, can ? 0xFF385E45 : 0xFF263F34);
                int needed = offer.cost() - data.marks();
                String price = can
                        ? "Redeem · " + offer.cost() + (offer.cost() == 1 ? " Mark" : " Marks")
                        : "Need " + needed + (needed == 1 ? " more Mark" : " more Marks");
                context.drawText(
                        textRenderer,
                        textRenderer.trimToWidth(price, inner - 20),
                        sideX + 20,
                        by + 4,
                        can ? GOLD : MUTED,
                        false);
            }
            y += h;
        }
        context.disableScissor();
        renderScrollbar(context);
    }

    private boolean clickReward(double x, double y) {
        if (actionCooldown > 0) return true;
        int inner = sideWidth - 24;
        String intro = REWARDS_INTRO;
        int row = contentTop - scroll + 2 + wrapped(intro, inner).size() * 11 + 12;
        for (var offer : RiverkeeperRewardService.OFFERS) {
            int h = offerHeight(offer, inner);
            if (y >= row + h - 25 && y < row + h - 9 && x >= sideX + 15 && x < width - 22) {
                var data = SurveyCameraController.data();
                if (data != null && data.marks() >= offer.cost()) {
                    ClientPlayNetworking.send(new RestorationActionPayload(
                            data.session(), data.table(), RestorationActionPayload.REDEEM, 0, offer.key()));
                    actionCooldown = 20;
                    updateButtons();
                }
                return true;
            }
            row += h;
        }
        return true;
    }

    private static final String BEAVER_LEGEND =
            "Green: suitable. Amber: needs trees. Red: not suitable. Grey: terrain unknown.\n\n"
                    + "Blue outlines show the proposed pool; amber outlines show its dam and lodge.\n\n"
                    + "The table checks a selection of banks in this reach. Refresh after changing trees, structures or terrain.";

    private record BeaverLine(OrderedText text, int color) {}

    private List<BeaverLine> beaverHeader(int innerWidth) {
        List<BeaverLine> lines = new ArrayList<>();
        appendBeaverLines(lines, "BEAVER SITES", innerWidth, GOLD);
        appendBeaverLines(lines, SurveyBeaverSites.progress(), innerWidth, INK);
        var data = SurveyBeaverSites.data();
        if (data != null && !data.notice().isBlank()) appendBeaverLines(lines, data.notice(), innerWidth, MUTED);
        if (!SurveyBeaverSites.sites().isEmpty())
            appendBeaverLines(lines, "Select a bank to inspect its forage position.", innerWidth, MUTED);
        return lines;
    }

    private List<BeaverLine> beaverCard(BeaverSitesPayload.Site site, int index, boolean selected, int innerWidth) {
        List<BeaverLine> lines = new ArrayList<>();
        appendBeaverLines(
                lines,
                (index + 1) + ". " + SurveyBeaverSites.label(site),
                innerWidth,
                SurveyBeaverSites.color(site.suitability()));
        var pos = site.forage();
        appendBeaverLines(lines, "X " + pos.getX() + "   Y " + pos.getY() + "   Z " + pos.getZ(), innerWidth, INK);
        if (selected) {
            if (!site.reason().isBlank()) appendBeaverLines(lines, site.reason(), innerWidth, MUTED);
            if ((site.suitability() == BeaverSitesPayload.SUITABLE
                            || site.suitability() == BeaverSitesPayload.NEEDS_TREES)
                    && site.poolCells() > 0) {
                appendBeaverLines(lines, "Proposed pool: " + site.poolCells() + " blocks", innerWidth, MUTED);
                appendBeaverLines(lines, "Planned work: " + site.work() + " block changes", innerWidth, MUTED);
                if (site.earthworks() > 0) {
                    appendBeaverLines(lines, "Beavers will reshape this bank:", innerWidth, GOLD);
                    if (site.bankWork() > 0)
                        appendBeaverLines(
                                lines,
                                "Raise banks / lodge footing: " + site.bankWork() + " mud blocks",
                                innerWidth,
                                MUTED);
                    if (site.excavateWork() > 0)
                        appendBeaverLines(
                                lines,
                                "Grade soil / cut access: " + site.excavateWork() + " blocks",
                                innerWidth,
                                MUTED);
                    if (site.clearWork() > 0)
                        appendBeaverLines(
                                lines, "Clear small plants: " + site.clearWork() + " blocks", innerWidth, MUTED);
                }
                var lodge = site.lodge();
                appendBeaverLines(
                        lines,
                        "Lodge: X " + lodge.getX() + "  Y " + lodge.getY() + "  Z " + lodge.getZ(),
                        innerWidth,
                        MUTED);
            }
            appendBeaverLines(lines, SurveyBeaverSites.placementInstruction(site), innerWidth, GOLD);
        } else appendBeaverLines(lines, "Select to inspect", innerWidth, MUTED);
        return lines;
    }

    private void appendBeaverLines(List<BeaverLine> lines, String text, int innerWidth, int color) {
        for (var line : wrapped(text, innerWidth)) lines.add(new BeaverLine(line, color));
    }

    private int beaverCardHeight(BeaverSitesPayload.Site site, int index, boolean selected, int innerWidth) {
        return beaverCard(site, index, selected, innerWidth).size() * 11 + 16;
    }

    private void renderBeaverSites(DrawContext context, int mouseX, int mouseY) {
        int innerWidth = sideWidth - 30;
        var header = beaverHeader(innerWidth);
        var sites = SurveyBeaverSites.sites();
        int selected = SurveyBeaverSites.selectedIndex();
        contentHeight =
                header.size() * 11 + 16 + wrapped(BEAVER_LEGEND, innerWidth).size() * 11 + 14;
        for (int i = 0; i < sites.size(); i++)
            contentHeight += beaverCardHeight(sites.get(i), i, i == selected, innerWidth);
        scroll = Math.clamp(scroll, 0, Math.max(0, contentHeight - (contentBottom - contentTop)));
        clipContent(context);
        int y = contentTop - scroll + 4;
        for (var line : header) {
            context.drawText(textRenderer, line.text(), sideX + 14, y, line.color(), false);
            y += 11;
        }
        y += 12;
        for (int i = 0; i < sites.size(); i++) {
            var site = sites.get(i);
            var lines = beaverCard(site, i, i == selected, innerWidth);
            int cardHeight = lines.size() * 11 + 16;
            if (y + cardHeight >= contentTop && y < contentBottom) {
                boolean hover =
                        mouseX >= sideX + 7 && mouseX <= width - 14 && mouseY >= y && mouseY < y + cardHeight - 4;
                context.fill(
                        sideX + 7,
                        y,
                        width - 14,
                        y + cardHeight - 4,
                        i == selected ? 0xFF294C3D : hover ? 0xFF294239 : 0xFF1D392F);
                context.fill(sideX + 7, y, sideX + 10, y + cardHeight - 4, SurveyBeaverSites.color(site.suitability()));
                int textY = y + 6;
                for (var line : lines) {
                    context.drawText(textRenderer, line.text(), sideX + 15, textY, line.color(), false);
                    textY += 11;
                }
            }
            y += cardHeight;
        }
        drawWrapped(context, BEAVER_LEGEND, sideX + 14, y + 4, innerWidth, MUTED);
        context.disableScissor();
        renderScrollbar(context);
    }

    private boolean clickBeaverSite(double mouseY) {
        int innerWidth = sideWidth - 30;
        int y = contentTop - scroll + beaverHeader(innerWidth).size() * 11 + 16;
        var sites = SurveyBeaverSites.sites();
        int selected = SurveyBeaverSites.selectedIndex();
        for (int i = 0; i < sites.size(); i++) {
            int rowHeight = beaverCardHeight(sites.get(i), i, i == selected, innerWidth);
            if (mouseY >= y && mouseY < y + rowHeight - 4) {
                SurveyBeaverSites.select(i);
                scrollToBeaverSelection();
                updateButtons();
                return true;
            }
            y += rowHeight;
        }
        return true;
    }

    private void scrollToBeaverSelection() {
        int selected = SurveyBeaverSites.selectedIndex();
        if (selected < 0) return;
        int innerWidth = sideWidth - 30;
        int before = beaverHeader(innerWidth).size() * 11 + 16;
        var sites = SurveyBeaverSites.sites();
        for (int i = 0; i < selected; i++) before += beaverCardHeight(sites.get(i), i, false, innerWidth);
        scroll = before;
    }

    private List<BeaverLine> fishHeader(int innerWidth) {
        List<BeaverLine> lines = new ArrayList<>();
        appendBeaverLines(lines, "FISH ABUNDANCE", innerWidth, SurveyFishPatches.COLOR);
        var data = SurveyFishPatches.data();
        appendBeaverLines(
                lines, data == null ? "Reading linked fishery scanners..." : data.notice(), innerWidth, MUTED);
        if (data != null && !data.patches().isEmpty()) {
            appendBeaverLines(
                    lines,
                    data.patches().size() + " patches · " + data.scanners() + " linked scanners",
                    innerWidth,
                    INK);
            appendBeaverLines(
                    lines,
                    "Gold areas show productive water. Select a patch to inspect its catch bonus.",
                    innerWidth,
                    MUTED);
        }
        return lines;
    }

    private List<BeaverLine> fishCard(
            dev.riversandroots.network.FisherySurveyPayload.PatchView patch,
            int index,
            boolean selected,
            int innerWidth) {
        List<BeaverLine> lines = new ArrayList<>();
        appendBeaverLines(
                lines, (index + 1) + ". " + SurveyFishPatches.label(patch), innerWidth, SurveyFishPatches.COLOR);
        appendBeaverLines(lines, "Abundance: " + patch.score() + "/100", innerWidth, INK);
        appendBeaverLines(lines, SurveyFishPatches.bonus(patch), innerWidth, GOLD);
        if (selected) {
            var pos = patch.pos();
            var station = patch.station();
            appendBeaverLines(lines, "X " + pos.getX() + "  Y " + pos.getY() + "  Z " + pos.getZ(), innerWidth, INK);
            appendBeaverLines(lines, "Fishing radius: " + patch.radius() + " blocks", innerWidth, MUTED);
            appendBeaverLines(lines, "Fishery: X " + station.getX() + "  Z " + station.getZ(), innerWidth, MUTED);
            appendBeaverLines(
                    lines, "Boats earn this scanner bonus while fishing inside the patch.", innerWidth, MUTED);
        }
        return lines;
    }

    private void renderFishPatches(DrawContext context, int mouseX, int mouseY) {
        int inner = sideWidth - 30, selected = SurveyFishPatches.selectedIndex();
        var header = fishHeader(inner);
        var patches = SurveyFishPatches.patches();
        contentHeight = header.size() * 11 + 16;
        for (int i = 0; i < patches.size(); i++)
            contentHeight += fishCard(patches.get(i), i, i == selected, inner).size() * 11 + 16;
        scroll = Math.clamp(scroll, 0, Math.max(0, contentHeight - (contentBottom - contentTop)));
        clipContent(context);
        int y = contentTop - scroll + 4;
        for (var line : header) {
            context.drawText(textRenderer, line.text(), sideX + 14, y, line.color(), false);
            y += 11;
        }
        y += 12;
        for (int i = 0; i < patches.size(); i++) {
            var lines = fishCard(patches.get(i), i, i == selected, inner);
            int h = lines.size() * 11 + 16;
            if (y + h >= contentTop && y < contentBottom) {
                boolean hover = mouseX >= sideX + 7 && mouseX <= width - 14 && mouseY >= y && mouseY < y + h - 4;
                context.fill(
                        sideX + 7,
                        y,
                        width - 14,
                        y + h - 4,
                        i == selected ? 0xFF4B4930 : hover ? 0xFF394336 : 0xFF1D392F);
                context.fill(sideX + 7, y, sideX + 10, y + h - 4, SurveyFishPatches.COLOR);
                int textY = y + 6;
                for (var line : lines) {
                    context.drawText(textRenderer, line.text(), sideX + 15, textY, line.color(), false);
                    textY += 11;
                }
            }
            y += h;
        }
        context.disableScissor();
        renderScrollbar(context);
    }

    private boolean clickFishPatch(double mouseY) {
        int inner = sideWidth - 30, y = contentTop - scroll + fishHeader(inner).size() * 11 + 16;
        var patches = SurveyFishPatches.patches();
        int selected = SurveyFishPatches.selectedIndex();
        for (int i = 0; i < patches.size(); i++) {
            int h = fishCard(patches.get(i), i, i == selected, inner).size() * 11 + 16;
            if (mouseY >= y && mouseY < y + h - 4) {
                SurveyFishPatches.select(i);
                scrollToFishSelection();
                updateButtons();
                return true;
            }
            y += h;
        }
        return true;
    }

    private void scrollToFishSelection() {
        int selected = SurveyFishPatches.selectedIndex();
        if (selected < 0) return;
        int inner = sideWidth - 30, before = fishHeader(inner).size() * 11 + 16;
        var patches = SurveyFishPatches.patches();
        for (int i = 0; i < selected; i++)
            before += fishCard(patches.get(i), i, false, inner).size() * 11 + 16;
        scroll = before;
    }

    private void renderScrollbar(DrawContext context) {
        int viewport = Math.max(1, contentBottom - contentTop);
        if (contentHeight <= viewport) return;
        int thumb = Math.min(viewport, Math.max(12, viewport * viewport / contentHeight));
        int offset = (viewport - thumb) * scroll / Math.max(1, contentHeight - viewport);
        context.fill(width - 12, contentTop, width - 10, contentBottom, 0xFF355145);
        context.fill(width - 12, contentTop + offset, width - 10, contentTop + offset + thumb, 0xFF9DBB9A);
    }

    private void renderTasks(DrawContext context, RestorationPayload data, int mouseX, int mouseY) {
        int innerWidth = sideWidth - 24;
        contentHeight = totalContentHeight(data, innerWidth);
        scroll = Math.clamp(scroll, 0, Math.max(0, contentHeight - (contentBottom - contentTop)));
        clipContent(context);
        int y = contentTop - scroll;
        if (data.tasks().isEmpty()) {
            String message = data.message().isBlank()
                    ? "Place this table beside a river or wetland. The survey follows connected surface water."
                    : data.message();
            drawWrapped(context, message, sideX + 10, y + 5, innerWidth, MUTED);
        } else {
            for (int i = 0; i < data.tasks().size(); i++) {
                var task = data.tasks().get(i);
                boolean selected = i == SurveyCameraController.selectedIndex();
                int height = taskHeight(task, selected, innerWidth);
                if (y + height >= contentTop && y < contentBottom) {
                    boolean hover = mouseX >= sideX + 7 && mouseX <= width - 14 && mouseY >= y && mouseY < y + height;
                    context.fill(
                            sideX + 7,
                            y,
                            width - 14,
                            y + height - 4,
                            selected ? 0xFF294C3D : hover ? 0xFF294239 : 0xFF1D392F);
                    int accent = task.complete() ? 0xFF92CA82 : 0xFF000000 | task.color() & 0xFFFFFF;
                    context.fill(sideX + 7, y, sideX + 10, y + height - 4, accent);
                    List<OrderedText> title = wrapped((i + 1) + ". " + task.title(), innerWidth - 8);
                    int textY = y + 6;
                    for (OrderedText line : title) {
                        context.drawText(textRenderer, line, sideX + 15, textY, INK, false);
                        textY += 11;
                    }
                    String progress = task.complete()
                            ? "HEALTHY · " + task.current() + " / " + task.required()
                            : task.current() + " / " + task.required();
                    context.drawText(
                            textRenderer,
                            textRenderer.trimToWidth(progress, innerWidth - 8),
                            sideX + 15,
                            textY + 2,
                            accent,
                            false);
                    textY += 16;
                    if (!task.rewardText().isBlank())
                        textY = drawWrapped(
                                        context,
                                        task.rewardText(),
                                        sideX + 15,
                                        textY,
                                        innerWidth - 8,
                                        task.rewardState() == RestorationPayload.TASK_REWARD_EARNED ? GOLD : MUTED)
                                + 2;
                    if (selected) {
                        textY = drawWrapped(context, task.instructions(), sideX + 15, textY + 2, innerWidth - 8, MUTED);
                        if (!task.targets().isEmpty())
                            context.drawText(
                                    textRenderer,
                                    textRenderer.trimToWidth(
                                            SurveyTaskTracker.isTracking(data, task)
                                                    ? "Tracked for fieldwork"
                                                    : "Highlighted in world",
                                            innerWidth - 8),
                                    sideX + 15,
                                    textY + 6,
                                    GOLD,
                                    false);
                    }
                }
                y += height;
            }
            drawWrapped(context, footer(data), sideX + 12, y + 8, innerWidth, MUTED);
        }
        context.disableScissor();
        renderScrollbar(context);
    }

    private int totalContentHeight(RestorationPayload data, int innerWidth) {
        if (data.tasks().isEmpty())
            return wrapped(
                                            data.message().isBlank()
                                                    ? "Place this table beside a river or wetland. The survey follows connected surface water."
                                                    : data.message(),
                                            innerWidth)
                                    .size()
                            * 11
                    + 10;
        int total = 0;
        for (int i = 0; i < data.tasks().size(); i++)
            total += taskHeight(data.tasks().get(i), i == SurveyCameraController.selectedIndex(), innerWidth);
        return total + wrapped(footer(data), innerWidth).size() * 11 + 18;
    }

    private String footer(RestorationPayload data) {
        String footer = data.message();
        if (!data.tierMessage().isBlank()) footer += "\n\n" + data.tierMessage();
        if (!data.rewardTitle().isBlank())
            footer += "\n\nReward: " + data.rewardTitle() + "\n" + data.rewardDescription();
        if (data.unloadedEdges())
            footer +=
                    "\n\nSome connected water is unloaded. Track an improvement and explore that bank to update its survey.";
        if (data.limited())
            footer += "\nThe highlighted water is the selected section within this survey's area limit.";
        var rig = SurveyCameraController.rig();
        if (rig != null && rig.overviewLimited())
            footer +=
                    "\n\nThe full reach exceeds the current live view distance. Pan or focus individual sites. A higher Minecraft render distance can show a wider overview where server chunks are available.";
        return footer
                + "\n\nTrack an improvement to keep its sites highlighted while you work. Your character remains at the table until you close this view.";
    }

    private int taskHeight(RestorationPayload.TaskView task, boolean selected, int innerWidth) {
        int height = wrapped("12. " + task.title(), innerWidth - 8).size() * 11 + 29;
        if (!task.rewardText().isBlank())
            height += wrapped(task.rewardText(), innerWidth - 8).size() * 11 + 2;
        if (selected)
            height += wrapped(task.instructions(), innerWidth - 8).size() * 11
                    + 8
                    + (task.targets().isEmpty() ? 0 : 17);
        return height;
    }

    private List<OrderedText> wrapped(String text, int width) {
        return textRenderer.wrapLines(Text.literal(text), Math.max(40, width));
    }

    private int drawWrapped(DrawContext context, String text, int x, int y, int width, int color) {
        for (OrderedText line : wrapped(text, width)) {
            context.drawText(textRenderer, line, x, y, color, false);
            y += 11;
        }
        return y;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (sizeMenuOpen) {
            if (layout.sizeMenu().contains(mouseX, mouseY)) {
                // The open chooser owns its rectangle; underlying tabs must not
                // intercept a click intended for one of its later-added options.
                for (var option : sizeOptions) if (option.mouseClicked(mouseX, mouseY, button)) return true;
                return true;
            }
            if (layout.size().contains(mouseX, mouseY)) {
                setSizeMenu(false);
                return true;
            }
            setSizeMenu(false);
        }
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (panel == Panel.REWARDS && button == 0 && mouseX >= sideX && mouseY >= contentTop && mouseY < contentBottom)
            return clickReward(mouseX, mouseY);
        if (panel == Panel.BEAVERS
                && button == 0
                && mouseX >= sideX + 7
                && mouseX <= width - 14
                && mouseY >= contentTop
                && mouseY < contentBottom) return clickBeaverSite(mouseY);
        if (panel == Panel.FISH
                && button == 0
                && mouseX >= sideX + 7
                && mouseX <= width - 14
                && mouseY >= contentTop
                && mouseY < contentBottom) return clickFishPatch(mouseY);
        var data = SurveyCameraController.data();
        if (panel == Panel.CHALLENGES
                && button == 0
                && data != null
                && mouseX >= sideX + 7
                && mouseX <= width - 14
                && mouseY >= contentTop
                && mouseY < contentBottom) {
            int y = contentTop - scroll;
            for (int i = 0; i < data.tasks().size(); i++) {
                int h = taskHeight(data.tasks().get(i), i == SurveyCameraController.selectedIndex(), sideWidth - 24);
                if (mouseY >= y && mouseY < y + h) {
                    SurveyCameraController.selectTask(i);
                    updateButtons();
                    int prefix = 0;
                    for (int j = 0; j < i; j++)
                        prefix += taskHeight(data.tasks().get(j), false, sideWidth - 24);
                    scroll = prefix;
                    return true;
                }
                y += h;
            }
            return true;
        }
        var view = viewport();
        if (mouseX >= view.left() && mouseX < view.right() && mouseY >= view.top() && mouseY < view.bottom())
            return cameraInput.beginDrag(button, mouseX, mouseY);
        return false;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (cameraInput.release(button, mouseX, mouseY).handled()) return true;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (cameraInput.drag(button, deltaX, deltaY, height)) return true;
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (mouseX >= sideX)
            scroll = Math.clamp(
                    scroll - (int) (verticalAmount * 24), 0, Math.max(0, contentHeight - (contentBottom - contentTop)));
        else zoom(verticalAmount);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && sizeMenuOpen) {
            setSizeMenu(false);
            return true;
        }
        if (SurveyTaskTracker.matchesClearKey(keyCode, scanCode)) {
            SurveyTaskTracker.clear(client, true);
            updateButtons();
            return true;
        }
        if (cameraInput.keyPressed(keyCode)) return true;
        if (keyCode == GLFW.GLFW_KEY_R) {
            requestRefresh();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_F) {
            focusNext();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        if (cameraInput.keyReleased(keyCode)) return true;
        return super.keyReleased(keyCode, scanCode, modifiers);
    }

    @Override
    public void close() {
        if (client != null) client.setScreen(null);
    }

    @Override
    public void removed() {
        cameraInput.clear();
        if (client != null) SurveyCameraController.removed(client, this);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
