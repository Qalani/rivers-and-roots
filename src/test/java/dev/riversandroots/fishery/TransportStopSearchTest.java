package dev.riversandroots.fishery;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

final class TransportStopSearchTest {
    private record Stop(String label, String keywords) {}

    private static final List<Stop> STOPS = List.of(
            new Stop("1: Heron Wharf", "landing river skiff"),
            new Stop("2: Willow Quay", "landing river skiff"),
            new Stop("3: Reedmoor Halt", "depot road wagon"),
            new Stop("12: Old Heronry", "landing river skiff"),
            new Stop("13: Ash Yard", "depot road wagon"));

    private static List<String> search(String query) {
        return TransportStopSearch.filter(STOPS, query, Stop::label, Stop::keywords).stream()
                .map(Stop::label)
                .toList();
    }

    @Test
    void anEmptySearchKeepsEveryStopInItsOriginalOrder() {
        assertEquals(STOPS.stream().map(Stop::label).toList(), search(""));
        assertEquals(STOPS.size(), search("   ").size());
    }

    @Test
    void typedWordsNarrowTheListAndWholeWordsRankFirst() {
        assertEquals(List.of("1: Heron Wharf", "12: Old Heronry"), search("heron"));
        assertEquals(List.of("12: Old Heronry"), search("old her"));
        assertEquals(List.of("2: Willow Quay"), search("WILLOW"));
        assertTrue(search("nowhere").isEmpty());
    }

    @Test
    void aStopNumberFindsThatStopBeforeLongerNumbersStartingWithIt() {
        assertEquals("1: Heron Wharf", search("1").getFirst());
        assertEquals(List.of("3: Reedmoor Halt", "13: Ash Yard"), search("3"));
    }

    @Test
    void kindWordsAndAccentsAndApostrophesAllMatch() {
        assertEquals(List.of("3: Reedmoor Halt", "13: Ash Yard"), search("depot"));
        assertEquals(List.of("1: Heron Wharf", "12: Old Heronry"), search("héron"));
        assertTrue(TransportStopSearch.score("herons", "Heron's Rest", "") >= 0);
        assertEquals(-1, TransportStopSearch.score("wagon", "Willow Quay", "landing river skiff"));
        assertEquals(3, TransportStopSearch.score("linked", "Willow Quay", "landing linked"));
        assertEquals(-1, TransportStopSearch.score("linked", "Willow Quay", "landing unlinked"));
        assertEquals(3, TransportStopSearch.score("unl", "Willow Quay", "landing unlinked"));
    }

    @Test
    void routesOnlyJoinStopsOfTheSameKind() {
        assertTrue(TransportStopSearch.sameKind(false, false), "landing to landing");
        assertTrue(TransportStopSearch.sameKind(true, true), "depot to depot");
        assertFalse(TransportStopSearch.sameKind(true, false), "depot to landing");
        assertFalse(TransportStopSearch.sameKind(false, true), "landing to depot");
    }
}
