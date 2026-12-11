package io.github.mekhontsev.magicdesk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PointerLandingTest {
    @Test
    public void slamsAgainstTheArrivalEdgeFirst() {
        assertEquals(new PointerLanding.Move(-PointerLanding.SLAM, 0, false),
                new PointerLanding(DisplayArrangement.Edge.LEFT, 10, 2400).start());
        assertEquals(new PointerLanding.Move(0, PointerLanding.SLAM, false),
                new PointerLanding(DisplayArrangement.Edge.BOTTOM, 10, 2400).start());
    }

    @Test
    public void convergesUnderAConstantAccelerationAndStepsInward() {
        final PointerLanding landing = new PointerLanding(DisplayArrangement.Edge.LEFT, 700, 2400);
        landing.start();
        float along = 100;
        PointerLanding.Move move = landing.onPosition(Math.round(along));
        int steps = 0;
        while (!move.done()) {
            assertEquals("corrections run along the arrival edge", 0f, move.dx(), 0f);
            along += move.dy() * 2.5f; // Android multiplies relative motion
            move = landing.onPosition(Math.round(along));
            steps++;
        }
        assertTrue("converged in " + steps + " steps", steps <= 2);
        assertTrue(Math.abs(along - 700) <= landing.tolerance());
        assertEquals("leaves the arrival strip", PointerLanding.INSET, move.dx(), 0f);
        assertNull(landing.onPosition(700));
    }

    @Test
    public void aLearnedGainLandsInOneCorrection() {
        // Measured on the tablet: about two pixels per unit on the accelerated path.
        final float android = 2.04f;
        final PointerLanding first = new PointerLanding(DisplayArrangement.Edge.RIGHT, 68, 2400);
        first.start();
        float along = 1202;
        PointerLanding.Move move = first.onPosition(Math.round(along));
        while (!move.done()) {
            along += move.dy() * android;
            move = first.onPosition(Math.round(along));
        }
        assertEquals(android, first.gain(), 0.05f);
        assertTrue(first.converged());

        final PointerLanding next = new PointerLanding(DisplayArrangement.Edge.LEFT, 1800, 2160, first.gain());
        next.start();
        along = 1080;
        move = next.onPosition(Math.round(along));
        along += move.dy() * android;
        assertTrue("the seeded landing needed another step", next.onPosition(Math.round(along)).done());
        assertTrue(Math.abs(along - 1800) <= next.tolerance());
    }

    @Test
    public void theUsersOwnMotionDoesNotSkewTheGain() {
        final PointerLanding landing = new PointerLanding(DisplayArrangement.Edge.LEFT, 1000, 2400, 2f);
        landing.start();
        PointerLanding.Move move = landing.onPosition(1100);
        assertEquals(-50f, move.dy(), 0.01f);
        // The user moved against the correction: no measurement, keep the known gain.
        landing.onPosition(1101);
        assertEquals(2f, landing.gain(), 0f);
        final PointerLanding small = new PointerLanding(DisplayArrangement.Edge.LEFT, 1000, 2400, 2f);
        small.start();
        small.onPosition(1030);
        // A 15-unit correction is too small to measure against the user's motion.
        small.onPosition(1028);
        assertEquals(2f, small.gain(), 0f);
    }

    @Test
    public void aSingleCorrectionIsBounded() {
        final PointerLanding landing = new PointerLanding(DisplayArrangement.Edge.TOP, 3700, 3840, 0.5f);
        landing.start();
        assertEquals(PointerLanding.MAX_CORRECTION, landing.onPosition(120).dx(), 0f);
    }

    @Test
    public void landsInsideSystemBarMarginsAtTheEndsOfAnEdge() {
        assertEquals(120, new PointerLanding(DisplayArrangement.Edge.LEFT, 0, 2400).target());
        assertEquals(2279, new PointerLanding(DisplayArrangement.Edge.LEFT, 2399, 2400).target());
        assertEquals(30, new PointerLanding(DisplayArrangement.Edge.TOP, 0, 600).target());
        assertEquals(900, new PointerLanding(DisplayArrangement.Edge.TOP, 900, 2400).target());
    }

    @Test
    public void timeoutAndStepLimitStillReleaseTheStrip() {
        final PointerLanding timedOut = new PointerLanding(DisplayArrangement.Edge.TOP, 50, 2400);
        timedOut.start();
        for (int push = 1; push < PointerLanding.MAX_PUSHES; push++) {
            assertEquals("an unanswered push repeats", new PointerLanding.Move(0, -PointerLanding.SLAM, false),
                    timedOut.onTimeout());
        }
        assertEquals(new PointerLanding.Move(0, PointerLanding.INSET, true), timedOut.onTimeout());
        assertTrue(!timedOut.reported());
        final PointerLanding answered = new PointerLanding(DisplayArrangement.Edge.TOP, 50, 2400);
        answered.start();
        answered.onPosition(400);
        assertEquals("after a report a timeout finishes", new PointerLanding.Move(0, PointerLanding.INSET, true),
                answered.onTimeout());
        final PointerLanding stuck = new PointerLanding(DisplayArrangement.Edge.RIGHT, 500, 2400);
        stuck.start();
        PointerLanding.Move move = null;
        for (int i = 0; i <= PointerLanding.MAX_STEPS; i++) move = stuck.onPosition(0);
        assertEquals(new PointerLanding.Move(-PointerLanding.INSET, 0, true), move);
        assertTrue("a landing stopped by its step limit taught a gain", !stuck.converged());
    }

    @Test
    public void anImpossibleGainSampleIsDiscarded() {
        final PointerLanding landing = new PointerLanding(DisplayArrangement.Edge.LEFT, 1034, 2400, 2f);
        landing.start();
        landing.onPosition(1198);
        // Measured on the tablet: the user's mouse reported before the correction applied.
        landing.onPosition(1189);
        assertEquals(2f, landing.gain(), 0f);
    }
}
