/**
    predict4java: An SDP4 / SGP4 library for satellite orbit predictions

    Copyright (C)  2004-2026  David A. B. Johnson, G4DPZ.

    Permission is hereby granted, free of charge, to any person obtaining a copy
    of this software and associated documentation files (the "Software"), to deal
    in the Software without restriction, including without limitation the rights
    to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
    copies of the Software, and to permit persons to whom the Software is
    furnished to do so, subject to the following conditions:

    The above copyright notice and this permission notice shall be included in all
    copies or substantial portions of the Software.

    THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
    IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
    FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
    AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
    LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
    OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
    SOFTWARE.
 */
package uk.me.g4dpz.satellite.rotator;

import org.joda.time.DateTime;
import org.junit.Test;
import uk.me.g4dpz.satellite.AbstractSatelliteTestBase;
import uk.me.g4dpz.satellite.GroundStationPosition;
import uk.me.g4dpz.satellite.PassGeometry;
import uk.me.g4dpz.satellite.PassPredictor;
import uk.me.g4dpz.satellite.PassSample;
import uk.me.g4dpz.satellite.SatPassTime;
import uk.me.g4dpz.satellite.TLE;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Comprehensive unit tests for {@link RotatorPassPlanner}, {@link RotatorPassPlan},
 * and {@link RotatorCapabilities}.
 */
public class RotatorPassPlannerTest extends AbstractSatelliteTestBase {

    @Test
    public void testShortNorthGrazeOn360RotatorAbsorbsWithoutUnwind() {
        final PassGeometry pass = PassGeometry.fromSamples(Arrays.asList(
                new PassSample(0L, 5.0, 5.0),
                new PassSample(10_000L, 1.0, 20.0),
                new PassSample(20_000L, 359.2, 35.0),
                new PassSample(30_000L, 1.0, 20.0),
                new PassSample(40_000L, 5.0, 5.0)));

        final RotatorCapabilities caps = RotatorCapabilities.builder()
                .maxAzimuthDeg(360.0)
                .maxElevationDeg(90.0)
                .overshootAbsorptionDeg(1.0)
                .build();

        final RotatorPassPlan plan = RotatorPassPlanner.plan(pass, caps);
        assertEquals(RotatorPassBranch.NORMAL_PRIMARY, plan.getBranch());
        assertEquals(0, plan.getUnwindCount());
        assertEquals(1, plan.getAbsorbedOvershootPoints());
        assertEquals(0.0, plan.getPlannedCommands().get(2).getCommandAzimuthDeg(), 1e-6);
        assertTrue(plan.getPlannedCommands().get(2).isOvershootClamped());

        // Live mapping clamps inside margin and leaves deep drift unclamped
        final RotatorCommand liveGraze = plan.mapLive(359.2, 35.0);
        assertEquals(0.0, liveGraze.getCommandAzimuthDeg(), 1e-6);
        assertTrue(liveGraze.isOvershootClamped());

        final RotatorCommand liveDeep = plan.mapLive(350.0, 35.0);
        assertEquals(350.0, liveDeep.getCommandAzimuthDeg(), 1e-6);
        assertFalse(liveDeep.isOvershootClamped());
    }

    @Test
    public void testDeepNorthCrossingOn360RotatorUnwindsAtNorthWithoutClamping() {
        final PassGeometry pass = PassGeometry.fromSamples(Arrays.asList(
                new PassSample(0L, 20.0, 2.0),
                new PassSample(10_000L, 10.0, 25.0),
                new PassSample(20_000L, 350.0, 45.0),
                new PassSample(30_000L, 330.0, 25.0),
                new PassSample(40_000L, 320.0, 8.0)));

        final RotatorCapabilities caps = RotatorCapabilities.builder()
                .maxAzimuthDeg(360.0)
                .maxElevationDeg(90.0)
                .overshootAbsorptionDeg(1.0)
                .build();

        final RotatorPassPlan plan = RotatorPassPlanner.plan(pass, caps);
        assertEquals(RotatorPassBranch.NORMAL_PRIMARY, plan.getBranch());
        assertEquals(1, plan.getUnwindCount());
        assertEquals(0, plan.getAbsorbedOvershootPoints());
        assertTrue(plan.hasUnwindSplit());
        // Stop crossing between 10 deg (t=10s) and 350 deg (t=20s) occurs at t=15s
        assertEquals(15_000L, plan.getUnwindTimeMillis());
        assertEquals(2.0, plan.mapLive(14_000L, 2.0, 35.0).getCommandAzimuthDeg(), 1e-6);
        assertEquals(358.0, plan.mapLive(16_000L, 358.0, 35.0).getCommandAzimuthDeg(), 1e-6);

        // Live mapping with timestamps reproduces the planned split cleanly
        for (int i = 0; i < pass.getSampleCount(); i++) {
            final PassSample s = pass.getSamples().get(i);
            final RotatorCommand live = plan.mapLive(s.getTimeMillis(), s.getAzimuthDeg(), s.getElevationDeg());
            assertEquals(plan.getPlannedCommands().get(i).getCommandAzimuthDeg(),
                    live.getCommandAzimuthDeg(), 1e-6);
        }
    }

    @Test
    public void testDualStop450PassWithoutFlipPlacesUnwindAtLowestFeasibleElevation() {
        // Feasible unwind splits on [0, 450]:
        //   t=10s (el max(5,10)=10 deg), t=20s (el 60 deg), t=30s (el 60 deg), t=40s (el max(30,5)=30 deg)
        final PassGeometry pass = PassGeometry.fromSamples(Arrays.asList(
                new PassSample(0L, 350.0, 5.0),
                new PassSample(10_000L, 0.0, 10.0),
                new PassSample(20_000L, 45.0, 60.0),
                new PassSample(30_000L, 90.0, 30.0),
                new PassSample(40_000L, 100.0, 5.0)));

        final RotatorCapabilities caps = RotatorCapabilities.builder()
                .maxAzimuthDeg(450.0)
                .maxElevationDeg(90.0)
                .allowFlip(false)
                .overshootAbsorptionDeg(1.0)
                .build();

        final RotatorPassPlan plan = RotatorPassPlanner.plan(pass, caps);
        assertEquals(1, plan.getUnwindCount());
        assertTrue(plan.hasUnwindSplit());
        assertEquals("Unwind must be placed at the lowest-elevation feasible point (t=10s)",
                10_000L, plan.getUnwindTimeMillis());

        for (int i = 0; i < pass.getSampleCount(); i++) {
            final PassSample s = pass.getSamples().get(i);
            final RotatorCommand live = plan.mapLive(s.getTimeMillis(), s.getAzimuthDeg(), s.getElevationDeg());
            assertEquals(plan.getPlannedCommands().get(i).getCommandAzimuthDeg(),
                    live.getCommandAzimuthDeg(), 1e-6);
        }
    }

    @Test
    public void test450RotatorAos80DescendingThroughNorthUsesExtendedFromStart() {
        final PassGeometry pass = PassGeometry.fromSamples(Arrays.asList(
                new PassSample(0L, 80.0, 5.0),
                new PassSample(30_000L, 50.0, 25.0),
                new PassSample(60_000L, 40.0, 45.0),
                new PassSample(90_000L, 0.0, 30.0),
                new PassSample(120_000L, 340.0, 5.0)));

        final RotatorCapabilities caps = RotatorCapabilities.builder()
                .maxAzimuthDeg(450.0)
                .maxElevationDeg(90.0)
                .build();

        final RotatorPassPlan plan = RotatorPassPlanner.plan(pass, caps);
        assertEquals(RotatorPassBranch.NORMAL_EXTENDED, plan.getBranch());
        assertEquals(0, plan.getUnwindCount());
        assertEquals(440.0, plan.getPlannedCommands().get(0).getCommandAzimuthDeg(), 1e-6);
        assertEquals(360.0, plan.getPlannedCommands().get(3).getCommandAzimuthDeg(), 1e-6);
        assertEquals(340.0, plan.getPlannedCommands().get(4).getCommandAzimuthDeg(), 1e-6);
    }

    @Test
    public void test450DualStopPassFlipsWhenAllowedAndNeverFlipsWhenDisabled() {
        final PassGeometry pass = PassGeometry.fromSamples(Arrays.asList(
                new PassSample(0L, 350.0, 5.0),
                new PassSample(30_000L, 0.0, 20.0),
                new PassSample(60_000L, 45.0, 45.0),
                new PassSample(90_000L, 90.0, 20.0),
                new PassSample(120_000L, 100.0, 5.0)));

        final RotatorCapabilities flipEnabled = RotatorCapabilities.builder()
                .maxAzimuthDeg(450.0)
                .maxElevationDeg(180.0)
                .allowFlip(true)
                .build();

        final RotatorPassPlan flippedPlan = RotatorPassPlanner.plan(pass, flipEnabled);
        assertEquals(RotatorPassBranch.FLIPPED_PRIMARY, flippedPlan.getBranch());
        assertEquals(0, flippedPlan.getUnwindCount());
        assertEquals(170.0, flippedPlan.getPlannedCommands().get(0).getCommandAzimuthDeg(), 1e-6);
        assertEquals(175.0, flippedPlan.getPlannedCommands().get(0).getCommandElevationDeg(), 1e-6);
        assertEquals(280.0, flippedPlan.getPlannedCommands().get(4).getCommandAzimuthDeg(), 1e-6);

        final RotatorCapabilities flipDisabled = RotatorCapabilities.builder()
                .maxAzimuthDeg(450.0)
                .maxElevationDeg(180.0)
                .allowFlip(false)
                .build();

        final RotatorPassPlan normalPlan = RotatorPassPlanner.plan(pass, flipDisabled);
        assertFalse(normalPlan.getBranch().usesFlippedElevation());
        assertEquals(1, normalPlan.getUnwindCount());
        for (final RotatorCommand cmd : normalPlan.getPlannedCommands()) {
            assertFalse(cmd.isFlipped());
            assertTrue("Elevation must never exceed 90 deg when flip is disabled",
                    cmd.getCommandElevationDeg() <= 90.0 + 1e-9);
        }
    }

    @Test
    public void test450OvershootAt91DegClampsAt450InPlanAndMapLive() {
        final PassGeometry pass = PassGeometry.fromSamples(Arrays.asList(
                new PassSample(0L, 350.0, 5.0),
                new PassSample(30_000L, 0.0, 25.0),
                new PassSample(60_000L, 45.0, 45.0),
                new PassSample(90_000L, 90.0, 25.0),
                new PassSample(120_000L, 91.0, 5.0)));

        final RotatorCapabilities caps = RotatorCapabilities.builder()
                .maxAzimuthDeg(450.0)
                .maxElevationDeg(90.0)
                .overshootAbsorptionDeg(1.0)
                .build();

        final RotatorPassPlan plan = RotatorPassPlanner.plan(pass, caps);
        assertEquals(RotatorPassBranch.NORMAL_EXTENDED, plan.getBranch());
        assertEquals(0, plan.getUnwindCount());
        assertEquals(1, plan.getAbsorbedOvershootPoints());
        assertEquals(450.0, plan.getPlannedCommands().get(4).getCommandAzimuthDeg(), 1e-6);
        assertTrue(plan.getPlannedCommands().get(4).isOvershootClamped());

        // MapLive must also recognise 91 deg as 451 deg -> clamp to 450 deg (not jump to 91 deg)
        final RotatorCommand liveOvershoot = plan.mapLive(91.0, 5.0);
        assertEquals(450.0, liveOvershoot.getCommandAzimuthDeg(), 1e-6);
        assertTrue(liveOvershoot.isOvershootClamped());

        // Unexpected drift far past 450 deg falls back unclamped
        final RotatorCommand liveFarDrift = plan.mapLive(110.0, 5.0);
        assertEquals(110.0, liveFarDrift.getCommandAzimuthDeg(), 1e-6);
        assertFalse(liveFarDrift.isOvershootClamped());
    }

    @Test
    public void testStartPositionPreferenceBetweenPrimaryAndExtended() {
        final PassGeometry pass = PassGeometry.fromSamples(Arrays.asList(
                new PassSample(0L, 10.0, 5.0),
                new PassSample(30_000L, 30.0, 35.0),
                new PassSample(60_000L, 50.0, 5.0)));

        final RotatorCapabilities nearExtended = RotatorCapabilities.builder()
                .maxAzimuthDeg(450.0)
                .startAzimuthDeg(380.0)
                .build();
        final RotatorPassPlan extendedPlan = RotatorPassPlanner.plan(pass, nearExtended);
        assertEquals(RotatorPassBranch.NORMAL_EXTENDED, extendedPlan.getBranch());
        assertEquals(370.0, extendedPlan.getPlannedCommands().get(0).getCommandAzimuthDeg(), 1e-6);

        final RotatorCapabilities nearPrimary = RotatorCapabilities.builder()
                .maxAzimuthDeg(450.0)
                .startAzimuthDeg(0.0)
                .build();
        final RotatorPassPlan primaryPlan = RotatorPassPlanner.plan(pass, nearPrimary);
        assertEquals(RotatorPassBranch.NORMAL_PRIMARY, primaryPlan.getBranch());
        assertEquals(10.0, primaryPlan.getPlannedCommands().get(0).getCommandAzimuthDeg(), 1e-6);
    }

    @Test
    public void testNoGratuitousFlipOnContinuousFo29OverlapPass() {
        final PassGeometry fo29 = PassGeometry.fromSamples(Arrays.asList(
                new PassSample(0L, 20.0, 5.0),
                new PassSample(60_000L, 0.0, 35.0),
                new PassSample(120_000L, 340.0, 40.0),
                new PassSample(180_000L, 232.0, 5.0)));

        final RotatorCapabilities caps = RotatorCapabilities.builder()
                .maxAzimuthDeg(450.0)
                .maxElevationDeg(180.0)
                .allowFlip(true)
                .startAzimuthDeg(200.0)
                .build();

        final RotatorPassPlan plan = RotatorPassPlanner.plan(fo29, caps);
        assertEquals(RotatorPassBranch.NORMAL_EXTENDED, plan.getBranch());
        assertEquals(0, plan.getUnwindCount());
        assertEquals(380.0, plan.mapLive(20.0, 5.0).getCommandAzimuthDeg(), 1e-6);
        assertEquals(232.0, plan.mapLive(232.0, 5.0).getCommandAzimuthDeg(), 1e-6);
    }

    @Test
    public void testSouthEndStopAbsorbsSmallOvershoot() {
        final PassGeometry southGraze = PassGeometry.fromSamples(Arrays.asList(
                new PassSample(0L, 175.0, 10.0),
                new PassSample(10_000L, 179.5, 25.0),
                new PassSample(20_000L, 180.7, 30.0),
                new PassSample(30_000L, 179.0, 20.0),
                new PassSample(40_000L, 175.0, 10.0)));

        final RotatorCapabilities caps = RotatorCapabilities.builder()
                .maxAzimuthDeg(360.0)
                .azimuthEndStopDeg(180.0)
                .overshootAbsorptionDeg(1.0)
                .build();

        final RotatorPassPlan plan = RotatorPassPlanner.plan(southGraze, caps);
        assertEquals(RotatorPassBranch.NORMAL_PRIMARY, plan.getBranch());
        assertEquals(0, plan.getUnwindCount());
        assertEquals(1, plan.getAbsorbedOvershootPoints());
        assertEquals(180.0, plan.getPlannedCommands().get(2).getCommandAzimuthDeg(), 1e-6);
        for (final RotatorCommand cmd : plan.getPlannedCommands()) {
            assertTrue(cmd.getCommandAzimuthDeg() >= 0.0 && cmd.getCommandAzimuthDeg() < 360.0);
        }
    }

    @Test
    public void testElevationClippingAndAzimuthOnly() {
        final PassGeometry pass = PassGeometry.fromSamples(Arrays.asList(
                new PassSample(0L, 90.0, -3.0),
                new PassSample(10_000L, 100.0, 45.0),
                new PassSample(20_000L, 110.0, 95.0)));

        final RotatorCapabilities clippedCaps = RotatorCapabilities.builder()
                .minElevationDeg(0.0)
                .maxElevationDeg(90.0)
                .build();
        final RotatorPassPlan clippedPlan = RotatorPassPlanner.plan(pass, clippedCaps);
        assertEquals(0.0, clippedPlan.getPlannedCommands().get(0).getCommandElevationDeg(), 1e-9);
        assertEquals(90.0, clippedPlan.getPlannedCommands().get(2).getCommandElevationDeg(), 1e-9);

        final RotatorCapabilities azOnlyCaps = RotatorCapabilities.builder()
                .azimuthOnly(true)
                .maxElevationDeg(180.0)
                .allowFlip(true)
                .allowOverTheTop(true)
                .build();
        final RotatorPassPlan azOnlyPlan = RotatorPassPlanner.plan(pass, azOnlyCaps);
        assertFalse(azOnlyPlan.getBranch().usesFlippedElevation());
        for (final RotatorCommand cmd : azOnlyPlan.getPlannedCommands()) {
            assertEquals(0.0, cmd.getCommandElevationDeg(), 1e-9);
        }
    }

    @Test
    public void testZenithKeyholeOverTheTopEliminatesSlewLoss() {
        // Synthetic South->North pass grazing 1.5 deg east of zenith (maxEl = 88.5 deg)
        // Over 400 s, track along x = sin(1.5 deg) east, y = cos(1.5 deg) * cos(theta)
        final List<PassSample> samples = new ArrayList<PassSample>();
        final double offsetRad = Math.toRadians(1.5);
        final int totalSec = 400;
        for (int s = 0; s <= totalSec; s++) {
            final double u = (s - 200.0) / 200.0; // -1 (south) to +1 (north)
            final double alongRad = u * Math.toRadians(88.0);
            final double east = Math.sin(offsetRad);
            final double north = Math.cos(offsetRad) * Math.sin(alongRad);
            final double up = Math.cos(offsetRad) * Math.cos(alongRad);

            final double azDeg = PassPredictor.normalizeAzimuthDeg(Math.toDegrees(Math.atan2(east, north)));
            final double elDeg = Math.toDegrees(Math.asin(Math.max(-1.0, Math.min(1.0, up))));
            samples.add(new PassSample(s * 1000L, azDeg, elDeg));
        }
        final PassGeometry zenithPass = PassGeometry.fromSamples(samples);
        assertTrue("Synthetic zenith pass must exceed 88 deg", zenithPass.getMaxElevationDeg() > 88.0);
        assertTrue("Synthetic zenith pass must exceed 3 deg/s az rate",
                zenithPass.getMaxAzimuthRateDegPerSec() > 10.0);

        // Whole-pass flip alone cannot reduce slew rate on a non-stop zenith pass
        final RotatorCapabilities wholePassFlipOnly = RotatorCapabilities.builder()
                .maxAzimuthDeg(360.0)
                .maxElevationDeg(180.0)
                .allowFlip(true)
                .allowOverTheTop(false)
                .slewRateDegPerSec(3.0)
                .build();
        final RotatorPassPlan wholePassPlan = RotatorPassPlanner.plan(zenithPass, wholePassFlipOnly);
        assertEquals(RotatorPassBranch.NORMAL_PRIMARY, wholePassPlan.getBranch());
        assertTrue("Whole-pass tracking should suffer slew loss through zenith",
                wholePassPlan.getEstimatedSignalLossSec() > 5.0);

        // Over-the-top smoothly crosses el=90 deg with zero azimuth slew and <= 2 deg pointing error
        final RotatorCapabilities overTheTopCaps = RotatorCapabilities.builder()
                .maxAzimuthDeg(360.0)
                .maxElevationDeg(180.0)
                .allowFlip(true)
                .allowOverTheTop(true)
                .keyholeThresholdDeg(80.0)
                .maxOverTheTopPointingErrorDeg(5.0)
                .slewRateDegPerSec(3.0)
                .startAzimuthDeg(180.0)
                .build();
        final RotatorPassPlan ottPlan = RotatorPassPlanner.plan(zenithPass, overTheTopCaps);
        assertEquals(RotatorPassBranch.OVER_THE_TOP_NORMAL_TO_FLIPPED, ottPlan.getBranch());
        assertEquals(0, ottPlan.getUnwindCount());
        assertEquals(0.0, ottPlan.getEstimatedSignalLossSec(), 1e-6);
        assertEquals(0.0, ottPlan.getTotalAzimuthTravelDeg(), 1e-6);
        assertTrue("Pointing error should stay within 2 deg", ottPlan.getMaxPointingErrorDeg() <= 2.0);
        assertTrue(ottPlan.getPlannedCommands().get(0).getCommandElevationDeg() < 10.0);
        assertEquals(90.0, ottPlan.getPlannedCommands().get(200).getCommandElevationDeg(), 1.0);
        assertTrue(ottPlan.getPlannedCommands().get(400).getCommandElevationDeg() > 170.0);

        // Pre-AOS and post-LOS negative elevations must clip smoothly to 0 and 180 (no snap)
        final RotatorCommand preAos = ottPlan.mapLive(180.0, -2.0);
        assertEquals(0.0, preAos.getCommandElevationDeg(), 1e-6);
        final RotatorCommand postLos = ottPlan.mapLive(0.0, -2.0);
        assertEquals(180.0, postLos.getCommandElevationDeg(), 1e-6);
    }

    @Test
    public void testEndToEndRealSgp4PassPlanning() throws Exception {
        final TLE tle = new TLE(LEO_TLE);
        final GroundStationPosition qth = new GroundStationPosition(52.4670, -2.0220, 200.0);
        final PassPredictor predictor = new PassPredictor(tle, qth);
        final SatPassTime pass = predictor.nextSatPass(new DateTime(EPOCH).toDate(), false, true);
        final PassGeometry geometry = predictor.analyzePass(pass);

        final RotatorCapabilities caps = RotatorCapabilities.builder()
                .maxAzimuthDeg(450.0)
                .maxElevationDeg(90.0)
                .slewRateDegPerSec(3.0)
                .build();

        final RotatorPassPlan plan = RotatorPassPlanner.plan(geometry, caps);
        assertEquals(geometry.getSampleCount(), plan.getPlannedCommands().size());
        assertEquals(0, plan.getUnwindCount());

        for (int i = 0; i < geometry.getSampleCount(); i += 30) {
            final PassSample s = geometry.getSamples().get(i);
            final RotatorCommand live = plan.mapLive(s.getTimeMillis(), s.getAzimuthDeg(), s.getElevationDeg());
            assertEquals(plan.getPlannedCommands().get(i).getCommandAzimuthDeg(),
                    live.getCommandAzimuthDeg(), 1e-6);
            assertEquals(plan.getPlannedCommands().get(i).getCommandElevationDeg(),
                    live.getCommandElevationDeg(), 1e-6);
        }
    }

    @Test
    public void testPerformance1200PointPassUnder5Ms() {
        final List<PassSample> samples = new ArrayList<PassSample>(1200);
        for (int i = 0; i < 1200; i++) {
            final double frac = i / 1199.0;
            final double az = PassPredictor.normalizeAzimuthDeg(350.0 + frac * 120.0);
            final double el = Math.sin(frac * Math.PI) * 85.0;
            samples.add(new PassSample(i * 1000L, az, el));
        }
        final PassGeometry geometry = PassGeometry.fromSamples(samples);
        final RotatorCapabilities caps = RotatorCapabilities.builder()
                .maxAzimuthDeg(450.0)
                .maxElevationDeg(180.0)
                .allowFlip(true)
                .allowOverTheTop(true)
                .build();

        // Warmup JIT
        for (int i = 0; i < 50; i++) {
            RotatorPassPlanner.plan(geometry, caps);
        }

        final long startNs = System.nanoTime();
        final int runs = 20;
        for (int i = 0; i < runs; i++) {
            RotatorPassPlanner.plan(geometry, caps);
        }
        final double avgMs = (System.nanoTime() - startNs) / 1e6 / runs;
        assertTrue("Expected < 5 ms per 1200-pt plan, got " + avgMs + " ms", avgMs < 5.0);
    }

    @Test
    public void testWide360OverlapPassTimestampedMapLiveSelectsExactTurn() {
        // Continuous 450 deg profile [90, 180, 270, 0, 90] -> planned [90, 180, 270, 360, 450]
        final PassGeometry pass = PassGeometry.fromSamples(Arrays.asList(
                new PassSample(0L, 90.0, 5.0),
                new PassSample(100_000L, 180.0, 35.0),
                new PassSample(200_000L, 270.0, 60.0),
                new PassSample(300_000L, 0.0, 35.0),
                new PassSample(400_000L, 90.0, 5.0)));

        final RotatorCapabilities caps = RotatorCapabilities.builder()
                .maxAzimuthDeg(450.0)
                .maxElevationDeg(90.0)
                .startAzimuthDeg(90.0)
                .build();

        final RotatorPassPlan plan = RotatorPassPlanner.plan(pass, caps);
        assertEquals(RotatorPassBranch.NORMAL_EXTENDED, plan.getBranch());
        assertEquals(0, plan.getUnwindCount());
        assertEquals(90.0, plan.getPlannedCommands().get(0).getCommandAzimuthDeg(), 1e-6);
        assertEquals(450.0, plan.getPlannedCommands().get(4).getCommandAzimuthDeg(), 1e-6);

        // Timestamped mapLive must return 90 deg at start and 450 deg at end (no unplanned unwind)
        assertEquals(90.0, plan.mapLive(0L, 90.0, 5.0).getCommandAzimuthDeg(), 1e-6);
        assertEquals(450.0, plan.mapLive(400_000L, 90.0, 5.0).getCommandAzimuthDeg(), 1e-6);
        assertEquals(405.0, plan.mapLive(350_000L, 45.0, 20.0).getCommandAzimuthDeg(), 1e-6);
    }

    @Test
    public void testSlewLossSimulationCarriesUnwindLagAcrossTail() {
        // 350 -> 0 unwind over 1 s at 3 deg/s, followed by 20 s of 1 deg/s commands (0 -> 20).
        // Axis cannot finish the 350 deg unwind in 21 s, so all 21 s must be counted as loss.
        final List<PassSample> samples = new ArrayList<PassSample>();
        samples.add(new PassSample(0L, 350.0, 10.0));
        for (int s = 1; s <= 21; s++) {
            samples.add(new PassSample(s * 1000L, s - 1.0, 10.0));
        }
        final PassGeometry pass = PassGeometry.fromSamples(samples);

        final RotatorCapabilities caps = RotatorCapabilities.builder()
                .maxAzimuthDeg(360.0)
                .maxElevationDeg(90.0)
                .slewRateDegPerSec(3.0)
                .overshootAbsorptionDeg(0.0)
                .build();

        final RotatorPassPlan plan = RotatorPassPlanner.plan(pass, caps);
        assertEquals(1, plan.getUnwindCount());
        assertEquals("Rate-limited axis lag must carry across the 20 s tail",
                21.0, plan.getEstimatedSignalLossSec(), 1e-6);
    }

    @Test
    public void testPartialIntervalCatchUpRecoveryTimeIncludedInSignalLoss() {
        // 350 -> 1 unwind over 1 s at 3 deg/s (349 deg mechanical jump), followed by a single
        // 116 s stationary interval at 1 deg. Total recovery time is 349 / 3 = 116.333 s
        // (1 s + 115.333 s within the second interval).
        final PassGeometry pass = PassGeometry.fromSamples(Arrays.asList(
                new PassSample(0L, 350.0, 10.0),
                new PassSample(1_000L, 1.0, 10.0),
                new PassSample(117_000L, 1.0, 10.0)));

        final RotatorCapabilities caps = RotatorCapabilities.builder()
                .maxAzimuthDeg(360.0)
                .maxElevationDeg(90.0)
                .slewRateDegPerSec(3.0)
                .overshootAbsorptionDeg(0.0)
                .build();

        final RotatorPassPlan plan = RotatorPassPlanner.plan(pass, caps);
        assertEquals(1, plan.getUnwindCount());
        assertEquals(349.0 / 3.0, plan.getEstimatedSignalLossSec(), 1e-3);
    }

    @Test
    public void testValueClassesAndValidationGuards() {
        final RotatorCommand c1 = new RotatorCommand(120.0, 45.0, 120.0, false, false, 0.0);
        final RotatorCommand c2 = new RotatorCommand(120.0, 45.0, 120.0, false, false, 0.0);
        final RotatorCommand c3 = new RotatorCommand(300.0, 135.0, 120.0, true, false, 0.5);

        assertEquals(c1, c2);
        assertEquals(c1.hashCode(), c2.hashCode());
        assertFalse(c1.equals(c3));
        assertFalse(c1.equals("other"));
        assertEquals(120.0, c3.getCompassAzimuthDeg(), 1e-9);
        assertTrue(c1.toString().contains("120.00"));

        assertTrue(RotatorPassBranch.FLIPPED_EXTENDED.isExtended());
        assertTrue(RotatorPassBranch.FLIPPED_EXTENDED.startsFlipped());
        assertTrue(RotatorPassBranch.OVER_THE_TOP_FLIPPED_TO_NORMAL.startsFlipped());
        assertFalse(RotatorPassBranch.OVER_THE_TOP_NORMAL_TO_FLIPPED.startsFlipped());
        assertTrue(RotatorPassBranch.OVER_THE_TOP_NORMAL_TO_FLIPPED.isOverTheTop());

        final RotatorCapabilities caps = RotatorCapabilities.builder()
                .maxAzimuthDeg(450.0)
                .azimuthSlewRateDegPerSec(4.0)
                .elevationSlewRateDegPerSec(2.0)
                .startAzimuthDeg(30.0)
                .startElevationDeg(10.0)
                .build();
        assertEquals(450.0, caps.getMaxAzimuthDeg(), 1e-9);
        assertEquals(4.0, caps.getAzimuthSlewRateDegPerSec(), 1e-9);
        assertEquals(2.0, caps.getElevationSlewRateDegPerSec(), 1e-9);
        assertEquals(10.0, caps.getStartElevationDeg(), 1e-9);

        final PassGeometry simple = PassGeometry.fromSamples(Arrays.asList(
                new PassSample(0L, 40.0, 15.0),
                new PassSample(10_000L, 50.0, 25.0)));
        final RotatorPassPlan plan = RotatorPassPlanner.plan(simple, caps);
        assertEquals(simple, plan.getPassGeometry());
        assertEquals(caps, plan.getCapabilities());
        assertEquals(0.0, plan.getTotalClampErrorDeg(), 1e-9);
        assertTrue(plan.getPrePositionLeadTimeSec() >= 7.5);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testCapabilitiesRejectsInvalidSlewRate() {
        RotatorCapabilities.builder().slewRateDegPerSec(0.0).build();
    }

    @Test(expected = IllegalArgumentException.class)
    public void testCapabilitiesRejectsInvalidMaxAzimuth() {
        RotatorCapabilities.builder().maxAzimuthDeg(180.0).build();
    }

    @Test
    public void testOverTheTopExtendedBandSelectionAndErrorRejection() {
        // Synthetic North->South pass grazing 1.5 deg east of zenith (AOS ~ 1 deg, LOS ~ 179 deg)
        final List<PassSample> samples = new ArrayList<PassSample>();
        final double offsetRad = Math.toRadians(1.5);
        for (int s = 0; s <= 400; s++) {
            final double u = (s - 200.0) / 200.0;
            final double alongRad = -u * Math.toRadians(88.0); // +88 (north) -> -88 (south)
            final double east = Math.sin(offsetRad);
            final double north = Math.cos(offsetRad) * Math.sin(alongRad);
            final double up = Math.cos(offsetRad) * Math.cos(alongRad);
            final double azDeg = PassPredictor.normalizeAzimuthDeg(Math.toDegrees(Math.atan2(east, north)));
            final double elDeg = Math.toDegrees(Math.asin(Math.max(-1.0, Math.min(1.0, up))));
            samples.add(new PassSample(s * 1000L, azDeg, elDeg));
        }
        final PassGeometry zenithPass = PassGeometry.fromSamples(samples);

        // On 450 deg mount starting near 365 deg, over-the-top chooses the extended 360+ plane
        final RotatorCapabilities extendedOtt = RotatorCapabilities.builder()
                .maxAzimuthDeg(450.0)
                .maxElevationDeg(180.0)
                .allowFlip(true)
                .allowOverTheTop(true)
                .keyholeThresholdDeg(80.0)
                .maxOverTheTopPointingErrorDeg(5.0)
                .slewRateDegPerSec(3.0)
                .startAzimuthDeg(365.0)
                .build();
        final RotatorPassPlan ottPlan = RotatorPassPlanner.plan(zenithPass, extendedOtt);
        assertTrue(ottPlan.getBranch().isOverTheTop());
        assertTrue("Over-the-top plane should use extended band near 360 deg",
                ottPlan.getPlannedCommands().get(0).getCommandAzimuthDeg() >= 360.0);

        // Tight pointing error cap (0.5 deg < 1.5 deg offset) rejects over-the-top cleanly
        final RotatorCapabilities tightErrCaps = RotatorCapabilities.builder()
                .maxAzimuthDeg(360.0)
                .maxElevationDeg(180.0)
                .allowFlip(true)
                .allowOverTheTop(true)
                .keyholeThresholdDeg(80.0)
                .maxOverTheTopPointingErrorDeg(0.5)
                .slewRateDegPerSec(3.0)
                .build();
        final RotatorPassPlan rejectedPlan = RotatorPassPlanner.plan(zenithPass, tightErrCaps);
        assertFalse(rejectedPlan.getBranch().isOverTheTop());
    }

    @Test
    public void testMultiTurnSpiralUsesFallbackWrappedPlan() {
        // Synthetic >720 deg spiral cannot be resolved with 0 or 1 unwind; exercises fallback path
        final List<PassSample> samples = new ArrayList<PassSample>();
        for (int i = 0; i <= 24; i++) {
            final double az = PassPredictor.normalizeAzimuthDeg(i * 45.0); // 1080 deg total sweep
            samples.add(new PassSample(i * 10_000L, az, 30.0));
        }
        final PassGeometry spiral = PassGeometry.fromSamples(samples);
        final RotatorCapabilities caps = RotatorCapabilities.builder()
                .maxAzimuthDeg(360.0)
                .maxElevationDeg(90.0)
                .overshootAbsorptionDeg(0.0)
                .build();

        final RotatorPassPlan plan = RotatorPassPlanner.plan(spiral, caps);
        assertEquals(spiral.getSampleCount(), plan.getPlannedCommands().size());
        assertTrue(plan.getUnwindCount() >= 2);
    }

    @Test
    public void testMapLiveEdgeCasesSingleSamplePreAosPostLosAndSplitFallback() {
        // Single-sample pass
        final PassGeometry single = PassGeometry.fromSamples(
                java.util.Collections.singletonList(new PassSample(10_000L, 45.0, 30.0)));
        final RotatorPassPlan singlePlan = RotatorPassPlanner.plan(single, RotatorCapabilities.builder().build());
        assertEquals(45.0, singlePlan.mapLive(5_000L, 45.0, 30.0).getCommandAzimuthDeg(), 1e-6);
        assertEquals(45.0, singlePlan.mapLive(20_000L, 45.0, 30.0).getCommandAzimuthDeg(), 1e-6);

        // Discontinuous split plan: timestamp-free mapLive + pre-AOS / post-LOS timestamps
        final PassGeometry splitPass = PassGeometry.fromSamples(Arrays.asList(
                new PassSample(10_000L, 350.0, 5.0),
                new PassSample(20_000L, 0.0, 10.0),
                new PassSample(30_000L, 45.0, 60.0),
                new PassSample(40_000L, 90.0, 30.0),
                new PassSample(50_000L, 100.0, 5.0)));
        final RotatorPassPlan splitPlan = RotatorPassPlanner.plan(
                splitPass,
                RotatorCapabilities.builder().maxAzimuthDeg(450.0).allowFlip(false).build());
        assertTrue(splitPlan.hasUnwindSplit());
        assertEquals(350.0, splitPlan.mapLive(350.0, 5.0).getCommandAzimuthDeg(), 1e-6);
        assertEquals(45.0, splitPlan.mapLive(45.0, 60.0).getCommandAzimuthDeg(), 1e-6);
        assertEquals(350.0, splitPlan.mapLive(5_000L, 350.0, 5.0).getCommandAzimuthDeg(), 1e-6);
        assertEquals(100.0, splitPlan.mapLive(60_000L, 100.0, 5.0).getCommandAzimuthDeg(), 1e-6);
        assertEquals(350.0, splitPlan.mapLive(15_000L, 350.0, 7.0).getCommandAzimuthDeg(), 1e-6);

        // Non-finite mapLive rejected
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                singlePlan.mapLive(Double.NaN, 10.0);
            }
        });
    }

    @Test
    public void testNullPlannerArgsCommandSelfEqualsAndRemainingCapabilityGuards() {
        final RotatorCommand cmd = new RotatorCommand(90.0, 30.0, 90.0, false, false, 0.0);
        assertTrue(cmd.equals(cmd));

        final PassGeometry simple = PassGeometry.fromSamples(Arrays.asList(
                new PassSample(0L, 10.0, 10.0),
                new PassSample(10_000L, 20.0, 20.0)));
        final RotatorCapabilities valid = RotatorCapabilities.builder().build();

        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                RotatorPassPlanner.plan(null, valid);
            }
        });
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                RotatorPassPlanner.plan(simple, null);
            }
        });
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                RotatorCapabilities.builder().azimuthEndStopDeg(Double.NaN).build();
            }
        });
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                RotatorCapabilities.builder().minElevationDeg(50.0).maxElevationDeg(20.0).build();
            }
        });
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                RotatorCapabilities.builder().keyholeThresholdDeg(95.0).build();
            }
        });
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                RotatorCapabilities.builder().maxOverTheTopPointingErrorDeg(60.0).build();
            }
        });
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                RotatorCapabilities.builder().elevationSlewRateDegPerSec(-1.0).build();
            }
        });
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                RotatorCapabilities.builder().overshootAbsorptionDeg(-0.5).build();
            }
        });
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                RotatorCapabilities.builder().startAzimuthDeg(Double.POSITIVE_INFINITY).build();
            }
        });
    }

    private static void assertThrowsIllegalArg(final Runnable action) {
        try {
            action.run();
            org.junit.Assert.fail("Expected IllegalArgumentException");
        } catch (final IllegalArgumentException expected) {
            // expected
        }
    }
}
