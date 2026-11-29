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

import org.junit.Assert;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Unit tests verifying numerical parity, edge cases, and thread safety for
 * Java performance optimizations across propagation, observer math,
 * pass prediction, range circle calculation, formatting, and TLE parsing.
 */
public class OptimizationParityTest extends AbstractSatelliteTestBase {

    private static final double EPS = 1.0e-10;
    private static final double TWO_PI = Math.PI * 2.0;

    private static final long LEO_BASE_MS = 1771113600000L; // 2026-02-15T00:00:00Z
    private static final long DS_BASE_MS = 1548201600000L;  // 2019-01-23T00:00:00Z

    @Test
    public void testGroundStationPrecomputedConstantsAndHorizonAccessor() {
        final double lat = 52.4670;
        final double lon = -2.022;
        final double alt = 200.0;
        final GroundStationPosition gs = new GroundStationPosition(lat, lon, alt, "TestGS");

        final double deg2rad = 1.745329251994330E-2;
        final double flattening = 3.35281066474748E-3;
        final double earthRadiusKm = 6.378137E3;

        final double expectedSinLat = Math.sin(deg2rad * lat);
        final double expectedCosLat = Math.cos(deg2rad * lat);
        final double c = 1.0 / Math.sqrt(1.0 + flattening * (flattening - 2.0) * expectedSinLat * expectedSinLat);
        final double sq = (1.0 - flattening) * (1.0 - flattening) * c;
        final double expectedAchcp = (earthRadiusKm * c + alt / 1000.0) * expectedCosLat;
        final double expectedObsZ = (earthRadiusKm * sq + alt / 1000.0) * expectedSinLat;

        Assert.assertEquals(expectedSinLat, gs.getSinLat(), EPS);
        Assert.assertEquals(expectedCosLat, gs.getCosLat(), EPS);
        Assert.assertEquals(deg2rad * lon, gs.getLongitudeRad(), EPS);
        Assert.assertEquals(expectedAchcp, gs.getAchcp(), EPS);
        Assert.assertEquals(expectedObsZ, gs.getObsPosZ(), EPS);

        // Default constructor constants (lat=0, lon=0, alt=0)
        final GroundStationPosition defaultGs = new GroundStationPosition();
        Assert.assertEquals(0.0, defaultGs.getSinLat(), EPS);
        Assert.assertEquals(1.0, defaultGs.getCosLat(), EPS);
        Assert.assertEquals(0.0, defaultGs.getLongitudeRad(), EPS);
        Assert.assertEquals(earthRadiusKm, defaultGs.getAchcp(), EPS);
        Assert.assertEquals(0.0, defaultGs.getObsPosZ(), EPS);

        // Single-sector horizon elevation accessor matches array copy
        final int[] elevations = new int[36];
        for (int i = 0; i < 36; i++) {
            elevations[i] = i % 15;
        }
        gs.setHorizonElevations(elevations);
        final int[] copy = gs.getHorizonElevations();
        for (int i = 0; i < 36; i++) {
            Assert.assertEquals(copy[i], gs.getHorizonElevation(i));
        }
    }

    @Test
    public void testFastTopocentricMethodsMatchFullGetPosition() {
        final String[][] tles = {LEO_TLE, DEEP_SPACE_TLE, GEOSYNC_TLE, MOLNIYA_TLE};
        final long[] bases = {LEO_BASE_MS, DS_BASE_MS, DS_BASE_MS + 5L * 86400_000L, DS_BASE_MS + 5L * 86400_000L};
        final double[] azEl = new double[2];

        for (int k = 0; k < tles.length; k++) {
            final TLE tle = new TLE(tles[k]);
            final AbstractSatellite satFull = (AbstractSatellite)SatelliteFactory.createSatellite(tle);
            final AbstractSatellite satFast = (AbstractSatellite)SatelliteFactory.createSatellite(tle);

            for (int step = -5; step <= 10; step++) {
                final long tMs = bases[k] + step * 1800_000L;
                final SatPos full = satFull.getPosition(GROUND_STATION, new Date(tMs));

                final double fastEl = satFast.getElevation(GROUND_STATION, tMs);
                satFast.getAzimuthElevation(GROUND_STATION, tMs, azEl);
                final double fastRangeRate = satFast.getRangeRate(GROUND_STATION, tMs);

                Assert.assertEquals("Elevation mismatch for " + tle.getName(), full.getElevation(), fastEl, EPS);
                Assert.assertEquals("Azimuth mismatch for " + tle.getName(), full.getAzimuth(), azEl[0], EPS);
                Assert.assertEquals("AzEl elevation mismatch for " + tle.getName(), full.getElevation(), azEl[1], EPS);
                Assert.assertEquals("RangeRate mismatch for " + tle.getName(), full.getRangeRate(), fastRangeRate, EPS);
            }
        }
    }

    @Test
    public void testFastTopocentricDoesNotMutatePreviouslyReturnedSatPos() {
        final AbstractSatellite sat = (AbstractSatellite)SatelliteFactory.createSatellite(new TLE(LEO_TLE));
        final SatPos first = sat.getPosition(GROUND_STATION, new Date(LEO_BASE_MS));

        final double savedAz = first.getAzimuth();
        final double savedEl = first.getElevation();
        final double savedPhase = first.getPhase();
        final double savedLat = first.getLatitude();
        final double savedLon = first.getLongitude();

        final double[] azEl = new double[2];
        sat.getElevation(GROUND_STATION, LEO_BASE_MS + 600_000L);
        sat.getAzimuthElevation(GROUND_STATION, LEO_BASE_MS + 1200_000L, azEl);
        sat.getRangeRate(GROUND_STATION, LEO_BASE_MS + 1800_000L);

        Assert.assertEquals(savedAz, first.getAzimuth(), 0.0);
        Assert.assertEquals(savedEl, first.getElevation(), 0.0);
        Assert.assertEquals(savedPhase, first.getPhase(), 0.0);
        Assert.assertEquals(savedLat, first.getLatitude(), 0.0);
        Assert.assertEquals(savedLon, first.getLongitude(), 0.0);
    }

    @Test
    public void testGoldenNumericalParityAcrossOrbitalModels() {
        // LEO (ISS)
        final Satellite leo = SatelliteFactory.createSatellite(new TLE(LEO_TLE));
        final SatPos leoPos = leo.getPosition(GROUND_STATION, new Date(LEO_BASE_MS));
        Assert.assertEquals(1.021220075250, leoPos.getAzimuth(), EPS);
        Assert.assertEquals(-0.440874190970, leoPos.getElevation(), EPS);
        Assert.assertEquals(0.771065002504, leoPos.getLatitude(), EPS);
        Assert.assertEquals(1.560497344115, leoPos.getLongitude(), EPS);
        Assert.assertEquals(419.140947834386, leoPos.getAltitude(), EPS);
        Assert.assertEquals(6328.696842725482, leoPos.getRange(), EPS);
        Assert.assertEquals(1.589040179690, leoPos.getRangeRate(), EPS);
        Assert.assertEquals(5.636402606003, leoPos.getPhase(), EPS);

        // Deep Space non-resonant (AO-40)
        final Satellite ao40 = SatelliteFactory.createSatellite(new TLE(DEEP_SPACE_TLE));
        final SatPos ao40Pos = ao40.getPosition(GROUND_STATION, new Date(DS_BASE_MS));
        Assert.assertEquals(0.285386549065, ao40Pos.getAzimuth(), EPS);
        Assert.assertEquals(-0.753086464938, ao40Pos.getElevation(), EPS);
        Assert.assertEquals(-0.026611056763, ao40Pos.getLatitude(), EPS);
        Assert.assertEquals(2.882219877321, ao40Pos.getLongitude(), EPS);
        Assert.assertEquals(44640.685456484935, ao40Pos.getAltitude(), 1.0e-7);

        // Synchronous resonant (ES'HAIL 2, +5 days -> exercises synchronous resonance trig identities)
        final Satellite geo = SatelliteFactory.createSatellite(new TLE(GEOSYNC_TLE));
        final SatPos geoPos = geo.getPosition(GROUND_STATION, new Date(DS_BASE_MS + 5L * 86400_000L));
        Assert.assertEquals(2.553220785983, geoPos.getAzimuth(), EPS);
        Assert.assertEquals(0.432111176772, geoPos.getElevation(), EPS);
        Assert.assertEquals(0.000655175631, geoPos.getLatitude(), EPS);
        Assert.assertEquals(0.450834211953, geoPos.getLongitude(), EPS);
        Assert.assertEquals(35790.024495993020, geoPos.getAltitude(), 1.0e-7);

        // 12-hour resonant (MOLNIYA 1-80, +5 days -> exercises 12h resonance trig identities)
        final Satellite mol = SatelliteFactory.createSatellite(new TLE(MOLNIYA_TLE));
        final SatPos molPos = mol.getPosition(GROUND_STATION, new Date(DS_BASE_MS + 5L * 86400_000L));
        Assert.assertEquals(0.023140509241, molPos.getAzimuth(), EPS);
        Assert.assertEquals(-1.153360832744, molPos.getElevation(), EPS);
        Assert.assertEquals(-0.314486575083, molPos.getLatitude(), EPS);
        Assert.assertEquals(3.092486036757, molPos.getLongitude(), EPS);
        Assert.assertEquals(7564.406201551638, molPos.getAltitude(), 1.0e-7);
    }

    @Test
    public void testSplitVectorAndGroundTrackMatchesGetPosition() {
        final TLE tle = new TLE(LEO_TLE);
        final Satellite satDirect = SatelliteFactory.createSatellite(tle);
        final Satellite satSplit = SatelliteFactory.createSatellite(tle);
        final Date date = new Date(LEO_BASE_MS + 1800_000L);

        final SatPos direct = satDirect.getPosition(GROUND_STATION, date);
        satSplit.calculateSatelliteVectors(date);
        satSplit.calculateSatelliteGroundTrack();
        final SatPos split = satSplit.calculateSatPosForGroundStation(GROUND_STATION);

        Assert.assertEquals(direct.getAzimuth(), split.getAzimuth(), EPS);
        Assert.assertEquals(direct.getElevation(), split.getElevation(), EPS);
        Assert.assertEquals(direct.getLatitude(), split.getLatitude(), EPS);
        Assert.assertEquals(direct.getLongitude(), split.getLongitude(), EPS);
        Assert.assertEquals(direct.getAltitude(), split.getAltitude(), EPS);
        Assert.assertEquals(direct.getRange(), split.getRange(), EPS);
        Assert.assertEquals(direct.getRangeRate(), split.getRangeRate(), EPS);
        Assert.assertEquals(direct.isEclipsed(), split.isEclipsed());
        Assert.assertEquals(direct.getEclipseDepth(), split.getEclipseDepth(), EPS);
    }

    @Test
    public void testEclipseDetectionAcrossOrbit() {
        final Satellite leo = SatelliteFactory.createSatellite(new TLE(LEO_TLE));
        boolean sawEclipsed = false;
        boolean sawSunlit = false;
        for (int min = 0; min < 120; min++) {
            final SatPos pos = leo.getPosition(GROUND_STATION, new Date(LEO_BASE_MS + min * 60_000L));
            Assert.assertFalse(Double.isNaN(pos.getEclipseDepth()));
            if (pos.isEclipsed()) {
                sawEclipsed = true;
            }
            else {
                sawSunlit = true;
            }
        }
        Assert.assertTrue("ISS should be sunlit for part of an orbit", sawSunlit);
        Assert.assertTrue("ISS should be eclipsed for part of an orbit", sawEclipsed);
    }

    @Test
    public void testPassPredictorDopplerAndDeepSpacePasses() throws Exception {
        final TLE leoTle = new TLE(LEO_TLE);
        final PassPredictor predictor = new PassPredictor(leoTle, GROUND_STATION);
        final Satellite sat = SatelliteFactory.createSatellite(leoTle);
        final Date date = new Date(LEO_BASE_MS + 1800_000L);
        final long baseFreq = 145_800_000L;

        final double rr = sat.getPosition(GROUND_STATION, date).getRangeRate();
        final long expectedDown = (long)(baseFreq * (2.99792458E8 - rr * 1000.0) / 2.99792458E8);
        final long expectedUp = (long)(baseFreq * (2.99792458E8 + rr * 1000.0) / 2.99792458E8);

        Assert.assertEquals(Long.valueOf(expectedDown), predictor.getDownlinkFreq(baseFreq, date));
        Assert.assertEquals(Long.valueOf(expectedUp), predictor.getUplinkFreq(baseFreq, date));

        // Verify DeepSpace (Molniya) pass prediction works across consecutive passes without recreating Satellite
        final PassPredictor molPredictor = new PassPredictor(new TLE(MOLNIYA_TLE), GROUND_STATION);
        final Date dsStart = new Date(DS_BASE_MS);
        final SatPassTime firstPass = molPredictor.nextSatPass(dsStart);
        Assert.assertNotNull(firstPass);
        Assert.assertTrue(firstPass.getEndTime().after(firstPass.getStartTime()));
        Assert.assertTrue(firstPass.getMaxEl() > 0.0);

        // Calling nextSatPass again for the exact same start date must be deterministic
        final SatPassTime firstPassRepeat = molPredictor.nextSatPass(dsStart);
        Assert.assertEquals(firstPass, firstPassRepeat);

        // Wind-back starting mid-pass should produce consistent pass bounds
        final Date midPass = new Date((firstPass.getStartTime().getTime() + firstPass.getEndTime().getTime()) / 2L);
        final SatPassTime nextAfterMid = molPredictor.nextSatPass(midPass, false);
        Assert.assertTrue(nextAfterMid.getStartTime().after(firstPass.getEndTime()));
    }

    @Test
    public void testRangeCircleFullParityAndSymmetry() {
        final double[][] testCases = {
            {0.0, 0.0, 1000.0},
            {0.35, 1.23, 420.0},
            {-0.65, 4.10, 800.0},
            {1.45, 2.50, 2000.0} // High latitude triggering over-pole branch at azi=0 and azi=180
        };

        for (final double[] tc : testCases) {
            final SatPos pos = new SatPos();
            pos.setLatitude(tc[0]);
            pos.setLongitude(tc[1]);
            pos.setAltitude(tc[2]);

            final double[][] optimized = pos.getRangeCircle();
            final double[][] reference = referenceRangeCircle(tc[0], tc[1], tc[2]);

            Assert.assertEquals(360, optimized.length);
            for (int azi = 0; azi < 360; azi++) {
                Assert.assertEquals("Lat mismatch at azi=" + azi, reference[azi][0], optimized[azi][0], EPS);
                Assert.assertEquals("Lon mismatch at azi=" + azi, reference[azi][1], optimized[azi][1], EPS);
            }

            // Verify exact East/West latitude symmetry
            for (int azi = 1; azi < 180; azi++) {
                Assert.assertEquals(optimized[azi][0], optimized[360 - azi][0], 0.0);
            }
        }
    }

    private static double[][] referenceRangeCircle(final double latitude, final double longitude,
            final double altitude) {
        final double earthRadius = 6.378137E3;
        final double r0 = 6378.16;
        final int dia = (int)(12756.33 * Math.acos(earthRadius / (earthRadius + altitude)));
        final double beta = (0.5 * dia) / r0;
        final double[][] result = new double[360][2];

        for (int azi = 0; azi < 360; azi++) {
            final double azimuth = (azi / 360.0) * TWO_PI;
            double rangelat = Math.asin(Math.sin(latitude) * Math.cos(beta)
                    + Math.cos(azimuth) * Math.sin(beta) * Math.cos(latitude));
            final double num = Math.cos(beta) - (Math.sin(latitude) * Math.sin(rangelat));
            final double den = Math.cos(latitude) * Math.cos(rangelat);
            double rangelong;

            if (azi == 0 && (beta > ((Math.PI / 2.0) - latitude))) {
                rangelong = longitude + Math.PI;
            }
            else if (azi == 180 && (beta > ((Math.PI / 2.0) - latitude))) {
                rangelong = longitude + Math.PI;
            }
            else if (Math.abs(num / den) > 1.0) {
                rangelong = longitude;
            }
            else if ((180 - azi) >= 0) {
                rangelong = longitude - Math.acos(num / den);
            }
            else {
                rangelong = longitude + Math.acos(num / den);
            }

            while (rangelong < 0.0) {
                rangelong += TWO_PI;
            }
            while (rangelong > TWO_PI) {
                rangelong -= TWO_PI;
            }

            result[azi][0] = (rangelat / TWO_PI) * 360.0;
            result[azi][1] = (rangelong / TWO_PI) * 360.0;
        }
        return result;
    }

    @Test
    public void testSatPassTimeToStringFormatAndThreadSafety() throws Exception {
        final Date start = new Date(1771130025000L); // 2026-02-15T04:33:45Z
        final Date end = new Date(1771130460000L);   // 2026-02-15T04:41:00Z
        final Date tca = new Date(1771130235000L);
        final SatPassTime pass = new SatPassTime(start, end, tca, "none", 175, 90, 6.1);

        final String expected = pass.toString();
        Assert.assertTrue(expected.contains("Date: February 15, 2026\n"));
        Assert.assertTrue(expected.contains("Start Time: 4:33:45 AM\n"));
        Assert.assertTrue(expected.contains("End Time: 4:41:00 AM\n"));

        final int threads = 8;
        final ExecutorService executor = Executors.newFixedThreadPool(threads);
        final List<Future<Boolean>> futures = new ArrayList<Future<Boolean>>();
        for (int t = 0; t < threads; t++) {
            futures.add(executor.submit(() -> {
                for (int i = 0; i < 500; i++) {
                    if (!expected.equals(pass.toString())) {
                        return false;
                    }
                }
                return true;
            }));
        }
        executor.shutdown();
        Assert.assertTrue(executor.awaitTermination(15, TimeUnit.SECONDS));
        for (final Future<Boolean> f : futures) {
            Assert.assertTrue("Concurrent SatPassTime.toString() must be thread-safe", f.get());
        }
    }

    @Test
    public void testTLEParserEdgeCasesAndNonMutation() {
        // nilStart=true must not mutate caller's input array
        final String[] nilCopy = NIL_START_TLE.clone();
        final TLE first = new TLE(nilCopy, true);
        final TLE second = new TLE(nilCopy, true);
        Assert.assertEquals("0 ISS (ZARYA)", nilCopy[0]);
        Assert.assertEquals("ISS (ZARYA)", first.getName());
        Assert.assertEquals(first.getName(), second.getName());
        Assert.assertEquals(first.getMeanmo(), second.getMeanmo(), 0.0);

        // null array with nilStart=true should throw IllegalArgumentException (not NPE)
        try {
            new TLE(null, true);
            Assert.fail("Expected IllegalArgumentException for null TLE with nilStart=true");
        }
        catch (final IllegalArgumentException expected) {
            Assert.assertEquals("TLE was null", expected.getMessage());
        }

        // Negative drag and positive signs parsed accurately
        final TLE weather = new TLE(WEATHER_TLE);
        Assert.assertEquals(0.00000003, weather.getDrag(), 1.0e-12);
        Assert.assertEquals(22800.0e-5 / 1.0e4, weather.getBstar(), 1.0e-12);

        final TLE deorbit = new TLE(DE_ORBIT_TLE);
        Assert.assertEquals(-35335.0e-5 / 1.0e5, deorbit.getBstar(), 1.0e-12);

        // Malformed numeric field still throws NumberFormatException
        final String[] badNumber = {
            "BAD",
            "1 XXXXXU 98067A   26045.79523799  .00007779  00000-0  15107-3 0  9994",
            "2 25544  51.6315 185.5279 0011056  98.8248 261.3993 15.48601910552787"
        };
        try {
            new TLE(badNumber);
            Assert.fail("Expected NumberFormatException for malformed catalog number");
        }
        catch (final NumberFormatException expected) {
            // expected
        }
    }

    @Test
    public void testDirectConvergeHelper() {
        final double[] temp = new double[9];
        final double axn = 0.0012;
        final double ayn = -0.0008;
        final double capu = 1.2345;
        temp[2] = capu;

        AbstractSatellite.converge(temp, axn, ayn, capu);

        final double epw = temp[2];
        final double residual = epw - axn * Math.sin(epw) + ayn * Math.cos(epw) - capu;
        Assert.assertEquals(0.0, residual, 1.0e-11);
        Assert.assertEquals(Math.sin(epw), temp[7], 1.0e-11);
        Assert.assertEquals(Math.cos(epw), temp[8], 1.0e-11);
    }
}
