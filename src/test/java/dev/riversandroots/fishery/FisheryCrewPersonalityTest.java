package dev.riversandroots.fishery;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.util.math.random.Random;
import org.junit.jupiter.api.Test;

final class FisheryCrewPersonalityTest {
    @Test
    void allFourPersonalitiesHaveRecognisablePreferencesButStillUseAllEightExchanges() {
        int[][] counts = new int[4][10];
        for (var personality : FisheryCrewPersonality.values()) {
            Random random = Random.create(12202026);
            for (int n = 0; n < 16000; n++) counts[personality.id()][personality.chooseSocial(random, true)]++;
            for (int type = FisherySocialState.WAVE; type <= FisherySocialState.SHOW_CATCH; type++)
                assertTrue(
                        counts[personality.id()][type] > 250, "No personality is trapped in a single repeated script");
        }
        int[] shy = counts[FisheryCrewPersonality.SHY.id()], showOff = counts[FisheryCrewPersonality.SHOW_OFF.id()];
        int[] grumbler = counts[FisheryCrewPersonality.GRUMBLER.id()],
                storyteller = counts[FisheryCrewPersonality.STORYTELLER.id()];
        assertTrue(shy[FisherySocialState.NOD] > shy[FisherySocialState.CHEER] * 6);
        assertTrue(showOff[FisherySocialState.CHEER] + showOff[FisherySocialState.SHOW_CATCH] > 6500);
        assertTrue(grumbler[FisherySocialState.BANTER] + grumbler[FisherySocialState.SHRUG] > 7500);
        assertTrue(storyteller[FisherySocialState.CHAT] > storyteller[FisherySocialState.HAT_TIP] * 5);
    }

    @Test
    void emptyHandedCrewDoNotPretendToShowFishAndGreetingsNeverHoldTheRoute() {
        for (var personality : FisheryCrewPersonality.values()) {
            Random random = Random.create(7821);
            for (int n = 0; n < 2000; n++) {
                int social = personality.chooseSocial(random, false), greeting = personality.chooseGreeting(random);
                assertTrue(social >= FisherySocialState.WAVE && social <= FisherySocialState.SHRUG);
                assertTrue(greeting >= FisherySocialState.WAVE && greeting <= FisherySocialState.NOD);
            }
        }
    }

    @Test
    void repliesDifferAndEveryPersonalityKeepsBriefBoundedSocialPauses() {
        Random random = Random.create(1220);
        for (var personality : FisheryCrewPersonality.values())
            for (int n = 0; n < 1000; n++) {
                int variant = personality.chooseVariant(random), reply = personality.replyVariant(random, variant);
                assertTrue(variant >= 0 && variant < 4 && reply >= 0 && reply < 4);
                assertNotEquals(variant, reply);
                int cooldown = personality.socialCooldown(random);
                assertTrue(cooldown >= 360 && cooldown <= 1060);
                int type = personality.chooseSocial(random, true);
                assertTrue(
                        FisherySocialState.duration(type, variant) <= 108,
                        "Personality cannot create an endless storytelling pause");
            }
    }
}
