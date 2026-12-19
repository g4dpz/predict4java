#include "predict4cpp/RotatorPassPlanner.hpp"

#include <algorithm>
#include <cmath>
#include <limits>
#include <optional>
#include <stdexcept>

namespace predict4cpp {

namespace {

constexpr double kPi = 3.14159265358979323846;
constexpr double kDegToRad = kPi / 180.0;
constexpr double kRadToDeg = 180.0 / kPi;
constexpr double kPrePositionSettlingSec = 5.0;
constexpr double kTieEpsilon = 1e-6;

double clampValue(double value, double minVal, double maxVal) {
    return std::max(minVal, std::min(maxVal, value));
}

double workingAzimuth(double skyAzDeg, bool flipped) {
    return flipped
        ? normalizeAzimuthDeg(skyAzDeg + 180.0)
        : normalizeAzimuthDeg(skyAzDeg);
}

RotatorPassBranch resolveWholePassBranch(bool flipped, bool extended) {
    if (flipped) {
        return extended ? RotatorPassBranch::FlippedExtended : RotatorPassBranch::FlippedPrimary;
    }
    return extended ? RotatorPassBranch::NormalExtended : RotatorPassBranch::NormalPrimary;
}

int branchPreferenceRank(RotatorPassBranch branch) {
    if (!usesFlippedElevation(branch)) {
        return 0;
    }
    if (isWholePassFlipped(branch)) {
        return 1;
    }
    return 2;
}

double clampStopRelative(double targetRel, const RotatorCapabilities& capabilities) {
    const double maxAz = capabilities.effectiveMaxAzimuthDeg();
    const double overshoot = capabilities.overshootAbsorptionDeg;
    if (targetRel >= 0.0 && targetRel <= maxAz) {
        return targetRel;
    }
    if (targetRel < 0.0 && -targetRel <= overshoot + kTieEpsilon) {
        return 0.0;
    }
    if (targetRel > maxAz && (targetRel - maxAz) <= overshoot + kTieEpsilon) {
        return maxAz;
    }
    return normalizeAzimuthDeg(targetRel);
}

double startMechanicalRelAz(const RotatorCapabilities& capabilities) {
    const double stopDeg = capabilities.azimuthEndStopDeg;
    const double maxAz = capabilities.effectiveMaxAzimuthDeg();
    if (stopDeg == 0.0) {
        return clampValue(capabilities.startAzimuthDeg, 0.0, maxAz);
    }
    return normalizeAzimuthDeg(capabilities.startAzimuthDeg - stopDeg);
}

double computePointingErrorDeg(double cmdAzDeg, double cmdElDeg,
                               double skyAzDeg, double skyElDeg,
                               bool azimuthOnly) {
    if (azimuthOnly) {
        return std::abs(shortestAzimuthDeltaDeg(
            normalizeAzimuthDeg(cmdAzDeg), normalizeAzimuthDeg(skyAzDeg)));
    }

    double beamAzDeg = 0.0;
    double beamElDeg = 0.0;
    if (cmdElDeg > 90.0) {
        beamElDeg = 180.0 - cmdElDeg;
        beamAzDeg = normalizeAzimuthDeg(cmdAzDeg + 180.0);
    } else {
        beamElDeg = cmdElDeg;
        beamAzDeg = normalizeAzimuthDeg(cmdAzDeg);
    }

    const double bEl = beamElDeg * kDegToRad;
    const double sEl = skyElDeg * kDegToRad;
    const double dEl = bEl - sEl;
    const double dAz = shortestAzimuthDeltaDeg(beamAzDeg, skyAzDeg) * kDegToRad;
    const double sinHalfEl = std::sin(dEl * 0.5);
    const double sinHalfAz = std::sin(dAz * 0.5);
    const double a = sinHalfEl * sinHalfEl
        + std::cos(bEl) * std::cos(sEl) * sinHalfAz * sinHalfAz;
    const double clampedA = clampValue(a, 0.0, 1.0);
    return 2.0 * std::atan2(std::sqrt(clampedA), std::sqrt(1.0 - clampedA)) * kRadToDeg;
}

double computeAxisIntervalLoss(double prevTarget, double target, double simPos,
                               bool wasLagging, double slewRate, double dtSec) {
    const double maxMove = slewRate * dtSec;
    const double delta = target - simPos;
    if (std::abs(delta) > maxMove + kTieEpsilon) {
        return dtSec;
    }
    if (!wasLagging) {
        return 0.0;
    }
    const double initialGap = prevTarget - simPos;
    if (std::abs(initialGap) <= kTieEpsilon) {
        return 0.0;
    }
    const double targetVel = (target - prevTarget) / dtSec;
    const double axisVel = std::copysign(slewRate, initialGap);
    const double closingVel = axisVel - targetVel;
    if (std::abs(closingVel) <= kTieEpsilon) {
        return dtSec;
    }
    return clampValue(initialGap / closingVel, 0.0, dtSec);
}

int64_t computeUnwindTimestamp(int64_t t0, int64_t t1,
                               double preAz0, double preAz1, double maxAz) {
    if (t1 <= t0) {
        return t1;
    }
    if (preAz1 < 0.0 && preAz0 >= 0.0) {
        const double frac = clampValue(preAz0 / (preAz0 - preAz1), 0.0, 1.0);
        return t0 + static_cast<int64_t>(std::llround(frac * static_cast<double>(t1 - t0)));
    }
    if (preAz1 > maxAz && preAz0 <= maxAz) {
        const double frac = clampValue((maxAz - preAz0) / (preAz1 - preAz0), 0.0, 1.0);
        return t0 + static_cast<int64_t>(std::llround(frac * static_cast<double>(t1 - t0)));
    }
    return t1;
}

std::optional<double> findBestShift(double minU, double maxU, double maxAz, double overshoot,
                                    double anchorU, double referenceRel) {
    const int minTurn = static_cast<int>(std::floor((-overshoot - minU) / 360.0)) - 1;
    const int maxTurn = static_cast<int>(std::ceil((maxAz + overshoot - maxU) / 360.0)) + 1;
    std::optional<double> bestShift;
    double bestDist = std::numeric_limits<double>::infinity();

    for (int turn = minTurn; turn <= maxTurn; ++turn) {
        const double shift = 360.0 * turn;
        if (minU + shift >= -overshoot - kTieEpsilon
                && maxU + shift <= maxAz + overshoot + kTieEpsilon) {
            const double dist = std::abs((anchorU + shift) - referenceRel);
            if (dist < bestDist) {
                bestDist = dist;
                bestShift = shift;
            }
        }
    }
    return bestShift;
}

double distanceToInterval(double value, double minVal, double maxVal) {
    if (value < minVal) {
        return minVal - value;
    }
    if (value > maxVal) {
        return value - maxVal;
    }
    return 0.0;
}

double closestTurnToAnchor(double relIn360, double anchorRel) {
    const long long turn = std::llround((anchorRel - relIn360) / 360.0);
    return relIn360 + 360.0 * static_cast<double>(turn);
}

double closestTurnToInterval(double relIn360, double minRel, double maxRel) {
    const double midpoint = 0.5 * (minRel + maxRel);
    double best = relIn360;
    double bestDist = distanceToInterval(best, minRel, maxRel);
    double bestMidDist = std::abs(best - midpoint);
    for (int turn = -1; turn <= 2; ++turn) {
        const double candidate = relIn360 + 360.0 * turn;
        const double dist = distanceToInterval(candidate, minRel, maxRel);
        const double midDist = std::abs(candidate - midpoint);
        if (dist < bestDist - 1e-9
                || (std::abs(dist - bestDist) <= 1e-9 && midDist < bestMidDist)) {
            bestDist = dist;
            bestMidDist = midDist;
            best = candidate;
        }
    }
    return best;
}

struct CandidatePlan {
    RotatorPassPlan plan;
    double unwindMaxElevationDeg{0.0};
    double totalPointingErrorDeg{0.0};
};

bool isBetterCandidate(const CandidatePlan& a, const CandidatePlan& b) {
    const RotatorPassPlan& pa = a.plan;
    const RotatorPassPlan& pb = b.plan;

    if (pa.getUnwindCount() != pb.getUnwindCount()) {
        return pa.getUnwindCount() < pb.getUnwindCount();
    }
    if (std::abs(pa.getEstimatedSignalLossSec() - pb.getEstimatedSignalLossSec()) > kTieEpsilon) {
        return pa.getEstimatedSignalLossSec() < pb.getEstimatedSignalLossSec();
    }
    if (pa.getUnwindCount() > 0
            && std::abs(a.unwindMaxElevationDeg - b.unwindMaxElevationDeg) > kTieEpsilon) {
        return a.unwindMaxElevationDeg < b.unwindMaxElevationDeg;
    }
    const int rankA = branchPreferenceRank(pa.getBranch());
    const int rankB = branchPreferenceRank(pb.getBranch());
    if (rankA != rankB) {
        return rankA < rankB;
    }
    if (std::abs(pa.getInitialSlewDistanceDeg() - pb.getInitialSlewDistanceDeg()) > kTieEpsilon) {
        return pa.getInitialSlewDistanceDeg() < pb.getInitialSlewDistanceDeg();
    }
    if (std::abs(a.totalPointingErrorDeg - b.totalPointingErrorDeg) > kTieEpsilon) {
        return a.totalPointingErrorDeg < b.totalPointingErrorDeg;
    }
    return pa.getTotalAzimuthTravelDeg() < pb.getTotalAzimuthTravelDeg() - kTieEpsilon;
}

} // namespace

RotatorCapabilities RotatorCapabilities::validated() const {
    if (!std::isfinite(maxAzimuthDeg) || maxAzimuthDeg < 360.0 || maxAzimuthDeg > 720.0) {
        throw std::invalid_argument("maxAzimuthDeg must be in [360, 720]");
    }
    if (!std::isfinite(azimuthEndStopDeg)) {
        throw std::invalid_argument("azimuthEndStopDeg must be finite");
    }
    if (!std::isfinite(minElevationDeg) || !std::isfinite(maxElevationDeg)
            || maxElevationDeg < minElevationDeg || maxElevationDeg > 180.0) {
        throw std::invalid_argument("Invalid elevation bounds");
    }
    if (!std::isfinite(keyholeThresholdDeg) || keyholeThresholdDeg < 0.0 || keyholeThresholdDeg > 90.0) {
        throw std::invalid_argument("keyholeThresholdDeg must be in [0, 90]");
    }
    if (!std::isfinite(maxOverTheTopPointingErrorDeg)
            || maxOverTheTopPointingErrorDeg < 0.0 || maxOverTheTopPointingErrorDeg > 45.0) {
        throw std::invalid_argument("maxOverTheTopPointingErrorDeg must be in [0, 45]");
    }
    if (!std::isfinite(azimuthSlewRateDegPerSec) || azimuthSlewRateDegPerSec <= 0.0) {
        throw std::invalid_argument("azimuthSlewRateDegPerSec must be positive");
    }
    if (!std::isfinite(elevationSlewRateDegPerSec) || elevationSlewRateDegPerSec <= 0.0) {
        throw std::invalid_argument("elevationSlewRateDegPerSec must be positive");
    }
    if (!std::isfinite(overshootAbsorptionDeg) || overshootAbsorptionDeg < 0.0) {
        throw std::invalid_argument("overshootAbsorptionDeg must be non-negative");
    }
    if (!std::isfinite(startAzimuthDeg) || !std::isfinite(startElevationDeg)) {
        throw std::invalid_argument("Start azimuth and elevation must be finite");
    }

    RotatorCapabilities copy = *this;
    copy.azimuthEndStopDeg = normalizeAzimuthDeg(azimuthEndStopDeg);
    return copy;
}

RotatorCommand RotatorPassPlan::mapLive(double skyAzimuthDeg, double skyElevationDeg) const {
    return mapLiveInternal(false, 0, skyAzimuthDeg, skyElevationDeg);
}

RotatorCommand RotatorPassPlan::mapLive(int64_t timeMillis,
                                        double skyAzimuthDeg,
                                        double skyElevationDeg) const {
    return mapLiveInternal(true, timeMillis, skyAzimuthDeg, skyElevationDeg);
}

RotatorCommand RotatorPassPlan::mapLiveInternal(bool hasTime, int64_t timeMillis,
                                                double skyAzimuthDeg,
                                                double skyElevationDeg) const {
    if (!std::isfinite(skyAzimuthDeg) || !std::isfinite(skyElevationDeg)) {
        throw std::invalid_argument("Sky azimuth and elevation must be finite");
    }
    const double compassAz = normalizeAzimuthDeg(skyAzimuthDeg);

    if (isOverTheTop(branch_)) {
        return RotatorPassPlanner::mapOverTheTopPoint(
            compassAz, skyElevationDeg,
            overTheTopPlaneCompassAzDeg_, overTheTopPlaneWireAzDeg_, capabilities_);
    }

    const bool flipped = isWholePassFlipped(branch_);
    const double workingAz = workingAzimuth(compassAz, flipped);
    const double stopDeg = capabilities_.azimuthEndStopDeg;
    const double rel = normalizeAzimuthDeg(workingAz - stopDeg);

    double targetRel = rel;
    if (hasTime) {
        const double expectedRel = expectedTargetRelAt(timeMillis);
        targetRel = closestTurnToAnchor(rel, expectedRel);
    } else if (hasUnwindSplit_) {
        const double preCand = closestTurnToInterval(rel, preUnwindMinRelDeg_, preUnwindMaxRelDeg_);
        const double postCand = closestTurnToInterval(rel, postUnwindMinRelDeg_, postUnwindMaxRelDeg_);
        const double preDist = distanceToInterval(preCand, preUnwindMinRelDeg_, preUnwindMaxRelDeg_);
        const double postDist = distanceToInterval(postCand, postUnwindMinRelDeg_, postUnwindMaxRelDeg_);
        targetRel = preDist <= postDist ? preCand : postCand;
    } else {
        targetRel = closestTurnToInterval(rel, preUnwindMinRelDeg_, preUnwindMaxRelDeg_);
    }

    return RotatorPassPlanner::mapStopRelativePoint(
        compassAz, skyElevationDeg, targetRel, flipped, capabilities_);
}

double RotatorPassPlan::expectedTargetRelAt(int64_t timeMillis) const {
    const std::size_t count = plannedTargetRelDeg_.size();
    if (count == 1) {
        return plannedTargetRelDeg_[0];
    }
    const std::vector<PassSample>& samples = passGeometry_.getSamples();
    if (timeMillis <= samples.front().timeMillis) {
        return plannedTargetRelDeg_.front();
    }
    if (timeMillis >= samples.back().timeMillis) {
        return plannedTargetRelDeg_.back();
    }

    std::size_t lo = 0;
    std::size_t hi = count - 1;
    while (hi - lo > 1) {
        const std::size_t mid = lo + (hi - lo) / 2;
        if (samples[mid].timeMillis <= timeMillis) {
            lo = mid;
        } else {
            hi = mid;
        }
    }

    const int64_t tLo = samples[lo].timeMillis;
    const int64_t tHi = samples[hi].timeMillis;
    const double relLo = plannedTargetRelDeg_[lo];
    const double relHi = plannedTargetRelDeg_[hi];

    if (std::abs(relHi - relLo) > 180.0) {
        if (hasUnwindSplit_) {
            return timeMillis < unwindTimeMillis_ ? relLo : relHi;
        }
        return (timeMillis - tLo) <= (tHi - timeMillis) ? relLo : relHi;
    }
    if (tHi <= tLo) {
        return relLo;
    }
    const double frac = static_cast<double>(timeMillis - tLo) / static_cast<double>(tHi - tLo);
    return relLo + frac * (relHi - relLo);
}

RotatorCommand RotatorPassPlanner::mapStopRelativePoint(double compassAzDeg,
                                                        double skyElevationDeg,
                                                        double targetRelAzDeg,
                                                        bool flipped,
                                                        const RotatorCapabilities& capabilities) {
    const double stopDeg = capabilities.azimuthEndStopDeg;
    const double maxAz = capabilities.effectiveMaxAzimuthDeg();
    const double overshoot = capabilities.overshootAbsorptionDeg;

    double cmdRel = 0.0;
    bool clamped = false;
    if (targetRelAzDeg >= 0.0 && targetRelAzDeg <= maxAz) {
        cmdRel = targetRelAzDeg;
        clamped = false;
    } else if (targetRelAzDeg < 0.0 && -targetRelAzDeg <= overshoot + kTieEpsilon) {
        cmdRel = 0.0;
        clamped = true;
    } else if (targetRelAzDeg > maxAz && (targetRelAzDeg - maxAz) <= overshoot + kTieEpsilon) {
        cmdRel = maxAz;
        clamped = true;
    } else {
        cmdRel = normalizeAzimuthDeg(targetRelAzDeg);
        clamped = false;
    }

    const double cmdAz = stopDeg == 0.0 ? cmdRel : normalizeAzimuthDeg(cmdRel + stopDeg);
    const double rawEl = capabilities.azimuthOnly
        ? 0.0
        : (flipped ? 180.0 - skyElevationDeg : skyElevationDeg);
    const double cmdEl = capabilities.azimuthOnly
        ? 0.0
        : clampValue(rawEl, capabilities.minElevationDeg, capabilities.maxElevationDeg);

    const double err = computePointingErrorDeg(
        cmdAz, cmdEl, compassAzDeg, skyElevationDeg, capabilities.azimuthOnly);

    return RotatorCommand{cmdAz, cmdEl, compassAzDeg, flipped, clamped, err};
}

RotatorCommand RotatorPassPlanner::mapOverTheTopPoint(double compassAzDeg,
                                                      double skyElevationDeg,
                                                      double planeCompassAzDeg,
                                                      double planeWireAzDeg,
                                                      const RotatorCapabilities& capabilities) {
    const double elRad = skyElevationDeg * kDegToRad;
    const double dAzRad = (compassAzDeg - planeCompassAzDeg) * kDegToRad;
    const double sH = std::cos(elRad) * std::cos(dAzRad);
    const double sZ = std::sin(elRad);

    double optElDeg = std::atan2(sZ, sH) * kRadToDeg;
    if (optElDeg < 0.0 && sH < 0.0) {
        optElDeg += 360.0;
    }
    const double cmdEl = clampValue(
        optElDeg, capabilities.minElevationDeg, capabilities.maxElevationDeg);
    const bool isFlipped = cmdEl > 90.0;
    const double err = computePointingErrorDeg(
        planeCompassAzDeg, cmdEl, compassAzDeg, skyElevationDeg, false);

    return RotatorCommand{planeWireAzDeg, cmdEl, compassAzDeg, isFlipped, false, err};
}

RotatorPassPlan RotatorPassPlanner::plan(const PassGeometry& geometry,
                                         const RotatorCapabilities& rawCapabilities) {
    const RotatorCapabilities capabilities = rawCapabilities.validated();
    const std::vector<PassSample>& samples = geometry.getSamples();
    const std::size_t count = samples.size();

    auto summarize = [&](RotatorPassBranch branch,
                         std::vector<RotatorCommand> commands,
                         std::vector<double> targetRelArr,
                         const std::vector<double>& mechRel,
                         double unwindMaxElevationDeg,
                         double preMinRel,
                         double preMaxRel,
                         bool hasUnwindSplit,
                         int64_t unwindTimeMillis,
                         double postMinRel,
                         double postMaxRel,
                         double overTheTopCompassAzDeg,
                         double overTheTopWireAzDeg) -> CandidatePlan {
        int unwindCount = 0;
        int absorbedPoints = 0;
        double totalClampErr = 0.0;
        double totalPointingErr = 0.0;
        double maxPointingErr = 0.0;
        double totalAzTravel = 0.0;
        double signalLossSec = 0.0;

        double simAz = mechRel[0];
        double simEl = commands[0].commandElevationDeg;
        bool azWasLagging = false;
        bool elWasLagging = false;

        for (std::size_t i = 0; i < count; ++i) {
            const RotatorCommand& cmd = commands[i];
            totalPointingErr += cmd.pointingErrorDeg;
            if (cmd.pointingErrorDeg > maxPointingErr) {
                maxPointingErr = cmd.pointingErrorDeg;
            }
            if (cmd.overshootClamped) {
                ++absorbedPoints;
                totalClampErr += cmd.pointingErrorDeg;
            }

            if (i > 0) {
                const double azStep = std::abs(mechRel[i] - mechRel[i - 1]);
                totalAzTravel += azStep;
                if (azStep > 180.0) {
                    ++unwindCount;
                }

                const double dtSec = static_cast<double>(
                    samples[i].timeMillis - samples[i - 1].timeMillis) / 1000.0;
                if (dtSec > 0.0) {
                    const double azRate = capabilities.azimuthSlewRateDegPerSec;
                    const double azLoss = computeAxisIntervalLoss(
                        mechRel[i - 1], mechRel[i], simAz, azWasLagging, azRate, dtSec);
                    const double maxAzMove = azRate * dtSec;
                    const double azDelta = mechRel[i] - simAz;
                    azWasLagging = std::abs(azDelta) > maxAzMove + kTieEpsilon;
                    simAz = azWasLagging ? simAz + std::copysign(maxAzMove, azDelta) : mechRel[i];

                    double elLoss = 0.0;
                    if (capabilities.azimuthOnly) {
                        elWasLagging = false;
                        simEl = 0.0;
                    } else {
                        const double elRate = capabilities.elevationSlewRateDegPerSec;
                        elLoss = computeAxisIntervalLoss(
                            commands[i - 1].commandElevationDeg, cmd.commandElevationDeg,
                            simEl, elWasLagging, elRate, dtSec);
                        const double maxElMove = elRate * dtSec;
                        const double elDelta = cmd.commandElevationDeg - simEl;
                        elWasLagging = std::abs(elDelta) > maxElMove + kTieEpsilon;
                        simEl = elWasLagging
                            ? simEl + std::copysign(maxElMove, elDelta)
                            : cmd.commandElevationDeg;
                    }

                    signalLossSec += std::max(azLoss, elLoss);
                }
            }
        }

        const double startRel = startMechanicalRelAz(capabilities);
        const double initialAzSlew = std::abs(mechRel[0] - startRel);
        const double initialElSlew = capabilities.azimuthOnly
            ? 0.0
            : std::abs(commands[0].commandElevationDeg - capabilities.startElevationDeg);
        const double prePosLeadTimeSec = std::max(
            initialAzSlew / capabilities.azimuthSlewRateDegPerSec,
            initialElSlew / capabilities.elevationSlewRateDegPerSec)
            + kPrePositionSettlingSec;

        RotatorPassPlan p;
        p.passGeometry_ = geometry;
        p.capabilities_ = capabilities;
        p.branch_ = branch;
        p.plannedCommands_ = std::move(commands);
        p.unwindCount_ = unwindCount;
        p.absorbedOvershootPoints_ = absorbedPoints;
        p.totalClampErrorDeg_ = totalClampErr;
        p.maxPointingErrorDeg_ = maxPointingErr;
        p.totalAzimuthTravelDeg_ = totalAzTravel;
        p.estimatedSignalLossSec_ = signalLossSec;
        p.prePositionLeadTimeSec_ = prePosLeadTimeSec;
        p.initialSlewDistanceDeg_ = initialAzSlew;
        p.plannedTargetRelDeg_ = std::move(targetRelArr);
        p.preUnwindMinRelDeg_ = preMinRel;
        p.preUnwindMaxRelDeg_ = preMaxRel;
        p.hasUnwindSplit_ = hasUnwindSplit;
        p.unwindTimeMillis_ = unwindTimeMillis;
        p.postUnwindMinRelDeg_ = postMinRel;
        p.postUnwindMaxRelDeg_ = postMaxRel;
        p.overTheTopPlaneCompassAzDeg_ = overTheTopCompassAzDeg;
        p.overTheTopPlaneWireAzDeg_ = overTheTopWireAzDeg;

        return CandidatePlan{std::move(p), unwindMaxElevationDeg, totalPointingErr};
    };

    std::vector<CandidatePlan> candidates;
    candidates.reserve(8);

    auto addWholePass = [&](bool flipped) {
        const double stopDeg = capabilities.azimuthEndStopDeg;
        const double maxAz = capabilities.effectiveMaxAzimuthDeg();
        const double overshoot = capabilities.overshootAbsorptionDeg;

        std::vector<double> unwrappedRel(count);
        unwrappedRel[0] = normalizeAzimuthDeg(workingAzimuth(samples[0].azimuthDeg, flipped) - stopDeg);
        double minU = unwrappedRel[0];
        double maxU = unwrappedRel[0];

        for (std::size_t i = 1; i < count; ++i) {
            const double prevAz = workingAzimuth(samples[i - 1].azimuthDeg, flipped);
            const double currAz = workingAzimuth(samples[i].azimuthDeg, flipped);
            unwrappedRel[i] = unwrappedRel[i - 1] + shortestAzimuthDeltaDeg(prevAz, currAz);
            minU = std::min(minU, unwrappedRel[i]);
            maxU = std::max(maxU, unwrappedRel[i]);
        }

        const int minTurn = static_cast<int>(std::floor((-overshoot - minU) / 360.0)) - 1;
        const int maxTurn = static_cast<int>(std::ceil((maxAz + overshoot - maxU) / 360.0)) + 1;
        bool foundContinuous = false;

        for (int turn = minTurn; turn <= maxTurn; ++turn) {
            const double shift = 360.0 * turn;
            const double shiftedMin = minU + shift;
            const double shiftedMax = maxU + shift;
            if (shiftedMin >= -overshoot - kTieEpsilon && shiftedMax <= maxAz + overshoot + kTieEpsilon) {
                foundContinuous = true;
                const bool usesExtended = shiftedMax > 360.0 + kTieEpsilon
                    && capabilities.isExtendedOverlapSupported();
                const RotatorPassBranch branch = resolveWholePassBranch(flipped, usesExtended);

                std::vector<RotatorCommand> cmds;
                cmds.reserve(count);
                std::vector<double> targetRelArr(count);
                std::vector<double> mechRel(count);
                for (std::size_t i = 0; i < count; ++i) {
                    const double targetRel = unwrappedRel[i] + shift;
                    targetRelArr[i] = targetRel;
                    mechRel[i] = clampStopRelative(targetRel, capabilities);
                    cmds.push_back(mapStopRelativePoint(
                        samples[i].azimuthDeg, samples[i].elevationDeg,
                        targetRel, flipped, capabilities));
                }
                candidates.push_back(summarize(
                    branch, std::move(cmds), std::move(targetRelArr), mechRel,
                    0.0, shiftedMin, shiftedMax, false, -1, 0.0, 0.0, 0.0, 0.0));
            }
        }

        if (foundContinuous) {
            return;
        }

        // Try single lowest-elevation unwind split
        if (count >= 2) {
            std::vector<double> preMin(count), preMax(count), postMin(count), postMax(count);
            preMin[0] = preMax[0] = unwrappedRel[0];
            for (std::size_t i = 1; i < count; ++i) {
                preMin[i] = std::min(preMin[i - 1], unwrappedRel[i]);
                preMax[i] = std::max(preMax[i - 1], unwrappedRel[i]);
            }
            postMin[count - 1] = postMax[count - 1] = unwrappedRel[count - 1];
            for (std::size_t i = count - 1; i-- > 0;) {
                postMin[i] = std::min(postMin[i + 1], unwrappedRel[i]);
                postMax[i] = std::max(postMax[i + 1], unwrappedRel[i]);
            }

            std::size_t bestSplit = 0;
            bool foundSplit = false;
            double bestSplitEl = std::numeric_limits<double>::infinity();
            double bestPreShift = 0.0;
            double bestPostShift = 0.0;
            const double startRel = startMechanicalRelAz(capabilities);

            for (std::size_t split = 1; split < count; ++split) {
                const auto preShift = findBestShift(
                    preMin[split - 1], preMax[split - 1], maxAz, overshoot,
                    unwrappedRel[0], startRel);
                if (!preShift) {
                    continue;
                }
                const auto postShift = findBestShift(
                    postMin[split], postMax[split], maxAz, overshoot,
                    unwrappedRel[split], unwrappedRel[split - 1] + *preShift);
                if (!postShift) {
                    continue;
                }
                const double splitEl = std::max(
                    samples[split - 1].elevationDeg, samples[split].elevationDeg);
                if (splitEl < bestSplitEl - kTieEpsilon) {
                    bestSplitEl = splitEl;
                    bestSplit = split;
                    bestPreShift = *preShift;
                    bestPostShift = *postShift;
                    foundSplit = true;
                }
            }

            if (foundSplit) {
                std::vector<RotatorCommand> cmds;
                cmds.reserve(count);
                std::vector<double> targetRelArr(count);
                std::vector<double> mechRel(count);
                bool usesExtended = false;
                for (std::size_t i = 0; i < count; ++i) {
                    const double shift = i < bestSplit ? bestPreShift : bestPostShift;
                    const double targetRel = unwrappedRel[i] + shift;
                    targetRelArr[i] = targetRel;
                    mechRel[i] = clampStopRelative(targetRel, capabilities);
                    if (mechRel[i] > 360.0 + kTieEpsilon) {
                        usesExtended = true;
                    }
                    cmds.push_back(mapStopRelativePoint(
                        samples[i].azimuthDeg, samples[i].elevationDeg,
                        targetRel, flipped, capabilities));
                }
                const int64_t unwindTimeMs = computeUnwindTimestamp(
                    samples[bestSplit - 1].timeMillis,
                    samples[bestSplit].timeMillis,
                    unwrappedRel[bestSplit - 1] + bestPreShift,
                    unwrappedRel[bestSplit] + bestPreShift,
                    maxAz);
                candidates.push_back(summarize(
                    resolveWholePassBranch(flipped, usesExtended),
                    std::move(cmds), std::move(targetRelArr), mechRel,
                    bestSplitEl,
                    preMin[bestSplit - 1] + bestPreShift,
                    preMax[bestSplit - 1] + bestPreShift,
                    true, unwindTimeMs,
                    postMin[bestSplit] + bestPostShift,
                    postMax[bestSplit] + bestPostShift,
                    0.0, 0.0));
                return;
            }
        }

        // Multi-turn fallback
        std::vector<RotatorCommand> cmds;
        cmds.reserve(count);
        std::vector<double> targetRelArr(count);
        std::vector<double> mechRel(count);
        double maxUnwindEl = 0.0;
        for (std::size_t i = 0; i < count; ++i) {
            const double rel = normalizeAzimuthDeg(workingAzimuth(samples[i].azimuthDeg, flipped) - stopDeg);
            targetRelArr[i] = rel;
            mechRel[i] = rel;
            if (i > 0 && std::abs(mechRel[i] - mechRel[i - 1]) > 180.0) {
                maxUnwindEl = std::max(maxUnwindEl, samples[i].elevationDeg);
            }
            cmds.push_back(mapStopRelativePoint(
                samples[i].azimuthDeg, samples[i].elevationDeg, rel, flipped, capabilities));
        }
        candidates.push_back(summarize(
            resolveWholePassBranch(flipped, false),
            std::move(cmds), std::move(targetRelArr), mechRel,
            maxUnwindEl, 0.0, 360.0, false, -1, 0.0, 360.0, 0.0, 0.0));
    };

    addWholePass(false);
    if (capabilities.isFlipCapable()) {
        addWholePass(true);
    }

    if (capabilities.isOverTheTopCapable()
            && geometry.getMaxElevationDeg() >= capabilities.keyholeThresholdDeg) {
        const double aosAz = samples.front().azimuthDeg;
        const double losAz = samples.back().azimuthDeg;
        const double oppositeLos = normalizeAzimuthDeg(losAz + 180.0);
        const double planeNormalToFlipped = normalizeAzimuthDeg(
            aosAz + 0.5 * shortestAzimuthDeltaDeg(aosAz, oppositeLos));
        const double planeFlippedToNormal = normalizeAzimuthDeg(planeNormalToFlipped + 180.0);

        auto addOtt = [&](RotatorPassBranch branch, double planeCompassAzDeg) {
            const double stopDeg = capabilities.azimuthEndStopDeg;
            const double maxAz = capabilities.effectiveMaxAzimuthDeg();
            const double startRel = startMechanicalRelAz(capabilities);

            double planeRel = normalizeAzimuthDeg(planeCompassAzDeg - stopDeg);
            if (capabilities.isExtendedOverlapSupported() && planeRel + 360.0 <= maxAz) {
                if (std::abs((planeRel + 360.0) - startRel) < std::abs(planeRel - startRel)) {
                    planeRel += 360.0;
                }
            }
            const double planeWireAz = stopDeg == 0.0
                ? planeRel
                : normalizeAzimuthDeg(planeRel + stopDeg);

            std::vector<RotatorCommand> cmds;
            cmds.reserve(count);
            std::vector<double> mechRel(count, planeRel);
            double maxErr = 0.0;
            for (std::size_t i = 0; i < count; ++i) {
                const RotatorCommand cmd = mapOverTheTopPoint(
                    samples[i].azimuthDeg, samples[i].elevationDeg,
                    planeCompassAzDeg, planeWireAz, capabilities);
                maxErr = std::max(maxErr, cmd.pointingErrorDeg);
                cmds.push_back(cmd);
            }
            if (maxErr > capabilities.maxOverTheTopPointingErrorDeg + kTieEpsilon) {
                return;
            }
            std::vector<double> targetRelArr = mechRel;
            candidates.push_back(summarize(
                branch, std::move(cmds), std::move(targetRelArr), mechRel,
                0.0, planeRel, planeRel, false, -1, 0.0, 0.0,
                planeCompassAzDeg, planeWireAz));
        };

        addOtt(RotatorPassBranch::OverTheTopNormalToFlipped, planeNormalToFlipped);
        addOtt(RotatorPassBranch::OverTheTopFlippedToNormal, planeFlippedToNormal);
    }

    std::size_t bestIdx = 0;
    for (std::size_t i = 1; i < candidates.size(); ++i) {
        if (isBetterCandidate(candidates[i], candidates[bestIdx])) {
            bestIdx = i;
        }
    }
    return candidates[bestIdx].plan;
}

} // namespace predict4cpp
