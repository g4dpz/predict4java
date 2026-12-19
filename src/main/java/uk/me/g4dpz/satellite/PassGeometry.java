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

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

/**
 * Pure orbital-geometry analysis of a satellite pass profile.
 *
 * <p>Captures the unwrapped azimuth sweep, north/south and arbitrary-bearing crossings,
 * peak elevation / TCA, and peak azimuth and elevation angular rates without any
 * hardware or rotator-driver coupling.</p>
 */
public final class PassGeometry {

    private final List<PassSample> samples;
    private final double[] unwrappedAzimuthDeg;
    private final double minUnwrappedAzimuthDeg;
    private final double maxUnwrappedAzimuthDeg;
    private final boolean crossesNorth;
    private final boolean crossesSouth;
    private final double maxElevationDeg;
    private final long tcaMillis;
    private final double maxAzimuthRateDegPerSec;
    private final long maxAzimuthRateTimeMillis;
    private final double maxElevationRateDegPerSec;

    private PassGeometry(
            final List<PassSample> samples,
            final double[] unwrappedAzimuthDeg,
            final double minUnwrappedAzimuthDeg,
            final double maxUnwrappedAzimuthDeg,
            final boolean crossesNorth,
            final boolean crossesSouth,
            final double maxElevationDeg,
            final long tcaMillis,
            final double maxAzimuthRateDegPerSec,
            final long maxAzimuthRateTimeMillis,
            final double maxElevationRateDegPerSec) {
        this.samples = Collections.unmodifiableList(samples);
        this.unwrappedAzimuthDeg = unwrappedAzimuthDeg;
        this.minUnwrappedAzimuthDeg = minUnwrappedAzimuthDeg;
        this.maxUnwrappedAzimuthDeg = maxUnwrappedAzimuthDeg;
        this.crossesNorth = crossesNorth;
        this.crossesSouth = crossesSouth;
        this.maxElevationDeg = maxElevationDeg;
        this.tcaMillis = tcaMillis;
        this.maxAzimuthRateDegPerSec = maxAzimuthRateDegPerSec;
        this.maxAzimuthRateTimeMillis = maxAzimuthRateTimeMillis;
        this.maxElevationRateDegPerSec = maxElevationRateDegPerSec;
    }

    /**
     * Computes pass geometry from a non-empty, chronologically ordered list of samples.
     *
     * @param inputSamples pass samples ordered by non-decreasing timestamp
     * @return immutable {@link PassGeometry} instance
     * @throws IllegalArgumentException if {@code inputSamples} is null, empty, contains null,
     *         or has decreasing timestamps
     */
    public static PassGeometry fromSamples(final List<PassSample> inputSamples) {
        if (inputSamples == null || inputSamples.isEmpty()) {
            throw new IllegalArgumentException("Pass samples must be non-null and non-empty");
        }

        final List<PassSample> copy = new ArrayList<PassSample>(inputSamples.size());
        PassSample prevInput = null;
        int idx = 0;
        for (final PassSample sample : inputSamples) {
            if (sample == null) {
                throw new IllegalArgumentException("Pass sample at index " + idx + " must not be null");
            }
            if (prevInput != null) {
                if (sample.getTimeMillis() < prevInput.getTimeMillis()) {
                    throw new IllegalArgumentException("Pass samples must be ordered by non-decreasing timestamp");
                }
                if (sample.getTimeMillis() == prevInput.getTimeMillis() && !sample.equals(prevInput)) {
                    throw new IllegalArgumentException(
                            "Conflicting pass samples at identical timestamp " + sample.getTimeMillis());
                }
            }
            copy.add(sample);
            prevInput = sample;
            idx++;
        }

        final int count = copy.size();
        final double[] unwrapped = new double[count];
        final PassSample first = copy.get(0);
        unwrapped[0] = first.getAzimuthDeg();

        double minAz = unwrapped[0];
        double maxAz = unwrapped[0];
        boolean north = false;
        boolean south = false;
        double maxEl = first.getElevationDeg();
        long tca = first.getTimeMillis();
        double maxAzRate = 0.0;
        long maxAzRateTime = first.getTimeMillis();
        double maxElRate = 0.0;

        for (int i = 1; i < count; i++) {
            final PassSample prev = copy.get(i - 1);
            final PassSample curr = copy.get(i);

            final double deltaAz = PassPredictor.shortestAzimuthDeltaDeg(
                    prev.getAzimuthDeg(), curr.getAzimuthDeg());
            unwrapped[i] = unwrapped[i - 1] + deltaAz;

            if (unwrapped[i] < minAz) {
                minAz = unwrapped[i];
            }
            if (unwrapped[i] > maxAz) {
                maxAz = unwrapped[i];
            }

            if (!north && PassPredictor.crossesAzimuthDeg(prev.getAzimuthDeg(), curr.getAzimuthDeg(), 0.0)) {
                north = true;
            }
            if (!south && PassPredictor.crossesAzimuthDeg(prev.getAzimuthDeg(), curr.getAzimuthDeg(), 180.0)) {
                south = true;
            }

            if (curr.getElevationDeg() > maxEl) {
                maxEl = curr.getElevationDeg();
                tca = curr.getTimeMillis();
            }

            final double dtSec = (curr.getTimeMillis() - prev.getTimeMillis()) / 1000.0;
            if (dtSec > 0.0) {
                final double azRate = Math.abs(deltaAz) / dtSec;
                if (azRate > maxAzRate) {
                    maxAzRate = azRate;
                    maxAzRateTime = curr.getTimeMillis();
                }
                final double elRate = Math.abs(curr.getElevationDeg() - prev.getElevationDeg()) / dtSec;
                if (elRate > maxElRate) {
                    maxElRate = elRate;
                }
            }
        }

        return new PassGeometry(
                copy,
                unwrapped,
                minAz,
                maxAz,
                north,
                south,
                maxEl,
                tca,
                maxAzRate,
                maxAzRateTime,
                maxElRate);
    }

    /**
     * @return unmodifiable list of pass samples
     */
    public List<PassSample> getSamples() {
        return samples;
    }

    /**
     * @return number of samples in the pass profile
     */
    public int getSampleCount() {
        return samples.size();
    }

    /**
     * @return first sample in the profile
     */
    public PassSample getStartSample() {
        return samples.get(0);
    }

    /**
     * @return last sample in the profile
     */
    public PassSample getEndSample() {
        return samples.get(samples.size() - 1);
    }

    /**
     * Returns the continuous unwrapped azimuth in degrees for the sample at {@code index},
     * anchored to the first sample's compass azimuth in {@code [0, 360)}.
     *
     * @param index sample index
     * @return unwrapped azimuth in degrees
     */
    public double getUnwrappedAzimuthDeg(final int index) {
        return unwrappedAzimuthDeg[index];
    }

    /**
     * @return minimum unwrapped azimuth reached during the pass, in degrees
     */
    public double getMinUnwrappedAzimuthDeg() {
        return minUnwrappedAzimuthDeg;
    }

    /**
     * @return maximum unwrapped azimuth reached during the pass, in degrees
     */
    public double getMaxUnwrappedAzimuthDeg() {
        return maxUnwrappedAzimuthDeg;
    }

    /**
     * @return total unwrapped azimuth span ({@code max - min}) in degrees
     */
    public double getAzimuthSpanDeg() {
        return maxUnwrappedAzimuthDeg - minUnwrappedAzimuthDeg;
    }

    /**
     * @return true if the pass crosses compass north ({@code 0° / 360°})
     */
    public boolean crossesNorth() {
        return crossesNorth;
    }

    /**
     * @return true if the pass crosses compass south ({@code 180°})
     */
    public boolean crossesSouth() {
        return crossesSouth;
    }

    /**
     * Checks whether the pass crosses an arbitrary compass bearing (for example,
     * a rotator's azimuth end stop).
     *
     * @param stopDeg bearing in degrees (normalised to {@code [0, 360)})
     * @return true if any consecutive sample transition crosses {@code stopDeg}
     */
    public boolean crossesAzimuth(final double stopDeg) {
        if (!Double.isFinite(stopDeg)) {
            throw new IllegalArgumentException("Stop azimuth must be finite");
        }
        final double normalizedStop = PassPredictor.normalizeAzimuthDeg(stopDeg);
        for (int i = 1; i < samples.size(); i++) {
            if (PassPredictor.crossesAzimuthDeg(
                    samples.get(i - 1).getAzimuthDeg(),
                    samples.get(i).getAzimuthDeg(),
                    normalizedStop)) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return maximum elevation across the profile in degrees
     */
    public double getMaxElevationDeg() {
        return maxElevationDeg;
    }

    /**
     * @return timestamp of maximum elevation (TCA) in Unix epoch milliseconds
     */
    public long getTcaMillis() {
        return tcaMillis;
    }

    /**
     * @return defensive {@link Date} copy of TCA
     */
    public Date getTCA() {
        return new Date(tcaMillis);
    }

    /**
     * @return peak topocentric azimuth slew rate required during the pass, in degrees/second
     */
    public double getMaxAzimuthRateDegPerSec() {
        return maxAzimuthRateDegPerSec;
    }

    /**
     * @return timestamp (epoch ms) at which {@link #getMaxAzimuthRateDegPerSec()} occurs
     */
    public long getMaxAzimuthRateTimeMillis() {
        return maxAzimuthRateTimeMillis;
    }

    /**
     * @return peak topocentric elevation slew rate required during the pass, in degrees/second
     */
    public double getMaxElevationRateDegPerSec() {
        return maxElevationRateDegPerSec;
    }
}
