package dev.riversandroots.restoration.core;

import dev.riversandroots.restoration.RestorationTier;

/**
 * One ecosystem's numbers for a shared project size.
 *
 * @param range how far the survey reaches from the table
 * @param goalBudget the most goals a plan has, including the whole-habitat goal
 * @param maxColumns the survey's explicit safety capacity
 * @param minSpan the farthest measured column must be at least this far along the habitat
 * @param minColumns the measured columns needed, and the whole-habitat goal's new evidence
 * @param wholeHabitatTarget the quality the whole-habitat goal needs
 */
public record TierSpec(
        RestorationTier size,
        int range,
        int goalBudget,
        int maxColumns,
        int minSpan,
        int minColumns,
        int wholeHabitatTarget) {}
