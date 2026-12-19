/**
    predict4java: An SDP4 / SGP4 library for satellite orbit predictions

    Copyright (C)  2004-2026  David A. B. Johnson, G4DPZ.

    This class is a Java port of one of the core elements of
    the Predict program, Copyright John A. Magliacane,
    KD2BD 1991-2003: http://www.qsl.net/kd2bd/predict.html

    Dr. T.S. Kelso is the author of the SGP4/SDP4 orbital models,
    originally written in Fortran and Pascal, and released into the
    public domain through his website (http://www.celestrak.com/).
    Neoklis Kyriazis, 5B4AZ, later re-wrote Dr. Kelso's code in C,
    and released it under the GNU GPL in 2002.
    PREDICT's core is based on 5B4AZ's code translation efforts.

    Author: David A. B. Johnson, G4DPZ <dave@g4dpz.me.uk>

    Comments, questions and bugreports should be submitted via
    http://sourceforge.net/projects/websat/
    More details can be found at the project home page:

    http://websat.sourceforge.net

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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

/**
 * Class which provides Pass Prediction capabilities for satellite tracking.
 * 
 * <p>This is the main class for calculating satellite passes, positions, and Doppler frequency shifts.
 * It uses SGP4/SDP4 orbital models to predict satellite motion based on Two Line Element (TLE) data.</p>
 * 
 * <h2>Usage Example:</h2>
 * <pre>
 * // Create TLE data for ISS
 * String[] tleLine = {
 *     "ISS (ZARYA)",
 *     "1 25544U 98067A   21001.00000000  .00002182  00000-0  40864-4 0  9990",
 *     "2 25544  51.6461 339.2364 0002829  16.4851 343.6542 15.48919103123456"
 * };
 * TLE tle = new TLE(tleLine);
 * 
 * // Define ground station position (latitude, longitude, altitude in meters)
 * GroundStationPosition groundStation = new GroundStationPosition(52.4670, -2.0220, 200.0);
 * 
 * // Create pass predictor
 * PassPredictor predictor = new PassPredictor(tle, groundStation);
 * 
 * // Get next satellite pass
 * SatPassTime nextPass = predictor.nextSatPass(new Date());
 * 
 * // Get multiple passes over next 24 hours
 * List&lt;SatPassTime&gt; passes = predictor.getPasses(new Date(), 24, true);
 * </pre>
 *
 * @author David A. B. Johnson, badgersoft
 */
public class PassPredictor {

    private static final String UTC = "UTC";
    private static final String SOUTH = "south";
    private static final String NORTH = "north";
    private static final double SPEED_OF_LIGHT = 2.99792458E8;
    private static final double TWOPI = Math.PI * 2.0;
    private static final double RAD_TO_DEG = 360.0 / TWOPI;
    private static final double DEG_TO_RAD = TWOPI / 360.0;
    private static final double POLE_SUBDIVIDE_DELTA_DEG = 60.0;
    private static final long POLE_MIN_SUBDIVIDE_MS = 1_000L;
    private static final long PROFILE_STEP_MS = 1_000L;
    private static final long PROFILE_MIN_SUBDIVIDE_MS = 200L;
    private static final long PEAK_REFINE_WINDOW_MS = 30_000L;
    private static final long MAX_WINDOW_BACKTRACK_MS = 24L * 3600L * 1_000L;

    private static final String DEADSPOT_NONE = "none";

    /** The time at which we do all the calculations. */
    static final TimeZone TZ = TimeZone.getTimeZone(UTC);

    private static final Logger log = LoggerFactory.getLogger(PassPredictor.class);

    private boolean newTLE = true;

    private final TLE tle;
    private final GroundStationPosition qth;
    private Satellite sat;
    private boolean windBackTime;
    private final double meanMotion;
    private int iterationCount;
    private Date tca;

    /**
     * Constructor for creating a PassPredictor instance.
     * Initializes the predictor with satellite TLE data and ground station position.
     *
     * @param theTLE the Two Line Element data containing satellite orbital parameters
     * @param theQTH the ground station position for viewing calculations
     * @throws IllegalArgumentException if TLE or ground station position is null
     * @throws SatNotFoundException if the satellite cannot be created or will not be visible
     * @throws InvalidTleException if the TLE data is invalid or corrupted
     */
    public PassPredictor(final TLE theTLE, final GroundStationPosition theQTH)
            throws IllegalArgumentException, InvalidTleException, SatNotFoundException {

        if (null == theTLE) {
            throw new IllegalArgumentException("TLE has not been set");
        }

        if (null == theQTH) {
            throw new IllegalArgumentException("QTH has not been set");
        }

        this.tle = theTLE;
        this.qth = theQTH;

        newTLE = true;
        validateData();

        meanMotion = theTLE.getMeanmo();
    }

    /**
     * Gets the downlink frequency corrected for doppler shift.
     * Calculates the frequency shift due to satellite motion relative to the ground station.
     *
     * @param freq the original transmit frequency in Hz
     * @param date the time for which to calculate the doppler correction
     * @return the doppler corrected receive frequency in Hz
     * @throws InvalidTleException if the TLE data is invalid or corrupted
     * @throws SatNotFoundException if the satellite cannot be found or initialized
     */
    public Long getDownlinkFreq(final Long freq, final Date date) throws InvalidTleException,
            SatNotFoundException {
        validateData();
        final double rangeRate = getRangeRate(date);
        return (long)((double)freq * (SPEED_OF_LIGHT - rangeRate * 1000.0) / SPEED_OF_LIGHT);
    }

    private SatPos getSatPos(final Date time) throws InvalidTleException,
            SatNotFoundException {
        this.iterationCount++;
        return sat.getPosition(qth, time);
    }

    private double getRangeRate(final Date time) {
        this.iterationCount++;
        if (sat instanceof AbstractSatellite) {
            return ((AbstractSatellite)sat).getRangeRate(qth, time.getTime());
        }
        return sat.getPosition(qth, time).getRangeRate();
    }

    private double getElevation(final long timeMillis) {
        this.iterationCount++;
        if (sat instanceof AbstractSatellite) {
            return ((AbstractSatellite)sat).getElevation(qth, timeMillis);
        }
        return sat.getPosition(qth, new Date(timeMillis)).getElevation();
    }

    private void getAzimuthElevation(final long timeMillis, final double[] outAzEl) {
        this.iterationCount++;
        if (sat instanceof AbstractSatellite) {
            ((AbstractSatellite)sat).getAzimuthElevation(qth, timeMillis, outAzEl);
        }
        else {
            final SatPos pos = sat.getPosition(qth, new Date(timeMillis));
            outAzEl[0] = pos.getAzimuth();
            outAzEl[1] = pos.getElevation();
        }
    }

    /**
     * Calculates the uplink frequency adjusted for Doppler shift.
     * Accounts for satellite motion to determine the correct transmit frequency.
     *
     * @param freq the base transmit frequency in Hz
     * @param date the time for which to calculate the doppler correction
     * @return the Doppler-adjusted uplink frequency in Hz
     * @throws InvalidTleException if the TLE data is invalid or corrupted
     * @throws SatNotFoundException if the satellite cannot be found or initialized
     */
    public Long getUplinkFreq(final Long freq, final Date date) throws InvalidTleException,
            SatNotFoundException {
        validateData();
        final double rangeRate = getRangeRate(date);
        return (long)((double)freq * (SPEED_OF_LIGHT + rangeRate * 1000.0) / SPEED_OF_LIGHT);
    }

    /**
     * Finds the next satellite pass after the given date.
     *
     * @param date the starting date/time for the search
     * @return the next satellite pass details
     * @throws InvalidTleException if the TLE data is invalid
     * @throws SatNotFoundException if the satellite cannot be found
     */
    public SatPassTime nextSatPass(final Date date) throws InvalidTleException, SatNotFoundException {
        return nextSatPass(date, false);
    }

    /**
     * Find the next satellite pass for a specific date.
     * Optionally winds back time to ensure complete pass detection.
     *
     * @param date the starting date/time to search from
     * @param windBack whether to wind back 1/4 of an orbit before starting the search
     * @return the next satellite pass with timing and trajectory details
     * @throws InvalidTleException if the TLE data is invalid or corrupted
     * @throws SatNotFoundException if the satellite cannot be found or will never be visible
     */
    public SatPassTime nextSatPass(final Date date, final boolean windBack)
            throws InvalidTleException, SatNotFoundException {

        final int aosAzimuth;
        final int losAzimuth;
        double maxElevation = 0.0;
        double elevation;

        validateData();

        String polePassed = DEADSPOT_NONE;

        long currentMillis = date.getTime();

        // wind back time 1/4 of an orbit
        if (windBack) {
            currentMillis += (long)((int)(-24.0 * 60.0 / meanMotion / 4.0)) * 60_000L;
        }

        long tcaMillis = currentMillis;
        elevation = getElevation(currentMillis);

        // test for the elevation being above the horizon
        if (elevation > 0.0) {

            // move time forward in 60 second intervals until the sat goes below
            // the horizon
            do {
                currentMillis += 60_000L;
                elevation = getElevation(currentMillis);
            }
            while (elevation > 0.0);

            // move time forward 3/4 orbit
            currentMillis += threeQuarterOrbitMinutes() * 60_000L;
        }

        // now find the next time it comes above the horizon
        do {
            currentMillis += 60_000L;
            elevation = getElevation(currentMillis);
            if (elevation > maxElevation) {
                maxElevation = elevation;
                tcaMillis = currentMillis;
            }
        }
        while (elevation < 0.0);

        // refine it to 5 seconds
        final double[] azEl = new double[2];
        double prevAzimuth;
        currentMillis -= 60_000L;
        do {
            currentMillis += 5_000L;
            getAzimuthElevation(currentMillis, azEl);
            elevation = azEl[1];
            if (elevation > maxElevation) {
                maxElevation = elevation;
                tcaMillis = currentMillis;
            }
            prevAzimuth = azEl[0];
        }
        while (elevation < 0.0);

        final long startMillis = currentMillis;
        aosAzimuth = (int)((azEl[0] / TWOPI) * 360.0);

        // now find when it goes below
        long prevMillis = startMillis;
        do {
            currentMillis += 30_000L;
            getAzimuthElevation(currentMillis, azEl);
            final String currPolePassed = detectPolePassed(prevMillis, prevAzimuth, currentMillis, azEl[0]);
            if (!currPolePassed.equals(DEADSPOT_NONE)) {
                polePassed = currPolePassed;
            }
            log.debug("Current pole passed: {}", polePassed);
            elevation = azEl[1];
            if (elevation > maxElevation) {
                maxElevation = elevation;
                tcaMillis = currentMillis;
            }
            prevAzimuth = azEl[0];
            prevMillis = currentMillis;
        }
        while (elevation > 0.0);

        // refine it to 5 seconds
        currentMillis -= 30_000L;
        do {
            currentMillis += 5_000L;
            getAzimuthElevation(currentMillis, azEl);
            elevation = azEl[1];
            if (elevation > maxElevation) {
                maxElevation = elevation;
                tcaMillis = currentMillis;
            }
        }
        while (elevation > 0.0);

        final long endMillis = currentMillis;
        losAzimuth = (int)((azEl[0] / TWOPI) * 360.0);
        this.tca = new Date(tcaMillis);

        return new SatPassTime(new Date(startMillis), new Date(endMillis), this.tca, polePassed,
                aosAzimuth, losAzimuth, (maxElevation / TWOPI) * 360.0);

    }

    /**
     * Find the next satellite pass for a specific date, optionally refining the peak
     * (TCA and maximum elevation) to 1-second resolution.
     *
     * @param date the starting date/time to search from
     * @param windBack whether to wind back 1/4 of an orbit before starting the search
     * @param refinePeak whether to refine TCA and maximum elevation to 1-second resolution
     * @return the next satellite pass with timing and trajectory details
     * @throws InvalidTleException if the TLE data is invalid or corrupted
     * @throws SatNotFoundException if the satellite cannot be found or will never be visible
     */
    public SatPassTime nextSatPass(final Date date, final boolean windBack, final boolean refinePeak)
            throws InvalidTleException, SatNotFoundException {
        final SatPassTime pass = nextSatPass(date, windBack);
        return refinePeak ? refinePassPeak(pass) : pass;
    }

    /**
     * Refines a pass's Time of Closest Approach (TCA) and maximum elevation to 1-second
     * resolution using ternary search around the coarse 30-second peak.
     *
     * <p>Matches the algorithm in {@code predict4cpp::PassPredictor::refinePassPeak}. The
     * returned {@link SatPassTime} never reports a lower maximum elevation than the input pass.</p>
     *
     * @param pass the pass whose peak should be refined
     * @return a new {@link SatPassTime} with refined TCA and maximum elevation
     * @throws IllegalArgumentException if {@code pass} is null
     * @throws InvalidTleException if the TLE data is invalid
     * @throws SatNotFoundException if the satellite cannot be created or is never visible
     */
    public SatPassTime refinePassPeak(final SatPassTime pass)
            throws InvalidTleException, SatNotFoundException {
        if (pass == null) {
            throw new IllegalArgumentException("Pass must not be null");
        }
        validateData();

        final long startMs = pass.getStartTime().getTime();
        final long endMs = pass.getEndTime().getTime();
        final long coarseTcaMs = pass.getTCA().getTime();

        final long lowMs = Math.max(startMs, coarseTcaMs - PEAK_REFINE_WINDOW_MS);
        final long highMs = Math.min(endMs, coarseTcaMs + PEAK_REFINE_WINDOW_MS);
        if (highMs <= lowMs) {
            return pass;
        }

        long lo = 0L;
        long hi = (highMs - lowMs) / 1_000L;

        while (hi - lo > 3L) {
            final long m1 = lo + (hi - lo) / 3L;
            final long m2 = hi - (hi - lo) / 3L;
            if (getElevation(lowMs + m1 * 1_000L) < getElevation(lowMs + m2 * 1_000L)) {
                lo = m1;
            } else {
                hi = m2;
            }
        }

        long bestOffset = lo;
        double bestElRad = getElevation(lowMs + lo * 1_000L);
        for (long offset = lo + 1L; offset <= hi; offset++) {
            final double elRad = getElevation(lowMs + offset * 1_000L);
            if (elRad > bestElRad) {
                bestElRad = elRad;
                bestOffset = offset;
            }
        }

        final double coarseElRad = pass.getMaxEl() * DEG_TO_RAD;
        if (bestElRad >= coarseElRad) {
            final Date refinedTca = new Date(lowMs + bestOffset * 1_000L);
            return new SatPassTime(
                    pass.getStartTime(),
                    pass.getEndTime(),
                    refinedTca,
                    pass.getPolePassed(),
                    pass.getAosAzimuth(),
                    pass.getLosAzimuth(),
                    bestElRad * RAD_TO_DEG);
        }
        return pass;
    }

    /**
     * Gets all passes that overlap the window {@code [start, end)}, ordered by AOS.
     *
     * <p>Unlike {@link #getPasses(Date, int, boolean)}, this method never searches beyond
     * {@code end}, detects active long passes already in progress at {@code start} without
     * relying on a fixed quarter-orbit wind-back, resumes directly after each pass's LOS so
     * high-altitude passes are never skipped, and handles continuously visible satellites
     * (such as geostationary orbits) cleanly by clamping to {@code [start, end]}.</p>
     *
     * @param start window start time (inclusive)
     * @param end window end time (exclusive)
     * @param refinePeak whether to refine each pass's TCA and maximum elevation to 1-second resolution
     * @return passes overlapping {@code [start, end)}
     * @throws IllegalArgumentException if {@code start} or {@code end} is null
     * @throws InvalidTleException if the TLE data is invalid
     * @throws SatNotFoundException if the satellite cannot be found or is never visible
     */
    public List<SatPassTime> getPassesInWindow(final Date start, final Date end, final boolean refinePeak)
            throws InvalidTleException, SatNotFoundException {
        if (start == null || end == null) {
            throw new IllegalArgumentException("Start and end dates must not be null");
        }
        validateData();
        this.iterationCount = 0;

        final List<SatPassTime> passes = new ArrayList<SatPassTime>();
        final long startMs = start.getTime();
        final long endMs = end.getTime();
        if (endMs <= startMs) {
            return passes;
        }

        final long orbitMs = meanMotion > 0.0
                ? (long) ((24.0 * 3600.0 * 1_000.0) / meanMotion)
                : MAX_WINDOW_BACKTRACK_MS;
        final long maxBoundMs = Math.max(60_000L, Math.min(orbitMs, MAX_WINDOW_BACKTRACK_MS));

        long cursorMs = startMs;

        // If the satellite is already above the horizon at window start, locate its true AOS
        // by walking backward (bounded) rather than assuming a fixed quarter-orbit offset.
        if (getElevation(startMs) > 0.0) {
            long backMs = startMs;
            while (getElevation(backMs) > 0.0 && (startMs - backMs) < maxBoundMs) {
                backMs -= 60_000L;
            }
            if (getElevation(backMs) > 0.0) {
                // Continuously visible through the entire lookback (e.g. geostationary):
                // trace the pass from startMs up to LOS or endMs.
                final SatPassTime continuousPass = traceVisiblePass(startMs, endMs + maxBoundMs, endMs);
                passes.add(refinePeak ? refinePassPeak(continuousPass) : continuousPass);
                cursorMs = continuousPass.getEndTime().getTime() + 5_000L;
            } else {
                final SatPassTime activePass = findPassFromBelowHorizon(backMs, endMs, maxBoundMs);
                if (activePass != null) {
                    if (activePass.getEndTime().getTime() > startMs && activePass.getStartTime().getTime() < endMs) {
                        passes.add(refinePeak ? refinePassPeak(activePass) : activePass);
                    }
                    cursorMs = Math.max(startMs, activePass.getEndTime().getTime() + 5_000L);
                } else {
                    return passes;
                }
            }
        }

        while (cursorMs < endMs) {
            // Ensure cursor starts below the horizon before searching for the next AOS
            while (cursorMs < endMs && getElevation(cursorMs) > 0.0) {
                cursorMs += 5_000L;
            }
            if (cursorMs >= endMs) {
                break;
            }

            final SatPassTime pass = findPassFromBelowHorizon(cursorMs, endMs, maxBoundMs);
            if (pass == null || pass.getStartTime().getTime() >= endMs) {
                break;
            }

            if (pass.getEndTime().getTime() > startMs) {
                passes.add(refinePeak ? refinePassPeak(pass) : pass);
            }
            cursorMs = pass.getEndTime().getTime() + 5_000L;
        }

        return passes;
    }

    private SatPassTime findPassFromBelowHorizon(
            final long searchStartMs,
            final long windowEndMs,
            final long maxPassSpanMs) {
        long currentMillis = searchStartMs;
        double elevation;

        // Coarse 60 s search for AOS, bounded strictly by windowEndMs
        do {
            currentMillis += 60_000L;
            elevation = getElevation(currentMillis);
            if (elevation < 0.0 && currentMillis >= windowEndMs) {
                return null;
            }
        } while (elevation < 0.0);

        // Refine AOS to 5 s
        final double[] azEl = new double[2];
        double maxElevation = 0.0;
        long tcaMillis = currentMillis;
        double prevAzimuth = 0.0;
        currentMillis -= 60_000L;
        do {
            currentMillis += 5_000L;
            getAzimuthElevation(currentMillis, azEl);
            elevation = azEl[1];
            if (elevation > maxElevation) {
                maxElevation = elevation;
                tcaMillis = currentMillis;
            }
            prevAzimuth = azEl[0];
        } while (elevation < 0.0);

        final long startMillis = currentMillis;
        if (startMillis >= windowEndMs) {
            return null;
        }
        final int aosAzimuth = (int) ((azEl[0] / TWOPI) * 360.0);

        final long maxLosMillis = Math.max(windowEndMs, startMillis + maxPassSpanMs);
        String polePassed = DEADSPOT_NONE;
        long prevMillis = startMillis;

        do {
            currentMillis += 30_000L;
            getAzimuthElevation(currentMillis, azEl);
            final String currPolePassed = detectPolePassed(prevMillis, prevAzimuth, currentMillis, azEl[0]);
            if (!currPolePassed.equals(DEADSPOT_NONE)) {
                polePassed = currPolePassed;
            }
            elevation = azEl[1];
            if (elevation > maxElevation) {
                maxElevation = elevation;
                tcaMillis = currentMillis;
            }
            prevAzimuth = azEl[0];
            prevMillis = currentMillis;
        } while (elevation > 0.0 && currentMillis < maxLosMillis);

        if (elevation <= 0.0) {
            // Refine LOS to 5 s
            currentMillis -= 30_000L;
            do {
                currentMillis += 5_000L;
                getAzimuthElevation(currentMillis, azEl);
                elevation = azEl[1];
                if (elevation > maxElevation) {
                    maxElevation = elevation;
                    tcaMillis = currentMillis;
                }
            } while (elevation > 0.0);
        } else {
            // Pass remained above the horizon past the search cap: recompute metadata strictly
            // over [startMillis, windowEndMs] so TCA and max elevation lie within the returned pass.
            return traceVisiblePass(startMillis, windowEndMs, windowEndMs);
        }

        final long endMillis = currentMillis;
        final int losAzimuth = (int) ((azEl[0] / TWOPI) * 360.0);
        this.tca = new Date(tcaMillis);

        return new SatPassTime(new Date(startMillis), new Date(endMillis), this.tca, polePassed,
                aosAzimuth, losAzimuth, (maxElevation / TWOPI) * 360.0);
    }

    private SatPassTime traceVisiblePass(
            final long startMs,
            final long maxLosMs,
            final long clampEndMs) {
        final double[] azEl = new double[2];
        getAzimuthElevation(startMs, azEl);
        final int aosAzimuth = (int) ((azEl[0] / TWOPI) * 360.0);
        double maxElevation = azEl[1];
        long tcaMillis = startMs;
        double prevAzimuth = azEl[0];
        long prevMillis = startMs;
        String polePassed = DEADSPOT_NONE;

        long currentMillis = startMs;
        double elevation = azEl[1];
        final long limitMs = Math.min(maxLosMs, clampEndMs);

        while (elevation > 0.0 && currentMillis < limitMs) {
            currentMillis = Math.min(currentMillis + 30_000L, limitMs);
            getAzimuthElevation(currentMillis, azEl);
            final String currPolePassed = detectPolePassed(prevMillis, prevAzimuth, currentMillis, azEl[0]);
            if (!currPolePassed.equals(DEADSPOT_NONE)) {
                polePassed = currPolePassed;
            }
            elevation = azEl[1];
            if (elevation > maxElevation) {
                maxElevation = elevation;
                tcaMillis = currentMillis;
            }
            prevAzimuth = azEl[0];
            prevMillis = currentMillis;
        }

        if (elevation <= 0.0 && currentMillis > startMs) {
            currentMillis = Math.max(startMs, currentMillis - 30_000L);
            do {
                currentMillis += 5_000L;
                getAzimuthElevation(currentMillis, azEl);
                elevation = azEl[1];
                if (elevation > maxElevation) {
                    maxElevation = elevation;
                    tcaMillis = currentMillis;
                }
            } while (elevation > 0.0 && currentMillis < limitMs);
        }

        final int losAzimuth = (int) ((azEl[0] / TWOPI) * 360.0);
        this.tca = new Date(tcaMillis);
        return new SatPassTime(new Date(startMs), new Date(currentMillis), this.tca, polePassed,
                aosAzimuth, losAzimuth, (maxElevation / TWOPI) * 360.0);
    }

    /**
     * Builds a 1 Hz pass profile (adaptively subdivided down to 5 Hz near zenith where
     * azimuth changes rapidly) and returns its {@link PassGeometry}.
     *
     * @param pass the pass to analyse
     * @return immutable {@link PassGeometry} covering AOS to LOS
     * @throws IllegalArgumentException if {@code pass} is null
     * @throws InvalidTleException if the TLE data is invalid
     * @throws SatNotFoundException if the satellite cannot be found or is never visible
     */
    public PassGeometry analyzePass(final SatPassTime pass)
            throws InvalidTleException, SatNotFoundException {
        if (pass == null) {
            throw new IllegalArgumentException("Pass must not be null");
        }
        return analyzePass(pass.getStartTime(), pass.getEndTime());
    }

    /**
     * Builds a 1 Hz pass profile between {@code start} and {@code end} (adaptively subdivided
     * down to 5 Hz near zenith where azimuth changes rapidly) and returns its {@link PassGeometry}.
     * Useful both for full AOS-to-LOS passes and for mid-pass joins.
     *
     * @param start profile start time (inclusive)
     * @param end profile end time (inclusive)
     * @return immutable {@link PassGeometry}
     * @throws IllegalArgumentException if {@code start} or {@code end} is null, or {@code end < start}
     * @throws InvalidTleException if the TLE data is invalid
     * @throws SatNotFoundException if the satellite cannot be found or is never visible
     */
    public PassGeometry analyzePass(final Date start, final Date end)
            throws InvalidTleException, SatNotFoundException {
        if (start == null || end == null) {
            throw new IllegalArgumentException("Start and end dates must not be null");
        }
        final long startMs = start.getTime();
        final long endMs = end.getTime();
        if (endMs < startMs) {
            throw new IllegalArgumentException("End date must not be before start date");
        }
        validateData();

        final int estimatedCount = (int) ((endMs - startMs) / PROFILE_STEP_MS) + 2;
        final List<PassSample> samples = new ArrayList<PassSample>(Math.max(estimatedCount, 2));
        final double[] azEl = new double[2];

        PassSample prev = sampleAt(startMs, azEl);
        samples.add(prev);

        long t = startMs;
        while (t < endMs) {
            final long nextT = Math.min(t + PROFILE_STEP_MS, endMs);
            final PassSample curr = sampleAt(nextT, azEl);
            appendWithZenithSubdivision(samples, prev, curr, azEl);
            prev = curr;
            t = nextT;
        }

        return PassGeometry.fromSamples(samples);
    }

    private PassSample sampleAt(final long timeMillis, final double[] azEl) {
        getAzimuthElevation(timeMillis, azEl);
        return new PassSample(timeMillis, azEl[0] * RAD_TO_DEG, azEl[1] * RAD_TO_DEG);
    }

    private void appendWithZenithSubdivision(
            final List<PassSample> samples,
            final PassSample prev,
            final PassSample curr,
            final double[] azEl) {
        final double deltaAz = shortestAzimuthDeltaDeg(prev.getAzimuthDeg(), curr.getAzimuthDeg());
        final long spanMs = curr.getTimeMillis() - prev.getTimeMillis();
        if (Math.abs(deltaAz) > POLE_SUBDIVIDE_DELTA_DEG && spanMs >= 2L * PROFILE_MIN_SUBDIVIDE_MS) {
            final long midMs = prev.getTimeMillis() + spanMs / 2L;
            if (midMs > prev.getTimeMillis() && midMs < curr.getTimeMillis()) {
                final PassSample mid = sampleAt(midMs, azEl);
                appendWithZenithSubdivision(samples, prev, mid, azEl);
                appendWithZenithSubdivision(samples, mid, curr, azEl);
                return;
            }
        }
        samples.add(curr);
    }

    /**
     * Gets a list of satellite passes over a specified time period.
     * Calculates multiple sequential passes for tracking and planning purposes.
     *
     * @param start the starting date/time for pass predictions
     * @param hoursAhead the number of hours ahead to calculate passes for
     * @param windBack whether to wind back time for the first pass to ensure completeness
     * @return list of SatPassTime objects containing pass details
     * @throws InvalidTleException if the TLE data is invalid or becomes corrupted
     * @throws SatNotFoundException if the satellite cannot be found or tracked
     */
    public List<SatPassTime> getPasses(final Date start, final int hoursAhead, final boolean windBack)
            throws InvalidTleException, SatNotFoundException {

        this.iterationCount = 0;

        this.windBackTime = windBack;

        final List<SatPassTime> passes = new ArrayList<SatPassTime>();

        Date trackStartDate = start;
        final Date trackEndDate = new Date(start.getTime() + (hoursAhead * 60L * 60L * 1000L));

        Date lastAOS;

        int count = 0;

        do {
            if (count > 0) {
                this.windBackTime = false;
            }
            final SatPassTime pass = nextSatPass(trackStartDate, this.windBackTime);
            lastAOS = pass.getStartTime();
            passes.add(pass);
            trackStartDate = new Date(pass.getEndTime().getTime() + (threeQuarterOrbitMinutes() * 60L * 1000L));
            count++;
        }
        while (lastAOS.compareTo(trackEndDate) < 0);

        return passes;
    }

    /**
     * @return the iterationCount
     */
    public final int getIterationCount() {
        return iterationCount;
    }

    private void validateData() throws InvalidTleException,
            SatNotFoundException {

        if (newTLE) {
            sat = SatelliteFactory.createSatellite(tle);

            if (null == sat) {
                throw new SatNotFoundException("Satellite has not been created");
            }
            else if (!sat.willBeSeen(qth)) {
                throw new SatNotFoundException(
                        "Satellite will never appear above the horizon");
            }
            newTLE = false;
        }
    }

    /**
     * @return time in mS for 3/4 of an orbit
     */
    private int threeQuarterOrbitMinutes() {
        return (int)(24.0 * 60.0 / tle.getMeanmo() * 0.75);
    }

    private String detectPolePassed(
            final long prevMillis,
            final double prevAzRad,
            final long currMillis,
            final double currAzRad) {

        final double az1 = normalizeAzimuthDeg(prevAzRad * RAD_TO_DEG);
        final double az2 = normalizeAzimuthDeg(currAzRad * RAD_TO_DEG);
        final double delta = shortestAzimuthDeltaDeg(az1, az2);

        if (Math.abs(delta) > POLE_SUBDIVIDE_DELTA_DEG && (currMillis - prevMillis) >= 2L * POLE_MIN_SUBDIVIDE_MS) {
            final long midMillis = prevMillis + ((currMillis - prevMillis) / (2L * POLE_MIN_SUBDIVIDE_MS))
                    * POLE_MIN_SUBDIVIDE_MS;
            if (midMillis > prevMillis && midMillis < currMillis) {
                final double[] midAzEl = new double[2];
                getAzimuthElevation(midMillis, midAzEl);
                final String first = detectPolePassed(prevMillis, prevAzRad, midMillis, midAzEl[0]);
                final String second = detectPolePassed(midMillis, midAzEl[0], currMillis, currAzRad);
                return !DEADSPOT_NONE.equals(second) ? second : first;
            }
        }

        return getPolePassed(prevAzRad, currAzRad);
    }

    static String getPolePassed(final double prevAzRad, final double currAzRad) {
        final double az1 = normalizeAzimuthDeg(prevAzRad * RAD_TO_DEG);
        final double az2 = normalizeAzimuthDeg(currAzRad * RAD_TO_DEG);

        if (crossesAzimuthDeg(az1, az2, 0.0)) {
            return NORTH;
        }
        if (crossesAzimuthDeg(az1, az2, 180.0)) {
            return SOUTH;
        }
        return DEADSPOT_NONE;
    }

    /**
     * Normalises an angle in degrees to {@code [0, 360)}.
     *
     * @param deg angle in degrees
     * @return normalised angle in {@code [0, 360)}
     */
    public static double normalizeAzimuthDeg(final double deg) {
        double normalized = deg % 360.0;
        if (normalized < 0.0) {
            normalized += 360.0;
        }
        return normalized;
    }

    /**
     * Returns the signed shortest angular delta from {@code fromDeg} to {@code toDeg}
     * in {@code (-180, 180]}.
     *
     * @param fromDeg starting bearing in degrees
     * @param toDeg target bearing in degrees
     * @return signed shortest delta in degrees
     */
    public static double shortestAzimuthDeltaDeg(final double fromDeg, final double toDeg) {
        double diff = (toDeg - fromDeg) % 360.0;
        if (diff > 180.0) {
            diff -= 360.0;
        } else if (diff <= -180.0) {
            diff += 360.0;
        }
        return diff;
    }

    /**
     * Returns true when moving along the shortest angular arc from {@code fromDeg} to {@code toDeg}
     * crosses the given {@code stopDeg} bearing.
     *
     * @param fromDeg starting bearing in degrees
     * @param toDeg target bearing in degrees
     * @param stopDeg bearing to test for crossing, in degrees
     * @return true if the shortest arc crosses {@code stopDeg}
     */
    public static boolean crossesAzimuthDeg(final double fromDeg, final double toDeg, final double stopDeg) {
        final double relFrom = normalizeAzimuthDeg(fromDeg - stopDeg);
        final double relTo = normalizeAzimuthDeg(toDeg - stopDeg);
        final double delta = shortestAzimuthDeltaDeg(relFrom, relTo);
        final double unwrappedEnd = relFrom + delta;
        return (delta > 0.0 && unwrappedEnd >= 360.0) || (delta < 0.0 && unwrappedEnd < 0.0);
    }

    /**
     * Calculates satellite positions over a time range with specified intervals.
     * Useful for generating satellite tracks and continuous position data.
     *
     * @param referenceDate the central reference time for the calculation window
     * @param incrementSeconds the time step between position calculations in seconds
     * @param minutesBefore how many minutes before reference date to start calculations
     * @param minutesAfter how many minutes after reference date to end calculations
     * @return list of SatPos objects with positions at each time increment
     * @throws InvalidTleException if the TLE data is invalid or corrupted
     * @throws SatNotFoundException if the satellite cannot be positioned
     */
    public List<SatPos> getPositions(
            final Date referenceDate,
            final int incrementSeconds,
            final int minutesBefore,
            final int minutesAfter)
            throws InvalidTleException, SatNotFoundException {

        // Use timestamps for efficiency instead of creating Date objects repeatedly
        long trackTime = referenceDate.getTime() - (minutesBefore * 60L * 1000L);
        final long endTime = referenceDate.getTime() + (minutesAfter * 60L * 1000L);
        final long incrementMillis = incrementSeconds * 1000L;

        final int initialCapacity = (incrementMillis > 0 && endTime > trackTime)
                ? (int)((endTime - trackTime + incrementMillis - 1L) / incrementMillis)
                : 0;
        final List<SatPos> positions = new ArrayList<SatPos>(initialCapacity);
        
        // Reuse a single Date object instead of creating new ones
        final Date trackDate = new Date();

        while (trackTime < endTime) {
            trackDate.setTime(trackTime);
            positions.add(getSatPos(trackDate));
            trackTime += incrementMillis;
        }

        return positions;
    }
}
