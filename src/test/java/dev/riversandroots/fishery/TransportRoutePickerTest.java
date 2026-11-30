package dev.riversandroots.fishery;

import static dev.riversandroots.fishery.TransportRoutePicker.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

final class TransportRoutePickerTest {
    private static final Key FIRST = new Key(1, 2), SECOND = new Key(1, 3), THIRD = new Key(2, 3);
    private static final Viewport VIEW = new Viewport(200, 100, 20, 10, 180, 90);

    @Test
    void linesCrossingTheViewRemainSelectableInsideTheMapOnly() {
        var line = project(new ClipPoint(-2, 0, 0, 1), new ClipPoint(2, 0, 0, 1), VIEW, List.of(FIRST));
        assertNotNull(line);
        assertEquals(20, line.ax(), 1e-8);
        assertEquals(180, line.bx(), 1e-8);
        assertEquals(50, line.ay(), 1e-8);
        assertEquals(
                List.of(FIRST),
                hits(List.of(line), 100, 53, 4).stream().map(Hit::key).toList());
        assertTrue(hits(List.of(line), 10, 50, 4).isEmpty());
    }

    @Test
    void nearPlaneAndBehindCameraClippingCannotCreateFalseSelections() {
        assertNull(project(new ClipPoint(0, 0, 0, -1), new ClipPoint(.5, 0, 0, -1), VIEW, List.of(FIRST)));
        assertNull(project(new ClipPoint(0, 0, -3, 1), new ClipPoint(.5, 0, -2, 1), VIEW, List.of(FIRST)));
        var line = project(new ClipPoint(-.1, 0, -2, 1), new ClipPoint(.5, 0, 0, 1), VIEW, List.of(FIRST));
        assertNotNull(line);
        assertEquals(120, line.ax(), 1e-8);
        assertEquals(150, line.bx(), 1e-8);
        assertTrue(hits(List.of(line), 100, 50, 3).isEmpty());
        assertEquals(1, hits(List.of(line), 130, 50, 3).size());
    }

    @Test
    void overlappingRoutesAllRemainAvailableOnceEachInDistanceOrder() {
        var segments = List.of(
                new Segment(0, 20, 100, 20, List.of(FIRST, SECOND)),
                new Segment(20, 20, 80, 20, List.of(FIRST)),
                new Segment(0, 25, 100, 25, List.of(THIRD)));
        var hits = hits(segments, 50, 21, 6);
        assertEquals(List.of(FIRST, SECOND, THIRD), hits.stream().map(Hit::key).toList());
        assertEquals(1, hits.getFirst().distance(), 1e-8);
        assertEquals(4, hits.getLast().distance(), 1e-8);
        assertTrue(hits(segments, 110, 21, 6).isEmpty());
    }

    @Test
    void zeroLengthAndInvalidSegmentsDoNotProducePhantomRoutes() {
        var dot = new Segment(20, 20, 20, 20, List.of(FIRST));
        assertEquals(1, hits(List.of(dot), 20, 21, 2).size());
        assertTrue(hits(List.of(dot), 30, 21, 2).isEmpty());
        assertNull(project(new ClipPoint(Double.NaN, 0, 0, 1), new ClipPoint(0, 0, 0, 1), VIEW, List.of(FIRST)));
        assertTrue(hits(List.of(dot), Double.NaN, 0, 6).isEmpty());
        assertTrue(hits(List.of(new Segment(Double.NaN, 20, 30, 20, List.of(FIRST))), 25, 20, 6)
                .isEmpty());
    }
}
