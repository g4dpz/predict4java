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

/**
 * Mechanical tracking branch selected for a satellite pass.
 */
public enum RotatorPassBranch {

    /** Unflipped tracking in the primary {@code [0°, 360°]} azimuth range. */
    NORMAL_PRIMARY,

    /** Unflipped tracking using the extended {@code (360°, maxAz]} overlap range. */
    NORMAL_EXTENDED,

    /** Whole-pass flipped ({@code az + 180°, 180° - el}) in the primary azimuth range. */
    FLIPPED_PRIMARY,

    /** Whole-pass flipped using the extended overlap range. */
    FLIPPED_EXTENDED,

    /**
     * True over-the-top zenith pass: starts normal ({@code el -> 90°}) and continues flipped
     * ({@code 90° -> 180°}) along a fixed azimuth plane.
     */
    OVER_THE_TOP_NORMAL_TO_FLIPPED,

    /**
     * True over-the-top zenith pass: starts flipped ({@code 180° -> 90°}) and finishes normal
     * ({@code 90° -> 0°}) along a fixed azimuth plane.
     */
    OVER_THE_TOP_FLIPPED_TO_NORMAL;

    /**
     * @return true if the pass uses the extended azimuth overlap band above 360°
     */
    public boolean isExtended() {
        return this == NORMAL_EXTENDED || this == FLIPPED_EXTENDED;
    }

    /**
     * @return true if the entire pass is tracked flipped ({@code el > 90°})
     */
    public boolean isWholePassFlipped() {
        return this == FLIPPED_PRIMARY || this == FLIPPED_EXTENDED;
    }

    /**
     * @return true if the pass starts with elevation flipped ({@code el > 90°})
     */
    public boolean startsFlipped() {
        return isWholePassFlipped() || this == OVER_THE_TOP_FLIPPED_TO_NORMAL;
    }

    /**
     * @return true if the pass uses elevation angles above 90° at any point
     */
    public boolean usesFlippedElevation() {
        return isWholePassFlipped() || isOverTheTop();
    }

    /**
     * @return true if the pass crosses over zenith through {@code el = 90°}
     */
    public boolean isOverTheTop() {
        return this == OVER_THE_TOP_NORMAL_TO_FLIPPED || this == OVER_THE_TOP_FLIPPED_TO_NORMAL;
    }
}
