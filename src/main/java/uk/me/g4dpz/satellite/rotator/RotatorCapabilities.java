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

import uk.me.g4dpz.satellite.PassPredictor;

/**
 * Immutable physical capabilities and planning constraints of an azimuth/elevation rotator.
 */
public final class RotatorCapabilities {

    private final double maxAzimuthDeg;
    private final double azimuthEndStopDeg;
    private final double minElevationDeg;
    private final double maxElevationDeg;
    private final boolean azimuthOnly;
    private final boolean allowFlip;
    private final boolean allowOverTheTop;
    private final double keyholeThresholdDeg;
    private final double maxOverTheTopPointingErrorDeg;
    private final double azimuthSlewRateDegPerSec;
    private final double elevationSlewRateDegPerSec;
    private final double overshootAbsorptionDeg;
    private final double startAzimuthDeg;
    private final double startElevationDeg;

    private RotatorCapabilities(final Builder builder) {
        this.maxAzimuthDeg = builder.maxAzimuthDeg;
        this.azimuthEndStopDeg = builder.azimuthEndStopDeg;
        this.minElevationDeg = builder.minElevationDeg;
        this.maxElevationDeg = builder.maxElevationDeg;
        this.azimuthOnly = builder.azimuthOnly;
        this.allowFlip = builder.allowFlip;
        this.allowOverTheTop = builder.allowOverTheTop;
        this.keyholeThresholdDeg = builder.keyholeThresholdDeg;
        this.maxOverTheTopPointingErrorDeg = builder.maxOverTheTopPointingErrorDeg;
        this.azimuthSlewRateDegPerSec = builder.azimuthSlewRateDegPerSec;
        this.elevationSlewRateDegPerSec = builder.elevationSlewRateDegPerSec;
        this.overshootAbsorptionDeg = builder.overshootAbsorptionDeg;
        this.startAzimuthDeg = builder.startAzimuthDeg;
        this.startElevationDeg = builder.startElevationDeg;
    }

    /**
     * @return a new {@link Builder} initialised with defaults (360°/90°, north stop, 3°/s slew)
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * @return configured maximum azimuth travel in degrees (typically 360 or 450)
     */
    public double getMaxAzimuthDeg() {
        return maxAzimuthDeg;
    }

    /**
     * @return mechanical azimuth end-stop bearing in {@code [0, 360)} degrees ({@code 0} for north stop)
     */
    public double getAzimuthEndStopDeg() {
        return azimuthEndStopDeg;
    }

    /**
     * Effective mechanical azimuth span in stop-relative coordinates. Extended overlap above 360°
     * is only active for north-stop rotators ({@code azimuthEndStopDeg == 0}).
     *
     * @return effective maximum azimuth in degrees
     */
    public double getEffectiveMaxAzimuthDeg() {
        return azimuthEndStopDeg == 0.0 ? maxAzimuthDeg : 360.0;
    }

    /**
     * @return true when extended overlap beyond 360° is available
     */
    public boolean isExtendedOverlapSupported() {
        return getEffectiveMaxAzimuthDeg() > 360.0;
    }

    /**
     * @return minimum elevation angle in degrees
     */
    public double getMinElevationDeg() {
        return minElevationDeg;
    }

    /**
     * @return maximum elevation angle in degrees (typically 90 or 180)
     */
    public double getMaxElevationDeg() {
        return maxElevationDeg;
    }

    /**
     * @return true if the rotator has no elevation axis
     */
    public boolean isAzimuthOnly() {
        return azimuthOnly;
    }

    /**
     * @return true if flipped ({@code el > 90°}) whole-pass tracking is permitted and supported
     */
    public boolean isFlipCapable() {
        return !azimuthOnly && maxElevationDeg >= 180.0 && allowFlip;
    }

    /**
     * @return true if true over-the-top ({@code 0° -> 90° -> 180°}) zenith tracking is permitted
     */
    public boolean isOverTheTopCapable() {
        return isFlipCapable() && allowOverTheTop;
    }

    /**
     * @return elevation threshold in degrees above which over-the-top zenith tracking may be considered
     */
    public double getKeyholeThresholdDeg() {
        return keyholeThresholdDeg;
    }

    /**
     * @return maximum acceptable pointing error in degrees for an over-the-top zenith pass
     */
    public double getMaxOverTheTopPointingErrorDeg() {
        return maxOverTheTopPointingErrorDeg;
    }

    /**
     * @return azimuth axis slew rate in degrees per second
     */
    public double getAzimuthSlewRateDegPerSec() {
        return azimuthSlewRateDegPerSec;
    }

    /**
     * @return elevation axis slew rate in degrees per second
     */
    public double getElevationSlewRateDegPerSec() {
        return elevationSlewRateDegPerSec;
    }

    /**
     * @return maximum end-stop overshoot in degrees that may be absorbed by holding at the stop
     */
    public double getOvershootAbsorptionDeg() {
        return overshootAbsorptionDeg;
    }

    /**
     * @return initial mechanical azimuth at planning time, in degrees
     */
    public double getStartAzimuthDeg() {
        return startAzimuthDeg;
    }

    /**
     * @return initial mechanical elevation at planning time, in degrees
     */
    public double getStartElevationDeg() {
        return startElevationDeg;
    }

    /**
     * Fluent builder for {@link RotatorCapabilities}.
     */
    public static final class Builder {

        private double maxAzimuthDeg = 360.0;
        private double azimuthEndStopDeg = 0.0;
        private double minElevationDeg = 0.0;
        private double maxElevationDeg = 90.0;
        private boolean azimuthOnly = false;
        private boolean allowFlip = false;
        private boolean allowOverTheTop = false;
        private double keyholeThresholdDeg = 80.0;
        private double maxOverTheTopPointingErrorDeg = 10.0;
        private double azimuthSlewRateDegPerSec = 3.0;
        private double elevationSlewRateDegPerSec = 3.0;
        private double overshootAbsorptionDeg = 1.0;
        private double startAzimuthDeg = 0.0;
        private double startElevationDeg = 0.0;

        private Builder() {
        }

        public Builder maxAzimuthDeg(final double value) {
            this.maxAzimuthDeg = value;
            return this;
        }

        public Builder azimuthEndStopDeg(final double value) {
            this.azimuthEndStopDeg = value;
            return this;
        }

        public Builder minElevationDeg(final double value) {
            this.minElevationDeg = value;
            return this;
        }

        public Builder maxElevationDeg(final double value) {
            this.maxElevationDeg = value;
            return this;
        }

        public Builder azimuthOnly(final boolean value) {
            this.azimuthOnly = value;
            return this;
        }

        public Builder allowFlip(final boolean value) {
            this.allowFlip = value;
            return this;
        }

        public Builder allowOverTheTop(final boolean value) {
            this.allowOverTheTop = value;
            return this;
        }

        public Builder keyholeThresholdDeg(final double value) {
            this.keyholeThresholdDeg = value;
            return this;
        }

        public Builder maxOverTheTopPointingErrorDeg(final double value) {
            this.maxOverTheTopPointingErrorDeg = value;
            return this;
        }

        public Builder slewRateDegPerSec(final double value) {
            this.azimuthSlewRateDegPerSec = value;
            this.elevationSlewRateDegPerSec = value;
            return this;
        }

        public Builder azimuthSlewRateDegPerSec(final double value) {
            this.azimuthSlewRateDegPerSec = value;
            return this;
        }

        public Builder elevationSlewRateDegPerSec(final double value) {
            this.elevationSlewRateDegPerSec = value;
            return this;
        }

        public Builder overshootAbsorptionDeg(final double value) {
            this.overshootAbsorptionDeg = value;
            return this;
        }

        public Builder startAzimuthDeg(final double value) {
            this.startAzimuthDeg = value;
            return this;
        }

        public Builder startElevationDeg(final double value) {
            this.startElevationDeg = value;
            return this;
        }

        /**
         * Validates fields and constructs an immutable {@link RotatorCapabilities}.
         *
         * @return validated {@link RotatorCapabilities}
         */
        public RotatorCapabilities build() {
            if (!Double.isFinite(maxAzimuthDeg) || maxAzimuthDeg < 360.0 || maxAzimuthDeg > 720.0) {
                throw new IllegalArgumentException("maxAzimuthDeg must be in [360, 720]");
            }
            if (!Double.isFinite(azimuthEndStopDeg)) {
                throw new IllegalArgumentException("azimuthEndStopDeg must be finite");
            }
            azimuthEndStopDeg = PassPredictor.normalizeAzimuthDeg(azimuthEndStopDeg);
            if (!Double.isFinite(minElevationDeg) || !Double.isFinite(maxElevationDeg)
                    || maxElevationDeg < minElevationDeg || maxElevationDeg > 180.0) {
                throw new IllegalArgumentException("Invalid elevation bounds");
            }
            if (!Double.isFinite(keyholeThresholdDeg) || keyholeThresholdDeg < 0.0 || keyholeThresholdDeg > 90.0) {
                throw new IllegalArgumentException("keyholeThresholdDeg must be in [0, 90]");
            }
            if (!Double.isFinite(maxOverTheTopPointingErrorDeg)
                    || maxOverTheTopPointingErrorDeg < 0.0 || maxOverTheTopPointingErrorDeg > 45.0) {
                throw new IllegalArgumentException("maxOverTheTopPointingErrorDeg must be in [0, 45]");
            }
            if (!Double.isFinite(azimuthSlewRateDegPerSec) || azimuthSlewRateDegPerSec <= 0.0) {
                throw new IllegalArgumentException("azimuthSlewRateDegPerSec must be positive");
            }
            if (!Double.isFinite(elevationSlewRateDegPerSec) || elevationSlewRateDegPerSec <= 0.0) {
                throw new IllegalArgumentException("elevationSlewRateDegPerSec must be positive");
            }
            if (!Double.isFinite(overshootAbsorptionDeg) || overshootAbsorptionDeg < 0.0) {
                throw new IllegalArgumentException("overshootAbsorptionDeg must be non-negative");
            }
            if (!Double.isFinite(startAzimuthDeg) || !Double.isFinite(startElevationDeg)) {
                throw new IllegalArgumentException("Start azimuth and elevation must be finite");
            }
            return new RotatorCapabilities(this);
        }
    }
}
