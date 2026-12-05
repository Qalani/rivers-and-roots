package dev.riversandroots.restoration.core;

/**
 * Everything the table, HUD and messages say or draw differently for one ecosystem.
 *
 * @param surveyTitle the survey camera's heading
 * @param unitLabel what a measured column is called, such as "water blocks"
 * @param outlineColour the measured outline's colour
 * @param showsRiverTabs whether the Beavers and Fish tabs apply
 * @param qualityNoun the start of the uplift message, such as "River" in "River quality improved by …"
 * @param idleMessage the table's message before its first survey
 * @param scanningMessage the table's message while surveying
 * @param noHabitatMessage the table's message when nothing measurable is found at the anchor
 * @param busyMessage the table's message when the world's survey queue is full
 * @param explorationTitle the title of the task that completes an unfinished survey
 * @param frontierInstruction how to finish an unfinished survey in the field
 * @param incompleteSurveyMessage the table's message while its survey is unfinished
 * @param explorationColour the colour of the exploration task
 * @param rewardDescription how this ecosystem's Marks are earned
 * @param claimFirstMessage the start of the message when a claim needs a complete survey first
 * @param revisitMessage the message when a claim needs fresher field observations
 */
public record SurveyStyle(
        String surveyTitle,
        String unitLabel,
        int outlineColour,
        boolean showsRiverTabs,
        String qualityNoun,
        String idleMessage,
        String scanningMessage,
        String noHabitatMessage,
        String busyMessage,
        String explorationTitle,
        String frontierInstruction,
        String incompleteSurveyMessage,
        int explorationColour,
        String rewardDescription,
        String claimFirstMessage,
        String revisitMessage) {}
