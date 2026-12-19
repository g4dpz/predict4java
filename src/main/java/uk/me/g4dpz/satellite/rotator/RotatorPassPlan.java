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

import uk.me.g4dpz.satellite.PassGeometry;
import uk.me.g4dpz.satellite.PassPredictor;

import java.util.Collections;
import java.util.List;

/**
 * Immutable whole-pass rotator plan produced by {@link RotatorPassPlanner}.
 *
 * <p>Provides both planned command diagnostics over the pass profile and live look-angle
 * mapping ({@link #mapLive(double, double)} and {@link #mapLive(long, double, double)})
 * so tracking follows live ephemeris on the locked branch rather than replaying waypoints.</p>
 */
public final class RotatorPassPlan {

    private final PassGeometry passGeometry;
    private final RotatorCapabilities capabilities;
    private final RotatorPassBranch branch;
    private final List<RotatorCommand> plannedCommands;
    private final int unwindCount;
    private final int absorbedOvershootPoints;
    private final double totalClampErrorDeg;
    private final double maxPointingErrorDeg;
    private final double totalAzimuthTravelDeg;
    private final double estimatedSignalLossSec;
    private final double prePositionLeadTimeSec;
    private final double initialSlewDistanceDeg;

    // Live-mapping state for whole-pass branches (continuous or single-unwind split)
    private final double preUnwindMinRelDeg;
    private final double preUnwindMaxRelDeg;
    private final boolean hasUnwindSplit;
    private final long unwindTimeMillis;
    private final double postUnwindMinRelDeg;
    private final double postUnwindMaxRelDeg;

    // Live-mapping state for over-the-top zenith plane branches
    private final double overTheTopPlaneCompassAzDeg;
    private final double overTheTopPlaneWireAzDeg;

    RotatorPassPlan(
            final PassGeometry passGeometry,
            final RotatorCapabilities capabilities,
            final RotatorPassBranch branch,
            final List<RotatorCommand> plannedCommands,
            final int unwindCount,
            final int absorbedOvershootPoints,
            final double totalClampErrorDeg,
            final double maxPointingErrorDeg,
            final double totalAzimuthTravelDeg,
            final double estimatedSignalLossSec,
            final double prePositionLeadTimeSec,
            final double initialSlewDistanceDeg,
            final double preUnwindMinRelDeg,
            final double preUnwindMaxRelDeg,
            final boolean hasUnwindSplit,
            final long unwindTimeMillis,
            final double postUnwindMinRelDeg,
            final double postUnwindMaxRelDeg,
            final double overTheTopPlaneCompassAzDeg,
            final double overTheTopPlaneWireAzDeg) {
        this.passGeometry = passGeometry;
        this.capabilities = capabilities;
        this.branch = branch;
        this.plannedCommands = Collections.unmodifiableList(plannedCommands);
        this.unwindCount = unwindCount;
        this.absorbedOvershootPoints = absorbedOvershootPoints;
        this.totalClampErrorDeg = totalClampErrorDeg;
        this.maxPointingErrorDeg = maxPointingErrorDeg;
        this.totalAzimuthTravelDeg = totalAzimuthTravelDeg;
        this.estimatedSignalLossSec = estimatedSignalLossSec;
        this.prePositionLeadTimeSec = prePositionLeadTimeSec;
        this.initialSlewDistanceDeg = initialSlewDistanceDeg;
        this.preUnwindMinRelDeg = preUnwindMinRelDeg;
        this.preUnwindMaxRelDeg = preUnwindMaxRelDeg;
        this.hasUnwindSplit = hasUnwindSplit;
        this.unwindTimeMillis = unwindTimeMillis;
        this.postUnwindMinRelDeg = postUnwindMinRelDeg;
        this.postUnwindMaxRelDeg = postUnwindMaxRelDeg;
        this.overTheTopPlaneCompassAzDeg = overTheTopPlaneCompassAzDeg;
        this.overTheTopPlaneWireAzDeg = overTheTopPlaneWireAzDeg;
    }

    /**
     * @return the underlying {@link PassGeometry}
     */
    public PassGeometry getPassGeometry() {
        return passGeometry;
    }

    /**
     * @return the {@link RotatorCapabilities} used to build this plan
     */
    public RotatorCapabilities getCapabilities() {
        return capabilities;
    }

    /**
     * @return selected tracking branch
     */
    public RotatorPassBranch getBranch() {
        return branch;
    }

    /**
     * @return unmodifiable list of planned commands corresponding 1-to-1 with {@link PassGeometry#getSamples()}
     */
    public List<RotatorCommand> getPlannedCommands() {
        return plannedCommands;
    }

    /**
     * @return number of consecutive mechanical azimuth jumps exceeding 180°
     */
    public int getUnwindCount() {
        return unwindCount;
    }

    /**
     * @return number of profile points where end-stop overshoot was absorbed by clamping
     */
    public int getAbsorbedOvershootPoints() {
        return absorbedOvershootPoints;
    }

    /**
     * @return sum of end-stop clamp errors in degrees across the profile
     */
    public double getTotalClampErrorDeg() {
        return totalClampErrorDeg;
    }

    /**
     * @return maximum pointing error in degrees across the planned profile
     */
    public double getMaxPointingErrorDeg() {
        return maxPointingErrorDeg;
    }

    /**
     * @return total mechanical azimuth travel across the pass, in degrees
     */
    public double getTotalAzimuthTravelDeg() {
        return totalAzimuthTravelDeg;
    }

    /**
     * @return estimated total seconds where required mechanical slew exceeds axis slew rates
     */
    public double getEstimatedSignalLossSec() {
        return estimatedSignalLossSec;
    }

    /**
     * @return recommended pre-position lead time before AOS in seconds (slew time + 5 s settling margin)
     */
    public double getPrePositionLeadTimeSec() {
        return prePositionLeadTimeSec;
    }

    /**
     * @return initial mechanical azimuth slew distance from start azimuth to first command, in degrees
     */
    public double getInitialSlewDistanceDeg() {
        return initialSlewDistanceDeg;
    }

    /**
     * @return true if this plan contains a planned mid-pass unwind split
     */
    public boolean hasUnwindSplit() {
        return hasUnwindSplit;
    }

    /**
     * @return epoch milliseconds of the planned unwind split, or {@code -1} if continuous
     */
    public long getUnwindTimeMillis() {
        return unwindTimeMillis;
    }

    /**
     * Maps live sky look angles onto the locked branch without requiring a timestamp.
     *
     * <p>For continuous whole-pass branches and over-the-top branches this produces the exact
     * branch command. For a discontinuous plan with an unwind split, prefer
     * {@link #mapLive(long, double, double)} so the planned unwind time is honoured.</p>
     *
     * @param skyAzimuthDeg live topocentric azimuth in degrees
     * @param skyElevationDeg live topocentric elevation in degrees
     * @return mapped {@link RotatorCommand}
     */
    public RotatorCommand mapLive(final double skyAzimuthDeg, final double skyElevationDeg) {
        return mapLiveInternal(false, 0L, skyAzimuthDeg, skyElevationDeg);
    }

    /**
     * Maps live sky look angles at {@code timeMillis} onto the locked branch.
     *
     * @param timeMillis live observation timestamp in Unix epoch milliseconds
     * @param skyAzimuthDeg live topocentric azimuth in degrees
     * @param skyElevationDeg live topocentric elevation in degrees
     * @return mapped {@link RotatorCommand}
     */
    public RotatorCommand mapLive(
            final long timeMillis,
            final double skyAzimuthDeg,
            final double skyElevationDeg) {
        return mapLiveInternal(true, timeMillis, skyAzimuthDeg, skyElevationDeg);
    }

    private RotatorCommand mapLiveInternal(
            final boolean hasTime,
            final long timeMillis,
            final double skyAzimuthDeg,
            final double skyElevationDeg) {
        if (!Double.isFinite(skyAzimuthDeg) || !Double.isFinite(skyElevationDeg)) {
            throw new IllegalArgumentException("Sky azimuth and elevation must be finite");
        }
        final double compassAz = PassPredictor.normalizeAzimuthDeg(skyAzimuthDeg);

        if (branch.isOverTheTop()) {
            return RotatorPassPlanner.mapOverTheTopPoint(
                    compassAz,
                    skyElevationDeg,
                    overTheTopPlaneCompassAzDeg,
                    overTheTopPlaneWireAzDeg,
                    capabilities);
        }

        final boolean flipped = branch.isWholePassFlipped();
        final double workingAz = flipped ? PassPredictor.normalizeAzimuthDeg(compassAz + 180.0) : compassAz;
        final double stopDeg = capabilities.getAzimuthEndStopDeg();
        final double rel = PassPredictor.normalizeAzimuthDeg(workingAz - stopDeg);

        final double minRel;
        final double maxRel;
        if (hasUnwindSplit) {
            if (hasTime) {
                if (timeMillis < unwindTimeMillis) {
                    minRel = preUnwindMinRelDeg;
                    maxRel = preUnwindMaxRelDeg;
                } else {
                    minRel = postUnwindMinRelDeg;
                    maxRel = postUnwindMaxRelDeg;
                }
            } else {
                final double preCandidate = closestTurnToInterval(rel, preUnwindMinRelDeg, preUnwindMaxRelDeg);
                final double postCandidate = closestTurnToInterval(rel, postUnwindMinRelDeg, postUnwindMaxRelDeg);
                final double preDist = distanceToInterval(preCandidate, preUnwindMinRelDeg, preUnwindMaxRelDeg);
                final double postDist = distanceToInterval(postCandidate, postUnwindMinRelDeg, postUnwindMaxRelDeg);
                if (preDist <= postDist) {
                    minRel = preUnwindMinRelDeg;
                    maxRel = preUnwindMaxRelDeg;
                } else {
                    minRel = postUnwindMinRelDeg;
                    maxRel = postUnwindMaxRelDeg;
                }
            }
        } else {
            minRel = preUnwindMinRelDeg;
            maxRel = preUnwindMaxRelDeg;
        }

        final double targetRel = closestTurnToInterval(rel, minRel, maxRel);
        return RotatorPassPlanner.mapStopRelativePoint(
                compassAz, skyElevationDeg, targetRel, flipped, capabilities);
    }

    private static double closestTurnToInterval(
            final double relIn360,
            final double minRel,
            final double maxRel) {
        double best = relIn360;
        double bestDist = distanceToInterval(best, minRel, maxRel);
        for (int turn = -1; turn <= 2; turn++) {
            final double candidate = relIn360 + 360.0 * turn;
            final double dist = distanceToInterval(candidate, minRel, maxRel);
            if (dist < bestDist) {
                bestDist = dist;
                best = candidate;
            }
        }
        return best;
    }

    private static double distanceToInterval(final double value, final double min, final double max) {
        if (value < min) {
            return min - value;
        }
        if (value > max) {
            return value - max;
        }
        return 0.0;
    }
}
