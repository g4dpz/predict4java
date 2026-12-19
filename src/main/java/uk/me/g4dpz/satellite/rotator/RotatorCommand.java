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

import java.util.Objects;

/**
 * Immutable mapped rotator command for a single look-angle instant.
 */
public final class RotatorCommand {

    private final double commandAzimuthDeg;
    private final double commandElevationDeg;
    private final double compassAzimuthDeg;
    private final boolean flipped;
    private final boolean overshootClamped;
    private final double pointingErrorDeg;

    /**
     * Creates a new mapped rotator command.
     *
     * @param commandAzimuthDeg mechanical azimuth to command, in degrees
     * @param commandElevationDeg mechanical elevation to command, in degrees
     * @param compassAzimuthDeg unflipped sky compass azimuth in {@code [0, 360)} degrees
     * @param flipped true if the beam is currently pointed over zenith ({@code el > 90°})
     * @param overshootClamped true if azimuth was clamped at an end stop to absorb overshoot
     * @param pointingErrorDeg great-circle pointing error between commanded beam and sky target
     */
    public RotatorCommand(
            final double commandAzimuthDeg,
            final double commandElevationDeg,
            final double compassAzimuthDeg,
            final boolean flipped,
            final boolean overshootClamped,
            final double pointingErrorDeg) {
        this.commandAzimuthDeg = commandAzimuthDeg;
        this.commandElevationDeg = commandElevationDeg;
        this.compassAzimuthDeg = compassAzimuthDeg;
        this.flipped = flipped;
        this.overshootClamped = overshootClamped;
        this.pointingErrorDeg = pointingErrorDeg;
    }

    /**
     * @return mechanical azimuth command in degrees
     */
    public double getCommandAzimuthDeg() {
        return commandAzimuthDeg;
    }

    /**
     * @return mechanical elevation command in degrees
     */
    public double getCommandElevationDeg() {
        return commandElevationDeg;
    }

    /**
     * @return unflipped sky compass azimuth in {@code [0, 360)} degrees
     */
    public double getCompassAzimuthDeg() {
        return compassAzimuthDeg;
    }

    /**
     * @return true if this command uses flipped elevation ({@code el > 90°})
     */
    public boolean isFlipped() {
        return flipped;
    }

    /**
     * @return true if azimuth was held at an end stop to absorb small overshoot
     */
    public boolean isOvershootClamped() {
        return overshootClamped;
    }

    /**
     * @return great-circle pointing error in degrees between commanded beam and target sky direction
     */
    public double getPointingErrorDeg() {
        return pointingErrorDeg;
    }

    @Override
    public boolean equals(final Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof RotatorCommand)) {
            return false;
        }
        final RotatorCommand other = (RotatorCommand) obj;
        return Double.compare(commandAzimuthDeg, other.commandAzimuthDeg) == 0
                && Double.compare(commandElevationDeg, other.commandElevationDeg) == 0
                && Double.compare(compassAzimuthDeg, other.compassAzimuthDeg) == 0
                && flipped == other.flipped
                && overshootClamped == other.overshootClamped
                && Double.compare(pointingErrorDeg, other.pointingErrorDeg) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(commandAzimuthDeg, commandElevationDeg, compassAzimuthDeg,
                flipped, overshootClamped, pointingErrorDeg);
    }

    @Override
    public String toString() {
        return String.format("RotatorCommand[az=%.2f, el=%.2f, skyAz=%.2f, flipped=%s, clamped=%s, err=%.2f]",
                commandAzimuthDeg, commandElevationDeg, compassAzimuthDeg,
                flipped, overshootClamped, pointingErrorDeg);
    }
}
