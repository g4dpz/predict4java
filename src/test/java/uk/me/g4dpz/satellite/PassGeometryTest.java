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

    @Test
    public void testGetPassesInWindowBoundedOnEmptyWindowAndActiveMidPass() throws Exception {
        final TLE tle = new TLE(LEO_TLE);
        final PassPredictor predictor = new PassPredictor(tle, GROUND_STATION);
        final Date epoch = new DateTime(EPOCH).toDate();

        // First pass is 04:33:45 .. 04:41:00; a 10-minute window well before it must return empty
        // without unbounded forward searching.
        final Date emptyStart = new DateTime("2026-02-15T01:00:00Z").toDate();
        final Date emptyEnd = new DateTime("2026-02-15T01:10:00Z").toDate();
        final List<SatPassTime> emptyPasses = predictor.getPassesInWindow(emptyStart, emptyEnd, false);
        assertTrue(emptyPasses.isEmpty());
        assertTrue("Empty 10-min window should not search far past end",
                predictor.getIterationCount() < 20);

        // Start mid-pass during the first pass; the active pass must still be returned.
        final SatPassTime firstPass = predictor.nextSatPass(epoch);
        final Date midPassStart = new Date(firstPass.getStartTime().getTime() + 180_000L);
        final Date midPassEnd = new Date(firstPass.getEndTime().getTime() + 60_000L);
        final List<SatPassTime> activePasses = predictor.getPassesInWindow(midPassStart, midPassEnd, true);
        assertEquals(1, activePasses.size());
        assertEquals(firstPass.getStartTime(), activePasses.get(0).getStartTime());
        assertTrue(activePasses.get(0).getMaxEl() >= firstPass.getMaxEl() - 1e-6);
    }

    @Test
    public void testGetPassesInWindowHandlesLongMolniyaAndContinuousGeo() throws Exception {
        // Molniya satellite with long visibility arcs (~10 hours above horizon, ~12 hour period)
        final String[] molniyaTle = {
            "MOLNIYA 3-50",
            "1 25847U 99036A   26046.50000000 -.00000100  00000-0  00000-0 0  9995",
            "2 25847  63.4000 100.0000 7200000 270.0000  20.0000  2.00600000123456"
        };
        final PassPredictor molniyaPredictor = new PassPredictor(new TLE(molniyaTle), GROUND_STATION);
        final Date start = new DateTime(EPOCH).toDate();
        final Date end = new Date(start.getTime() + 36L * 3600L * 1000L);
        final List<SatPassTime> molniyaPasses = molniyaPredictor.getPassesInWindow(start, end, false);
        assertFalse("Molniya should produce visible passes over 36 h", molniyaPasses.isEmpty());

        // Start > 1/4 orbit (~3.5 h) into the first long Molniya pass to verify active-pass backtracking
        final SatPassTime firstMolniya = molniyaPasses.get(0);
        final long durationMs = firstMolniya.getEndTime().getTime() - firstMolniya.getStartTime().getTime();
        if (durationMs > 4L * 3600L * 1000L) {
            final Date lateMidStart = new Date(firstMolniya.getStartTime().getTime() + 4L * 3600L * 1000L);
            final Date lateMidEnd = new Date(firstMolniya.getEndTime().getTime() + 60_000L);
            final List<SatPassTime> overlapping = molniyaPredictor.getPassesInWindow(
                    lateMidStart, lateMidEnd, false);
            assertFalse("Active long pass overlapping start must not be skipped", overlapping.isEmpty());
            assertTrue(overlapping.get(0).getEndTime().after(lateMidStart));
        }

        // Continuously visible geostationary satellite (0 deg longitude, visible from UK)
        final String[] geoTle = {
            "GEO-TEST",
            "1 40000U 14001A   26046.00000000  .00000000  00000-0  00000-0 0  9999",
            "2 40000   0.0500   0.0000 0001000   0.0000   0.0000  1.00270000 10001"
        };
        final Satellite geoSat = SatelliteFactory.createSatellite(new TLE(geoTle));
        final GroundStationPosition subSatQth = new GroundStationPosition(
                0.0, Math.toDegrees(geoSat.getPosition(GROUND_STATION, start).getLongitude()), 0.0);
        final PassPredictor geoPredictor = new PassPredictor(new TLE(geoTle), subSatQth);
        final Date geoEnd = new Date(start.getTime() + 2L * 3600L * 1000L);
        final List<SatPassTime> geoPasses = geoPredictor.getPassesInWindow(start, geoEnd, false);
        assertEquals("Continuously visible GEO should return one window-clamped pass", 1, geoPasses.size());
        assertEquals(start, geoPasses.get(0).getStartTime());
        assertEquals(geoEnd, geoPasses.get(0).getEndTime());
    }

    @Test
    public void testPassSampleAndGeometryValueMethods() {
        final PassSample s1 = new PassSample(1000L, -10.0, 25.0);
        final PassSample s2 = new PassSample(1000L, 350.0, 25.0);
        final PassSample s3 = new PassSample(2000L, 10.0, 40.0);

        assertEquals(350.0, s1.getAzimuthDeg(), 1e-9);
        assertEquals(new Date(1000L), s1.getTime());
        assertEquals(s1, s2);
        assertEquals(s1.hashCode(), s2.hashCode());
        assertFalse(s1.equals(s3));
        assertFalse(s1.equals("other"));
        assertTrue(s1.toString().contains("350.00"));

        final PassGeometry geom = PassGeometry.fromSamples(Arrays.asList(s1, s3));
        assertEquals(s1, geom.getStartSample());
        assertEquals(s3, geom.getEndSample());
        assertEquals(new Date(2000L), geom.getTCA());
        assertEquals(350.0, geom.getUnwrappedAzimuthDeg(0), 1e-9);
        assertEquals(370.0, geom.getUnwrappedAzimuthDeg(1), 1e-9);
        assertEquals(350.0, geom.getMinUnwrappedAzimuthDeg(), 1e-9);
        assertEquals(370.0, geom.getMaxUnwrappedAzimuthDeg(), 1e-9);
        assertEquals(2000L, geom.getMaxAzimuthRateTimeMillis());
    }

    @Test
    public void testNearZenithRealPassTriggersAdaptiveSubdivision() throws Exception {
        final TLE tle = new TLE(LEO_TLE);
        final Satellite sat = SatelliteFactory.createSatellite(tle);
        // Pick a ground station directly underneath the ISS at a chosen epoch + 10 min
        // so the satellite passes right over zenith (> 89 deg elevation).
        final Date overheadTime = new Date(new DateTime(EPOCH).getMillis() + 600_000L);
        final SatPos subSat = sat.getPosition(GROUND_STATION, overheadTime);
        final GroundStationPosition zenithQth = new GroundStationPosition(
                Math.toDegrees(subSat.getLatitude()),
                Math.toDegrees(subSat.getLongitude()),
                0.0);

        final PassPredictor predictor = new PassPredictor(tle, zenithQth);
        final Date searchStart = new Date(overheadTime.getTime() - 15L * 60L * 1000L);
        final SatPassTime zenithPass = predictor.nextSatPass(searchStart, false, true);
        assertTrue("Overhead station should observe > 88 deg pass, got " + zenithPass.getMaxEl(),
                zenithPass.getMaxEl() > 88.0);

        final PassGeometry geom = predictor.analyzePass(zenithPass);
        final long durationSec = (zenithPass.getEndTime().getTime() - zenithPass.getStartTime().getTime()) / 1000L;
        assertTrue("Adaptive zenith subdivision should add extra samples beyond 1 Hz",
                geom.getSampleCount() > durationSec + 1);
        assertTrue(geom.getMaxAzimuthRateDegPerSec() > 5.0);
    }

    @Test
    public void testValidationGuardsForSampleGeometryAndPredictor() throws Exception {
        // Non-finite PassSample
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                new PassSample(0L, Double.NaN, 10.0);
            }
        });
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                new PassSample(0L, 10.0, Double.POSITIVE_INFINITY);
            }
        });

        // PassGeometry null element, conflicting same-timestamp samples, duplicate acceptance, LinkedList
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                PassGeometry.fromSamples(Arrays.asList(new PassSample(0L, 10.0, 10.0), null));
            }
        });
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                PassGeometry.fromSamples(Arrays.asList(
                        new PassSample(0L, 10.0, 10.0),
                        new PassSample(0L, 100.0, 10.0),
                        new PassSample(1000L, 100.0, 10.0)));
            }
        });
        final java.util.LinkedList<PassSample> linked = new java.util.LinkedList<PassSample>();
        linked.add(new PassSample(0L, 10.0, 10.0));
        linked.add(new PassSample(0L, 10.0, 10.0)); // identical duplicate allowed
        linked.add(new PassSample(1000L, 20.0, 20.0));
        final PassGeometry linkedGeom = PassGeometry.fromSamples(linked);
        assertEquals(10.0, linkedGeom.getAzimuthSpanDeg(), 1e-9);
        assertEquals(10.0, linkedGeom.getMaxAzimuthRateDegPerSec(), 1e-9);
        final PassGeometry single = PassGeometry.fromSamples(
                Collections.singletonList(new PassSample(1000L, 45.0, 20.0)));
        assertThrowsIllegalArg(new Runnable() {
            @Override
            public void run() {
                single.crossesAzimuth(Double.NaN);
            }
        });

        // PassPredictor guards and degenerate cases
        final PassPredictor predictor = new PassPredictor(new TLE(LEO_TLE), GROUND_STATION);
        final Date now = new DateTime(EPOCH).toDate();
        assertTrue(predictor.getPassesInWindow(now, now, false).isEmpty());

        final SatPassTime zeroDuration = new SatPassTime(now, now, now, "none", 0, 0, 10.0);
        assertEquals(zeroDuration, predictor.refinePassPeak(zeroDuration));

        try {
            predictor.refinePassPeak(null);
            org.junit.Assert.fail("Expected IllegalArgumentException");
        } catch (final IllegalArgumentException expected) {
            // expected
        }
        try {
            predictor.getPassesInWindow(null, now, false);
            org.junit.Assert.fail("Expected IllegalArgumentException");
        } catch (final IllegalArgumentException expected) {
            // expected
        }
        try {
            predictor.analyzePass((SatPassTime) null);
            org.junit.Assert.fail("Expected IllegalArgumentException");
        } catch (final IllegalArgumentException expected) {
            // expected
        }
        try {
            predictor.analyzePass(null, now);
            org.junit.Assert.fail("Expected IllegalArgumentException");
        } catch (final IllegalArgumentException expected) {
            // expected
        }
        try {
            predictor.analyzePass(new Date(now.getTime() + 1000L), now);
            org.junit.Assert.fail("Expected IllegalArgumentException");
        } catch (final IllegalArgumentException expected) {
            // expected
        }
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
