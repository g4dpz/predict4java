#pragma once

#include "predict4cpp/PassGeometry.hpp"

#include <cstdint>
#include <vector>

namespace predict4cpp {

/** Physical capabilities and planning constraints of an azimuth/elevation rotator. */
struct RotatorCapabilities {
    double maxAzimuthDeg{360.0};
    double azimuthEndStopDeg{0.0};
    double minElevationDeg{0.0};
    double maxElevationDeg{90.0};
    bool azimuthOnly{false};
    bool allowFlip{false};
    bool allowOverTheTop{false};
    double keyholeThresholdDeg{80.0};
    double maxOverTheTopPointingErrorDeg{10.0};
    double azimuthSlewRateDegPerSec{3.0};
    double elevationSlewRateDegPerSec{3.0};
    double overshootAbsorptionDeg{1.0};
    double startAzimuthDeg{0.0};
    double startElevationDeg{0.0};

    /** Returns a validated copy with azimuthEndStopDeg normalised to [0, 360). */
    RotatorCapabilities validated() const;

    double effectiveMaxAzimuthDeg() const {
        return azimuthEndStopDeg == 0.0 ? maxAzimuthDeg : 360.0;
    }

    bool isExtendedOverlapSupported() const {
        return effectiveMaxAzimuthDeg() > 360.0;
    }

    bool isFlipCapable() const {
        return !azimuthOnly && maxElevationDeg >= 180.0 && allowFlip;
    }

    bool isOverTheTopCapable() const {
        return isFlipCapable() && allowOverTheTop;
    }
};

/** Mechanical tracking branch selected for a satellite pass. */
enum class RotatorPassBranch {
    NormalPrimary,
    NormalExtended,
    FlippedPrimary,
    FlippedExtended,
    OverTheTopNormalToFlipped,
    OverTheTopFlippedToNormal
};

inline bool isExtended(RotatorPassBranch branch) {
    return branch == RotatorPassBranch::NormalExtended
        || branch == RotatorPassBranch::FlippedExtended;
}

inline bool isWholePassFlipped(RotatorPassBranch branch) {
    return branch == RotatorPassBranch::FlippedPrimary
        || branch == RotatorPassBranch::FlippedExtended;
}

inline bool isOverTheTop(RotatorPassBranch branch) {
    return branch == RotatorPassBranch::OverTheTopNormalToFlipped
        || branch == RotatorPassBranch::OverTheTopFlippedToNormal;
}

inline bool startsFlipped(RotatorPassBranch branch) {
    return isWholePassFlipped(branch)
        || branch == RotatorPassBranch::OverTheTopFlippedToNormal;
}

inline bool usesFlippedElevation(RotatorPassBranch branch) {
    return isWholePassFlipped(branch) || isOverTheTop(branch);
}

/** Mapped rotator command for a single look-angle instant. */
struct RotatorCommand {
    double commandAzimuthDeg{0.0};
    double commandElevationDeg{0.0};
    double compassAzimuthDeg{0.0};
    bool flipped{false};
    bool overshootClamped{false};
    double pointingErrorDeg{0.0};
};

/**
 * Immutable whole-pass rotator plan produced by RotatorPassPlanner.
 *
 * Provides planned command diagnostics over the pass profile and live look-angle mapping
 * (mapLive) so tracking follows live ephemeris on the locked branch.
 */
class RotatorPassPlan {
public:
    const PassGeometry& getPassGeometry() const { return passGeometry_; }
    const RotatorCapabilities& getCapabilities() const { return capabilities_; }
    RotatorPassBranch getBranch() const { return branch_; }
    const std::vector<RotatorCommand>& getPlannedCommands() const { return plannedCommands_; }
    int getUnwindCount() const { return unwindCount_; }
    int getAbsorbedOvershootPoints() const { return absorbedOvershootPoints_; }
    double getTotalClampErrorDeg() const { return totalClampErrorDeg_; }
    double getMaxPointingErrorDeg() const { return maxPointingErrorDeg_; }
    double getTotalAzimuthTravelDeg() const { return totalAzimuthTravelDeg_; }
    double getEstimatedSignalLossSec() const { return estimatedSignalLossSec_; }
    double getPrePositionLeadTimeSec() const { return prePositionLeadTimeSec_; }
    double getInitialSlewDistanceDeg() const { return initialSlewDistanceDeg_; }
    bool hasUnwindSplit() const { return hasUnwindSplit_; }
    int64_t getUnwindTimeMillis() const { return unwindTimeMillis_; }

    RotatorCommand mapLive(double skyAzimuthDeg, double skyElevationDeg) const;
    RotatorCommand mapLive(int64_t timeMillis, double skyAzimuthDeg, double skyElevationDeg) const;

private:
    friend class RotatorPassPlanner;

    RotatorCommand mapLiveInternal(bool hasTime, int64_t timeMillis,
                                   double skyAzimuthDeg, double skyElevationDeg) const;
    double expectedTargetRelAt(int64_t timeMillis) const;

    PassGeometry passGeometry_;
    RotatorCapabilities capabilities_;
    RotatorPassBranch branch_{RotatorPassBranch::NormalPrimary};
    std::vector<RotatorCommand> plannedCommands_;
    int unwindCount_{0};
    int absorbedOvershootPoints_{0};
    double totalClampErrorDeg_{0.0};
    double maxPointingErrorDeg_{0.0};
    double totalAzimuthTravelDeg_{0.0};
    double estimatedSignalLossSec_{0.0};
    double prePositionLeadTimeSec_{0.0};
    double initialSlewDistanceDeg_{0.0};

    std::vector<double> plannedTargetRelDeg_;
    double preUnwindMinRelDeg_{0.0};
    double preUnwindMaxRelDeg_{0.0};
    bool hasUnwindSplit_{false};
    int64_t unwindTimeMillis_{-1};
    double postUnwindMinRelDeg_{0.0};
    double postUnwindMaxRelDeg_{0.0};

    double overTheTopPlaneCompassAzDeg_{0.0};
    double overTheTopPlaneWireAzDeg_{0.0};
};

/** Pure, stateless, deterministic whole-pass rotator path planner. */
class RotatorPassPlanner {
public:
    static RotatorPassPlan plan(const PassGeometry& geometry,
                                const RotatorCapabilities& capabilities);

private:
    friend class RotatorPassPlan;

    static RotatorCommand mapStopRelativePoint(double compassAzDeg,
                                               double skyElevationDeg,
                                               double targetRelAzDeg,
                                               bool flipped,
                                               const RotatorCapabilities& capabilities);

    static RotatorCommand mapOverTheTopPoint(double compassAzDeg,
                                             double skyElevationDeg,
                                             double planeCompassAzDeg,
                                             double planeWireAzDeg,
                                             const RotatorCapabilities& capabilities);
};

} // namespace predict4cpp
