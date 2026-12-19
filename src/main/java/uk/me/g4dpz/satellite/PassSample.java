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

import java.util.Date;
import java.util.Objects;

/**
 * Immutable timestamped topocentric look-angle sample for a satellite pass.
 *
 * <p>Azimuth is stored normalised to {@code [0, 360)} degrees and elevation in degrees.</p>
 */
public final class PassSample {

    private final long timeMillis;
    private final double azimuthDeg;
    private final double elevationDeg;

    /**
     * Creates a new pass sample.
     *
     * @param timeMillis Unix epoch timestamp in milliseconds
     * @param azimuthDeg topocentric azimuth in degrees (normalised to {@code [0, 360)})
     * @param elevationDeg topocentric elevation in degrees
     */
    public PassSample(final long timeMillis, final double azimuthDeg, final double elevationDeg) {
        if (!Double.isFinite(azimuthDeg) || !Double.isFinite(elevationDeg)) {
            throw new IllegalArgumentException("Azimuth and elevation must be finite");
        }
        this.timeMillis = timeMillis;
        this.azimuthDeg = PassPredictor.normalizeAzimuthDeg(azimuthDeg);
        this.elevationDeg = elevationDeg;
    }

    /**
     * @return Unix epoch timestamp in milliseconds
     */
    public long getTimeMillis() {
        return timeMillis;
    }

    /**
     * @return defensive {@link Date} copy of the sample timestamp
     */
    public Date getTime() {
        return new Date(timeMillis);
    }

    /**
     * @return topocentric azimuth in degrees, in {@code [0, 360)}
     */
    public double getAzimuthDeg() {
        return azimuthDeg;
    }

    /**
     * @return topocentric elevation in degrees
     */
    public double getElevationDeg() {
        return elevationDeg;
    }

    @Override
    public boolean equals(final Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof PassSample)) {
            return false;
        }
        final PassSample other = (PassSample) obj;
        return timeMillis == other.timeMillis
                && Double.compare(azimuthDeg, other.azimuthDeg) == 0
                && Double.compare(elevationDeg, other.elevationDeg) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(timeMillis, azimuthDeg, elevationDeg);
    }

    @Override
    public String toString() {
        return String.format("PassSample[timeMillis=%d, az=%.2f deg, el=%.2f deg]",
                timeMillis, azimuthDeg, elevationDeg);
    }
}
