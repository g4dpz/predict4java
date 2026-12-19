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
package uk.me.g4dpz.satellite;

import org.joda.time.DateTime;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Tests for pole-crossing accuracy, peak refinement, and {@link PassGeometry}.
 */
public class PassGeometryTest extends AbstractSatelliteTestBase {

    private static final double DEG_TO_RAD = Math.PI / 180.0;

    @Test
    public void testFastNorthCrossingsAreNotMisreportedAsSouth() {
        assertEquals("north", PassPredictor.getPolePassed(340.0 * DEG_TO_RAD, 20.0 * DEG_TO_RAD));
        assertEquals("north", PassPredictor.getPolePassed(20.0 * DEG_TO_RAD, 340.0 * DEG_TO_RAD));
        assertEquals("north", PassPredictor.getPolePassed(320.0 * DEG_TO_RAD, 40.0 * DEG_TO_RAD));
        assertEquals("north", PassPredictor.getPolePassed(359.5 * DEG_TO_RAD, 0.5 * DEG_TO_RAD));
        assertEquals("north", PassPredictor.getPolePassed(0.5 * DEG_TO_RAD, 359.5 * DEG_TO_RAD));
    }

    @Test
    public void testSouthAndNonCrossings() {
        assertEquals("south", PassPredictor.getPolePassed(175.0 * DEG_TO_RAD, 185.0 * DEG_TO_RAD));
        assertEquals("south", PassPredictor.getPolePassed(185.0 * DEG_TO_RAD, 175.0 * DEG_TO_RAD));
        assertEquals("south", PassPredictor.getPolePassed(150.0 * DEG_TO_RAD, 210.0 * DEG_TO_RAD));
        assertEquals("none", PassPredictor.getPolePassed(10.0 * DEG_TO_RAD, 80.0 * DEG_TO_RAD));
        assertEquals("none", PassPredictor.getPolePassed(200.0 * DEG_TO_RAD, 260.0 * DEG_TO_RAD));
    }

    @Test
    public void testCrossesArbitraryAzimuth() {
        assertTrue(PassPredictor.crossesAzimuthDeg(85.0, 95.0, 90.0));
        assertTrue(PassPredictor.crossesAzimuthDeg(95.0, 85.0, 90.0));
        assertFalse(PassPredictor.crossesAzimuthDeg(10.0, 80.0, 90.0));
        assertTrue(PassPredictor.crossesAzimuthDeg(265.0, 275.0, 270.0));
    }

    @Test
    public void testRefinePassPeakMatchesExhaustiveOneSecondScan() throws Exception {
        final TLE tle = new TLE(LEO_TLE);
        final PassPredictor predictor = new PassPredictor(tle, GROUND_STATION);
        final Satellite sat = SatelliteFactory.createSatellite(tle);
        final Date start = new DateTime(EPOCH).toDate();
        final Date end = new Date(start.getTime() + 24L * 3600L * 1000L);

        final List<SatPassTime> passes = predictor.getPassesInWindow(start, end, true);
        assertFalse(passes.isEmpty());

        for (final SatPassTime refined : passes) {
            final long aosMs = refined.getStartTime().getTime();
            final long losMs = refined.getEndTime().getTime();
            double bestElDeg = -90.0;
            long bestTimeMs = aosMs;

            for (long t = aosMs; t <= losMs; t += 1000L) {
                final double elDeg = Math.toDegrees(sat.getPosition(GROUND_STATION, new Date(t)).getElevation());
                if (elDeg > bestElDeg) {
                    bestElDeg = elDeg;
                    bestTimeMs = t;
                }
            }

            assertEquals("Refined max elevation should match 1 s scan", bestElDeg, refined.getMaxEl(), 0.02);
            assertTrue("Refined TCA should be within 1 s of 1 s scan peak",
                    Math.abs(refined.getTCA().getTime() - bestTimeMs) <= 1000L);
        }
    }

    @Test
    public void testNextSatPassRefinePeakOptInPreservesCoarseDefault() throws Exception {
        final TLE tle = new TLE(LEO_TLE);
        final PassPredictor predictor = new PassPredictor(tle, GROUND_STATION);
        final Date epoch = new DateTime(EPOCH).toDate();

        final SatPassTime coarse = predictor.nextSatPass(epoch, false, false);
        final SatPassTime refined = predictor.nextSatPass(epoch, false, true);

        assertEquals(coarse.getStartTime(), refined.getStartTime());
        assertEquals(coarse.getEndTime(), refined.getEndTime());
        assertTrue(refined.getMaxEl() >= coarse.getMaxEl() - 1e-9);
    }

    @Test
    public void testAnalyzePassComputesGeometryOnRealPass() throws Exception {
        final TLE tle = new TLE(LEO_TLE);
        final PassPredictor predictor = new PassPredictor(tle, GROUND_STATION);
        final Date epoch = new DateTime(EPOCH).toDate();

        // Third pass in testNextSatPass reaches ~69.3 deg and crosses south
        SatPassTime pass = predictor.nextSatPass(epoch);
        pass = predictor.nextSatPass(pass.getStartTime());
        pass = predictor.nextSatPass(pass.getStartTime());

        final PassGeometry geometry = predictor.analyzePass(pass);
        assertTrue(geometry.getSampleCount() > 500);
        assertTrue(geometry.crossesSouth());
        assertFalse(geometry.crossesNorth());
        assertTrue(geometry.getMaxElevationDeg() >= pass.getMaxEl() - 1e-6);
        assertTrue(geometry.getAzimuthSpanDeg() > 120.0);
        assertTrue(geometry.getMaxAzimuthRateDegPerSec() > 0.2);
    }

    @Test
    public void testSyntheticPassGeometryTracksBothCrossingsAndRates() {
        final List<PassSample> samples = Arrays.asList(
                new PassSample(0L, 350.0, 5.0),
                new PassSample(1000L, 10.0, 40.0),
                new PassSample(2000L, 90.0, 85.0),
                new PassSample(3000L, 175.0, 40.0),
                new PassSample(4000L, 195.0, 5.0));

        final PassGeometry geometry = PassGeometry.fromSamples(samples);
        assertTrue(geometry.crossesNorth());
        assertTrue(geometry.crossesSouth());
        assertTrue(geometry.crossesAzimuth(90.0));
        assertFalse(geometry.crossesAzimuth(270.0));
        assertEquals(85.0, geometry.getMaxElevationDeg(), 1e-9);
        assertEquals(2000L, geometry.getTcaMillis());
        assertEquals(205.0, geometry.getAzimuthSpanDeg(), 1e-9);
        assertEquals(85.0, geometry.getMaxAzimuthRateDegPerSec(), 1e-9);
        assertEquals(45.0, geometry.getMaxElevationRateDegPerSec(), 1e-9);
    }

    @Test(expected = IllegalArgumentException.class)
    public void testEmptySamplesRejected() {
        PassGeometry.fromSamples(Collections.<PassSample>emptyList());
    }

    @Test(expected = IllegalArgumentException.class)
    public void testUnsortedSamplesRejected() {
        PassGeometry.fromSamples(Arrays.asList(
                new PassSample(2000L, 10.0, 10.0),
                new PassSample(1000L, 20.0, 20.0)));
    }
}
