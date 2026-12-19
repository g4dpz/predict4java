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
import uk.me.g4dpz.satellite.PassSample;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure, stateless, deterministic whole-pass rotator path planner.
 *
 * <p>Evaluates candidate whole-pass branches (primary, extended 450° overlap, whole-pass flipped,
 * and optional true over-the-top zenith passes) against physical {@link RotatorCapabilities} and
 * chooses the optimal branch according to continuity, slew followability, lowest-elevation unwind
 * placement, normal preference, start distance, and pointing error.</p>
 */
public final class RotatorPassPlanner {

    private static final double PRE_POSITION_SETTLING_SEC = 5.0;
    private static final double TIE_EPSILON = 1e-6;

    private RotatorPassPlanner() {
    }

    /**
     * Plans the optimal rotator path for the supplied {@link PassGeometry} and
     * {@link RotatorCapabilities}.
     *
     * @param geometry pass geometry (samples and metadata)
     * @param capabilities physical rotator limits and starting position
     * @return immutable {@link RotatorPassPlan}
     * @throws IllegalArgumentException if {@code geometry} or {@code capabilities} is null
     */
    public static RotatorPassPlan plan(
            final PassGeometry geometry,
            final RotatorCapabilities capabilities) {
        if (geometry == null) {
            throw new IllegalArgumentException("PassGeometry must not be null");
        }
        if (capabilities == null) {
            throw new IllegalArgumentException("RotatorCapabilities must not be null");
        }

        final List<CandidatePlan> candidates = new ArrayList<CandidatePlan>(8);

        // 1. Normal whole-pass candidates (continuous shifts or lowest-elevation single unwind)
        addWholePassCandidates(candidates, geometry, capabilities, false);

        // 2. Flipped whole-pass candidates (only when flip is permitted and supported)
        if (capabilities.isFlipCapable()) {
            addWholePassCandidates(candidates, geometry, capabilities, true);
        }

        // 3. True over-the-top zenith candidates (only when permitted and above keyhole threshold)
        if (capabilities.isOverTheTopCapable()
                && geometry.getMaxElevationDeg() >= capabilities.getKeyholeThresholdDeg()) {
            addOverTheTopCandidates(candidates, geometry, capabilities);
        }

        CandidatePlan best = candidates.get(0);
        for (int i = 1; i < candidates.size(); i++) {
            final CandidatePlan current = candidates.get(i);
            if (isBetter(current, best)) {
                best = current;
            }
        }
        return best.plan;
    }

    private static void addWholePassCandidates(
            final List<CandidatePlan> candidates,
            final PassGeometry geometry,
            final RotatorCapabilities capabilities,
            final boolean flipped) {
        final List<PassSample> samples = geometry.getSamples();
        final int count = samples.size();
        final double stopDeg = capabilities.getAzimuthEndStopDeg();
        final double maxAz = capabilities.getEffectiveMaxAzimuthDeg();
        final double overshoot = capabilities.getOvershootAbsorptionDeg();

        // Build continuous unwrapped stop-relative azimuth sequence
        final double[] unwrappedRel = new double[count];
        final double firstWorkingAz = workingAzimuth(samples.get(0).getAzimuthDeg(), flipped);
        unwrappedRel[0] = PassPredictor.normalizeAzimuthDeg(firstWorkingAz - stopDeg);
        double minU = unwrappedRel[0];
        double maxU = unwrappedRel[0];

        for (int i = 1; i < count; i++) {
            final double prevAz = workingAzimuth(samples.get(i - 1).getAzimuthDeg(), flipped);
            final double currAz = workingAzimuth(samples.get(i).getAzimuthDeg(), flipped);
            final double delta = PassPredictor.shortestAzimuthDeltaDeg(prevAz, currAz);
            unwrappedRel[i] = unwrappedRel[i - 1] + delta;
            if (unwrappedRel[i] < minU) {
                minU = unwrappedRel[i];
            }
            if (unwrappedRel[i] > maxU) {
                maxU = unwrappedRel[i];
            }
        }

        // Try all integer 360° shifts that can place the entire pass within [-overshoot, maxAz + overshoot]
        final int minTurn = (int) Math.floor((-overshoot - minU) / 360.0) - 1;
        final int maxTurn = (int) Math.ceil((maxAz + overshoot - maxU) / 360.0) + 1;
        boolean foundContinuous = false;

        for (int turn = minTurn; turn <= maxTurn; turn++) {
            final double shift = 360.0 * turn;
            final double shiftedMin = minU + shift;
            final double shiftedMax = maxU + shift;
            if (shiftedMin >= -overshoot - TIE_EPSILON && shiftedMax <= maxAz + overshoot + TIE_EPSILON) {
                foundContinuous = true;
                final boolean usesExtended = shiftedMax > 360.0 + TIE_EPSILON
                        && capabilities.isExtendedOverlapSupported();
                final RotatorPassBranch branch = resolveWholePassBranch(flipped, usesExtended);
                candidates.add(evaluateContinuousWholePass(
                        geometry, capabilities, branch, flipped, unwrappedRel, shift, shiftedMin, shiftedMax));
            }
        }

        if (!foundContinuous) {
            final CandidatePlan splitPlan = buildLowestElevationUnwindPlan(
                    geometry, capabilities, flipped, unwrappedRel);
            if (splitPlan != null) {
                candidates.add(splitPlan);
            } else {
                candidates.add(buildFallbackWrappedPlan(geometry, capabilities, flipped));
            }
        }
    }

    private static CandidatePlan evaluateContinuousWholePass(
            final PassGeometry geometry,
            final RotatorCapabilities capabilities,
            final RotatorPassBranch branch,
            final boolean flipped,
            final double[] unwrappedRel,
            final double shift,
            final double minRel,
            final double maxRel) {
        final List<PassSample> samples = geometry.getSamples();
        final int count = samples.size();
        final List<RotatorCommand> commands = new ArrayList<RotatorCommand>(count);
        final double[] targetRelArr = new double[count];
        final double[] mechRel = new double[count];

        for (int i = 0; i < count; i++) {
            final PassSample sample = samples.get(i);
            final double targetRel = unwrappedRel[i] + shift;
            targetRelArr[i] = targetRel;
            final double clampedRel = clampStopRelative(targetRel, capabilities);
            mechRel[i] = clampedRel;
            commands.add(mapStopRelativePoint(
                    sample.getAzimuthDeg(), sample.getElevationDeg(), targetRel, flipped, capabilities));
        }

        return summarizePlan(
                geometry, capabilities, branch, commands, targetRelArr, mechRel,
                0.0, minRel, maxRel, false, -1L, 0.0, 0.0, 0.0, 0.0);
    }

    private static CandidatePlan buildLowestElevationUnwindPlan(
            final PassGeometry geometry,
            final RotatorCapabilities capabilities,
            final boolean flipped,
            final double[] unwrappedRel) {
        final List<PassSample> samples = geometry.getSamples();
        final int count = samples.size();
        if (count < 2) {
            return null;
        }
        final double maxAz = capabilities.getEffectiveMaxAzimuthDeg();
        final double overshoot = capabilities.getOvershootAbsorptionDeg();

        final double[] preMin = new double[count];
        final double[] preMax = new double[count];
        preMin[0] = unwrappedRel[0];
        preMax[0] = unwrappedRel[0];
        for (int i = 1; i < count; i++) {
            preMin[i] = Math.min(preMin[i - 1], unwrappedRel[i]);
            preMax[i] = Math.max(preMax[i - 1], unwrappedRel[i]);
        }

        final double[] postMin = new double[count];
        final double[] postMax = new double[count];
        postMin[count - 1] = unwrappedRel[count - 1];
        postMax[count - 1] = unwrappedRel[count - 1];
        for (int i = count - 2; i >= 0; i--) {
            postMin[i] = Math.min(postMin[i + 1], unwrappedRel[i]);
            postMax[i] = Math.max(postMax[i + 1], unwrappedRel[i]);
        }

        int bestSplit = -1;
        double bestSplitEl = Double.POSITIVE_INFINITY;
        double bestPreShift = 0.0;
        double bestPostShift = 0.0;

        final double startRel = startMechanicalRelAz(capabilities);

        for (int split = 1; split < count; split++) {
            final Double preShift = findBestShift(
                    preMin[split - 1], preMax[split - 1], maxAz, overshoot,
                    unwrappedRel[0], startRel);
            if (preShift == null) {
                continue;
            }
            final Double postShift = findBestShift(
                    postMin[split], postMax[split], maxAz, overshoot,
                    unwrappedRel[split], unwrappedRel[split - 1] + preShift);
            if (postShift == null) {
                continue;
            }

            final double splitEl = Math.max(
                    samples.get(split - 1).getElevationDeg(),
                    samples.get(split).getElevationDeg());
            if (splitEl < bestSplitEl - TIE_EPSILON) {
                bestSplitEl = splitEl;
                bestSplit = split;
                bestPreShift = preShift;
                bestPostShift = postShift;
            }
        }

        if (bestSplit < 0) {
            return null;
        }

        final List<RotatorCommand> commands = new ArrayList<RotatorCommand>(count);
        final double[] targetRelArr = new double[count];
        final double[] mechRel = new double[count];
        boolean usesExtended = false;

        for (int i = 0; i < count; i++) {
            final PassSample sample = samples.get(i);
            final double shift = i < bestSplit ? bestPreShift : bestPostShift;
            final double targetRel = unwrappedRel[i] + shift;
            targetRelArr[i] = targetRel;
            final double clampedRel = clampStopRelative(targetRel, capabilities);
            if (clampedRel > 360.0 + TIE_EPSILON) {
                usesExtended = true;
            }
            mechRel[i] = clampedRel;
            commands.add(mapStopRelativePoint(
                    sample.getAzimuthDeg(), sample.getElevationDeg(), targetRel, flipped, capabilities));
        }

        final long unwindTimeMs = computeUnwindTimestamp(
                samples.get(bestSplit - 1).getTimeMillis(),
                samples.get(bestSplit).getTimeMillis(),
                unwrappedRel[bestSplit - 1] + bestPreShift,
                unwrappedRel[bestSplit] + bestPreShift,
                maxAz);

        final RotatorPassBranch branch = resolveWholePassBranch(flipped, usesExtended);
        return summarizePlan(
                geometry, capabilities, branch, commands, targetRelArr, mechRel,
                bestSplitEl,
                preMin[bestSplit - 1] + bestPreShift,
                preMax[bestSplit - 1] + bestPreShift,
                true,
                unwindTimeMs,
                postMin[bestSplit] + bestPostShift,
                postMax[bestSplit] + bestPostShift,
                0.0, 0.0);
    }

    private static long computeUnwindTimestamp(
            final long t0,
            final long t1,
            final double preAz0,
            final double preAz1,
            final double maxAz) {
        if (t1 <= t0) {
            return t1;
        }
        if (preAz1 < 0.0 && preAz0 >= 0.0) {
            final double frac = preAz0 / (preAz0 - preAz1);
            return t0 + Math.round(clamp(frac, 0.0, 1.0) * (t1 - t0));
        }
        if (preAz1 > maxAz && preAz0 <= maxAz) {
            final double frac = (maxAz - preAz0) / (preAz1 - preAz0);
            return t0 + Math.round(clamp(frac, 0.0, 1.0) * (t1 - t0));
        }
        return t1;
    }

    private static Double findBestShift(
            final double minU,
            final double maxU,
            final double maxAz,
            final double overshoot,
            final double anchorU,
            final double referenceRel) {
        final int minTurn = (int) Math.floor((-overshoot - minU) / 360.0) - 1;
        final int maxTurn = (int) Math.ceil((maxAz + overshoot - maxU) / 360.0) + 1;
        Double bestShift = null;
        double bestDist = Double.POSITIVE_INFINITY;

        for (int turn = minTurn; turn <= maxTurn; turn++) {
            final double shift = 360.0 * turn;
            if (minU + shift >= -overshoot - TIE_EPSILON && maxU + shift <= maxAz + overshoot + TIE_EPSILON) {
                final double dist = Math.abs((anchorU + shift) - referenceRel);
                if (dist < bestDist) {
                    bestDist = dist;
                    bestShift = shift;
                }
            }
        }
        return bestShift;
    }

    private static CandidatePlan buildFallbackWrappedPlan(
            final PassGeometry geometry,
            final RotatorCapabilities capabilities,
            final boolean flipped) {
        final List<PassSample> samples = geometry.getSamples();
        final int count = samples.size();
        final double stopDeg = capabilities.getAzimuthEndStopDeg();
        final List<RotatorCommand> commands = new ArrayList<RotatorCommand>(count);
        final double[] targetRelArr = new double[count];
        final double[] mechRel = new double[count];
        double maxUnwindEl = 0.0;

        for (int i = 0; i < count; i++) {
            final PassSample sample = samples.get(i);
            final double workAz = workingAzimuth(sample.getAzimuthDeg(), flipped);
            final double rel = PassPredictor.normalizeAzimuthDeg(workAz - stopDeg);
            targetRelArr[i] = rel;
            mechRel[i] = rel;
            if (i > 0 && Math.abs(mechRel[i] - mechRel[i - 1]) > 180.0) {
                maxUnwindEl = Math.max(maxUnwindEl, sample.getElevationDeg());
            }
            commands.add(mapStopRelativePoint(
                    sample.getAzimuthDeg(), sample.getElevationDeg(), rel, flipped, capabilities));
        }

        final RotatorPassBranch branch = resolveWholePassBranch(flipped, false);
        return summarizePlan(
                geometry, capabilities, branch, commands, targetRelArr, mechRel,
                maxUnwindEl, 0.0, 360.0, false, -1L, 0.0, 360.0, 0.0, 0.0);
    }

    private static void addOverTheTopCandidates(
            final List<CandidatePlan> candidates,
            final PassGeometry geometry,
            final RotatorCapabilities capabilities) {
        final List<PassSample> samples = geometry.getSamples();
        final double aosAz = samples.get(0).getAzimuthDeg();
        final double losAz = samples.get(samples.size() - 1).getAzimuthDeg();
        final double oppositeLos = PassPredictor.normalizeAzimuthDeg(losAz + 180.0);
        final double planeNormalToFlipped = PassPredictor.normalizeAzimuthDeg(
                aosAz + 0.5 * PassPredictor.shortestAzimuthDeltaDeg(aosAz, oppositeLos));
        final double planeFlippedToNormal = PassPredictor.normalizeAzimuthDeg(planeNormalToFlipped + 180.0);

        addSingleOverTheTopCandidate(
                candidates, geometry, capabilities,
                RotatorPassBranch.OVER_THE_TOP_NORMAL_TO_FLIPPED, planeNormalToFlipped);
        addSingleOverTheTopCandidate(
                candidates, geometry, capabilities,
                RotatorPassBranch.OVER_THE_TOP_FLIPPED_TO_NORMAL, planeFlippedToNormal);
    }

    private static void addSingleOverTheTopCandidate(
            final List<CandidatePlan> candidates,
            final PassGeometry geometry,
            final RotatorCapabilities capabilities,
            final RotatorPassBranch branch,
            final double planeCompassAzDeg) {
        final double stopDeg = capabilities.getAzimuthEndStopDeg();
        final double maxAz = capabilities.getEffectiveMaxAzimuthDeg();
        final double startRel = startMechanicalRelAz(capabilities);

        double planeRel = PassPredictor.normalizeAzimuthDeg(planeCompassAzDeg - stopDeg);
        if (capabilities.isExtendedOverlapSupported() && planeRel + 360.0 <= maxAz) {
            if (Math.abs((planeRel + 360.0) - startRel) < Math.abs(planeRel - startRel)) {
                planeRel += 360.0;
            }
        }
        final double planeWireAz = stopDeg == 0.0
                ? planeRel
                : PassPredictor.normalizeAzimuthDeg(planeRel + stopDeg);

        final List<PassSample> samples = geometry.getSamples();
        final int count = samples.size();
        final List<RotatorCommand> commands = new ArrayList<RotatorCommand>(count);
        final double[] mechRel = new double[count];
        double maxErr = 0.0;

        for (int i = 0; i < count; i++) {
            final PassSample sample = samples.get(i);
            final RotatorCommand cmd = mapOverTheTopPoint(
                    sample.getAzimuthDeg(), sample.getElevationDeg(),
                    planeCompassAzDeg, planeWireAz, capabilities);
            mechRel[i] = planeRel;
            commands.add(cmd);
            if (cmd.getPointingErrorDeg() > maxErr) {
                maxErr = cmd.getPointingErrorDeg();
            }
        }

        if (maxErr > capabilities.getMaxOverTheTopPointingErrorDeg() + TIE_EPSILON) {
            return;
        }

        candidates.add(summarizePlan(
                geometry, capabilities, branch, commands, mechRel, mechRel,
                0.0, planeRel, planeRel, false, -1L, 0.0, 0.0,
                planeCompassAzDeg, planeWireAz));
    }

    static RotatorCommand mapStopRelativePoint(
            final double compassAzDeg,
            final double skyElevationDeg,
            final double targetRelAzDeg,
            final boolean flipped,
            final RotatorCapabilities capabilities) {
        final double stopDeg = capabilities.getAzimuthEndStopDeg();
        final double maxAz = capabilities.getEffectiveMaxAzimuthDeg();
        final double overshoot = capabilities.getOvershootAbsorptionDeg();

        final double cmdRel;
        final boolean clamped;
        if (targetRelAzDeg >= 0.0 && targetRelAzDeg <= maxAz) {
            cmdRel = targetRelAzDeg;
            clamped = false;
        } else if (targetRelAzDeg < 0.0 && -targetRelAzDeg <= overshoot + TIE_EPSILON) {
            cmdRel = 0.0;
            clamped = true;
        } else if (targetRelAzDeg > maxAz && (targetRelAzDeg - maxAz) <= overshoot + TIE_EPSILON) {
            cmdRel = maxAz;
            clamped = true;
        } else {
            // Unclamped fallback if live heading drifts past absorption margin
            cmdRel = PassPredictor.normalizeAzimuthDeg(targetRelAzDeg);
            clamped = false;
        }

        final double cmdAz = stopDeg == 0.0
                ? cmdRel
                : PassPredictor.normalizeAzimuthDeg(cmdRel + stopDeg);

        final double rawEl = capabilities.isAzimuthOnly()
                ? 0.0
                : (flipped ? 180.0 - skyElevationDeg : skyElevationDeg);
        final double cmdEl = capabilities.isAzimuthOnly()
                ? 0.0
                : clamp(rawEl, capabilities.getMinElevationDeg(), capabilities.getMaxElevationDeg());

        final double pointingError = computePointingErrorDeg(
                cmdAz, cmdEl, compassAzDeg, skyElevationDeg, capabilities.isAzimuthOnly());

        return new RotatorCommand(cmdAz, cmdEl, compassAzDeg, flipped, clamped, pointingError);
    }

    static RotatorCommand mapOverTheTopPoint(
            final double compassAzDeg,
            final double skyElevationDeg,
            final double planeCompassAzDeg,
            final double planeWireAzDeg,
            final RotatorCapabilities capabilities) {
        final double elRad = Math.toRadians(skyElevationDeg);
        final double dAzRad = Math.toRadians(compassAzDeg - planeCompassAzDeg);
        final double sH = Math.cos(elRad) * Math.cos(dAzRad);
        final double sZ = Math.sin(elRad);

        double optElDeg = Math.toDegrees(Math.atan2(sZ, sH));
        if (optElDeg < 0.0 && sH < 0.0) {
            optElDeg += 360.0;
        }
        final double cmdEl = clamp(
                optElDeg, capabilities.getMinElevationDeg(), capabilities.getMaxElevationDeg());
        final boolean isFlipped = cmdEl > 90.0;

        final double pointingError = computePointingErrorDeg(
                planeCompassAzDeg, cmdEl, compassAzDeg, skyElevationDeg, false);

        return new RotatorCommand(
                planeWireAzDeg, cmdEl, compassAzDeg, isFlipped, false, pointingError);
    }

    private static CandidatePlan summarizePlan(
            final PassGeometry geometry,
            final RotatorCapabilities capabilities,
            final RotatorPassBranch branch,
            final List<RotatorCommand> commands,
            final double[] targetRelArr,
            final double[] mechRel,
            final double unwindMaxElevationDeg,
            final double preMinRel,
            final double preMaxRel,
            final boolean hasUnwindSplit,
            final long unwindTimeMillis,
            final double postMinRel,
            final double postMaxRel,
            final double overTheTopCompassAzDeg,
            final double overTheTopWireAzDeg) {
        final List<PassSample> samples = geometry.getSamples();
        final int count = commands.size();

        int unwindCount = 0;
        int absorbedPoints = 0;
        double totalClampErr = 0.0;
        double totalPointingErr = 0.0;
        double maxPointingErr = 0.0;
        double totalAzTravel = 0.0;
        double signalLossSec = 0.0;

        // Simulate rate-limited mechanical axis tracking so slew lag and mid-interval
        // catch-up recovery times are accurately accounted for across intervals.
        double simAz = mechRel[0];
        double simEl = commands.get(0).getCommandElevationDeg();
        boolean azWasLagging = false;
        boolean elWasLagging = false;

        for (int i = 0; i < count; i++) {
            final RotatorCommand cmd = commands.get(i);
            final double err = cmd.getPointingErrorDeg();
            totalPointingErr += err;
            if (err > maxPointingErr) {
                maxPointingErr = err;
            }
            if (cmd.isOvershootClamped()) {
                absorbedPoints++;
                totalClampErr += err;
            }

            if (i > 0) {
                final double azStep = Math.abs(mechRel[i] - mechRel[i - 1]);
                totalAzTravel += azStep;
                if (azStep > 180.0) {
                    unwindCount++;
                }

                final double dtSec = (samples.get(i).getTimeMillis() - samples.get(i - 1).getTimeMillis()) / 1000.0;
                if (dtSec > 0.0) {
                    final double prevTargetAz = mechRel[i - 1];
                    final double targetAz = mechRel[i];
                    final double azRate = capabilities.getAzimuthSlewRateDegPerSec();
                    final double azLoss = computeAxisIntervalLoss(
                            prevTargetAz, targetAz, simAz, azWasLagging, azRate, dtSec);
                    final double maxAzMove = azRate * dtSec;
                    final double azDelta = targetAz - simAz;
                    azWasLagging = Math.abs(azDelta) > maxAzMove + TIE_EPSILON;
                    simAz = azWasLagging ? simAz + Math.copySign(maxAzMove, azDelta) : targetAz;

                    final double elLoss;
                    if (capabilities.isAzimuthOnly()) {
                        elLoss = 0.0;
                        elWasLagging = false;
                        simEl = 0.0;
                    } else {
                        final double prevTargetEl = commands.get(i - 1).getCommandElevationDeg();
                        final double targetEl = cmd.getCommandElevationDeg();
                        final double elRate = capabilities.getElevationSlewRateDegPerSec();
                        elLoss = computeAxisIntervalLoss(
                                prevTargetEl, targetEl, simEl, elWasLagging, elRate, dtSec);
                        final double maxElMove = elRate * dtSec;
                        final double elDelta = targetEl - simEl;
                        elWasLagging = Math.abs(elDelta) > maxElMove + TIE_EPSILON;
                        simEl = elWasLagging ? simEl + Math.copySign(maxElMove, elDelta) : targetEl;
                    }

                    signalLossSec += Math.max(azLoss, elLoss);
                }
            }
        }

        final double startRel = startMechanicalRelAz(capabilities);
        final double initialAzSlew = Math.abs(mechRel[0] - startRel);
        final double initialElSlew = capabilities.isAzimuthOnly()
                ? 0.0
                : Math.abs(commands.get(0).getCommandElevationDeg() - capabilities.getStartElevationDeg());
        final double prePosLeadTimeSec = Math.max(
                initialAzSlew / capabilities.getAzimuthSlewRateDegPerSec(),
                initialElSlew / capabilities.getElevationSlewRateDegPerSec())
                + PRE_POSITION_SETTLING_SEC;

        final RotatorPassPlan plan = new RotatorPassPlan(
                geometry,
                capabilities,
                branch,
                commands,
                unwindCount,
                absorbedPoints,
                totalClampErr,
                maxPointingErr,
                totalAzTravel,
                signalLossSec,
                prePosLeadTimeSec,
                initialAzSlew,
                targetRelArr,
                preMinRel,
                preMaxRel,
                hasUnwindSplit,
                unwindTimeMillis,
                postMinRel,
                postMaxRel,
                overTheTopCompassAzDeg,
                overTheTopWireAzDeg);

        return new CandidatePlan(plan, unwindMaxElevationDeg, totalPointingErr);
    }

    private static double computeAxisIntervalLoss(
            final double prevTarget,
            final double target,
            final double simPos,
            final boolean wasLagging,
            final double slewRate,
            final double dtSec) {
        final double maxMove = slewRate * dtSec;
        final double delta = target - simPos;
        if (Math.abs(delta) > maxMove + TIE_EPSILON) {
            return dtSec;
        }
        if (!wasLagging) {
            return 0.0;
        }
        final double initialGap = prevTarget - simPos;
        if (Math.abs(initialGap) <= TIE_EPSILON) {
            return 0.0;
        }
        final double targetVel = (target - prevTarget) / dtSec;
        final double axisVel = Math.copySign(slewRate, initialGap);
        final double closingVel = axisVel - targetVel;
        if (Math.abs(closingVel) <= TIE_EPSILON) {
            return dtSec;
        }
        return clamp(initialGap / closingVel, 0.0, dtSec);
    }

    private static boolean isBetter(final CandidatePlan a, final CandidatePlan b) {
        final RotatorPassPlan pa = a.plan;
        final RotatorPassPlan pb = b.plan;

        // 1. Continuity: fewer unwinds wins
        if (pa.getUnwindCount() != pb.getUnwindCount()) {
            return pa.getUnwindCount() < pb.getUnwindCount();
        }
        // 2. Mechanical followability: lower slew signal loss wins
        if (Math.abs(pa.getEstimatedSignalLossSec() - pb.getEstimatedSignalLossSec()) > TIE_EPSILON) {
            return pa.getEstimatedSignalLossSec() < pb.getEstimatedSignalLossSec();
        }
        // 3. When discontinuous, prefer unwind at lower elevation
        if (pa.getUnwindCount() > 0
                && Math.abs(a.unwindMaxElevationDeg - b.unwindMaxElevationDeg) > TIE_EPSILON) {
            return a.unwindMaxElevationDeg < b.unwindMaxElevationDeg;
        }
        // 4. Do not flip or go over-the-top if a normal path is equally continuous & followable
        final int rankA = branchPreferenceRank(pa.getBranch());
        final int rankB = branchPreferenceRank(pb.getBranch());
        if (rankA != rankB) {
            return rankA < rankB;
        }
        // 5. Prefer path starting closest to current mechanical antenna position
        if (Math.abs(pa.getInitialSlewDistanceDeg() - pb.getInitialSlewDistanceDeg()) > TIE_EPSILON) {
            return pa.getInitialSlewDistanceDeg() < pb.getInitialSlewDistanceDeg();
        }
        // 6. Prefer less total clamp / pointing error
        if (Math.abs(a.totalPointingErrorDeg - b.totalPointingErrorDeg) > TIE_EPSILON) {
            return a.totalPointingErrorDeg < b.totalPointingErrorDeg;
        }
        // 7. Prefer less total azimuth travel
        return pa.getTotalAzimuthTravelDeg() < pb.getTotalAzimuthTravelDeg() - TIE_EPSILON;
    }

    private static int branchPreferenceRank(final RotatorPassBranch branch) {
        if (!branch.usesFlippedElevation()) {
            return 0;
        }
        if (branch.isWholePassFlipped()) {
            return 1;
        }
        return 2;
    }

    private static RotatorPassBranch resolveWholePassBranch(final boolean flipped, final boolean extended) {
        if (flipped) {
            return extended ? RotatorPassBranch.FLIPPED_EXTENDED : RotatorPassBranch.FLIPPED_PRIMARY;
        }
        return extended ? RotatorPassBranch.NORMAL_EXTENDED : RotatorPassBranch.NORMAL_PRIMARY;
    }

    private static double workingAzimuth(final double skyAzDeg, final boolean flipped) {
        return flipped
                ? PassPredictor.normalizeAzimuthDeg(skyAzDeg + 180.0)
                : PassPredictor.normalizeAzimuthDeg(skyAzDeg);
    }

    private static double clampStopRelative(
            final double targetRel,
            final RotatorCapabilities capabilities) {
        final double maxAz = capabilities.getEffectiveMaxAzimuthDeg();
        final double overshoot = capabilities.getOvershootAbsorptionDeg();
        if (targetRel >= 0.0 && targetRel <= maxAz) {
            return targetRel;
        }
        if (targetRel < 0.0 && -targetRel <= overshoot + TIE_EPSILON) {
            return 0.0;
        }
        if (targetRel > maxAz && (targetRel - maxAz) <= overshoot + TIE_EPSILON) {
            return maxAz;
        }
        return PassPredictor.normalizeAzimuthDeg(targetRel);
    }

    private static double startMechanicalRelAz(final RotatorCapabilities capabilities) {
        final double stopDeg = capabilities.getAzimuthEndStopDeg();
        final double maxAz = capabilities.getEffectiveMaxAzimuthDeg();
        if (stopDeg == 0.0) {
            return clamp(capabilities.getStartAzimuthDeg(), 0.0, maxAz);
        }
        return PassPredictor.normalizeAzimuthDeg(capabilities.getStartAzimuthDeg() - stopDeg);
    }

    private static double clamp(final double value, final double min, final double max) {
        return Math.max(min, Math.min(max, value));
    }

    static double computePointingErrorDeg(
            final double cmdAzDeg,
            final double cmdElDeg,
            final double skyAzDeg,
            final double skyElDeg,
            final boolean azimuthOnly) {
        if (azimuthOnly) {
            return Math.abs(PassPredictor.shortestAzimuthDeltaDeg(
                    PassPredictor.normalizeAzimuthDeg(cmdAzDeg),
                    PassPredictor.normalizeAzimuthDeg(skyAzDeg)));
        }

        final double beamAzDeg;
        final double beamElDeg;
        if (cmdElDeg > 90.0) {
            beamElDeg = 180.0 - cmdElDeg;
            beamAzDeg = PassPredictor.normalizeAzimuthDeg(cmdAzDeg + 180.0);
        } else {
            beamElDeg = cmdElDeg;
            beamAzDeg = PassPredictor.normalizeAzimuthDeg(cmdAzDeg);
        }

        final double bEl = Math.toRadians(beamElDeg);
        final double sEl = Math.toRadians(skyElDeg);
        final double dEl = bEl - sEl;
        final double dAz = Math.toRadians(PassPredictor.shortestAzimuthDeltaDeg(beamAzDeg, skyAzDeg));
        final double sinHalfEl = Math.sin(dEl * 0.5);
        final double sinHalfAz = Math.sin(dAz * 0.5);
        final double a = sinHalfEl * sinHalfEl
                + Math.cos(bEl) * Math.cos(sEl) * sinHalfAz * sinHalfAz;
        final double clampedA = Math.min(1.0, Math.max(0.0, a));
        return Math.toDegrees(2.0 * Math.atan2(Math.sqrt(clampedA), Math.sqrt(1.0 - clampedA)));
    }

    private static final class CandidatePlan {
        private final RotatorPassPlan plan;
        private final double unwindMaxElevationDeg;
        private final double totalPointingErrorDeg;

        private CandidatePlan(
                final RotatorPassPlan plan,
                final double unwindMaxElevationDeg,
                final double totalPointingErrorDeg) {
            this.plan = plan;
            this.unwindMaxElevationDeg = unwindMaxElevationDeg;
            this.totalPointingErrorDeg = totalPointingErrorDeg;
        }
    }
}
