#pragma once

#include <cstdint>
#include <vector>

namespace predict4cpp {

/** Normalises an angle in degrees to [0, 360). */
double normalizeAzimuthDeg(double deg);

/** Returns the signed shortest angular delta from fromDeg to toDeg in (-180, 180]. */
double shortestAzimuthDeltaDeg(double fromDeg, double toDeg);

/** Returns true when moving along the shortest arc from fromDeg to toDeg crosses stopDeg. */
bool crossesAzimuthDeg(double fromDeg, double toDeg, double stopDeg);

/** Immutable timestamped topocentric look-angle sample for a satellite pass. */
struct PassSample {
    int64_t timeMillis{0};
    double azimuthDeg{0.0};
    double elevationDeg{0.0};

    PassSample() = default;
    PassSample(int64_t timeMs, double azDeg, double elDeg);

    bool operator==(const PassSample& other) const;
    bool operator!=(const PassSample& other) const { return !(*this == other); }
};

/**
 * Pure orbital-geometry analysis of a satellite pass profile.
 *
 * Captures the unwrapped azimuth sweep, north/south and arbitrary-bearing crossings,
 * peak elevation / TCA, and peak azimuth and elevation angular rates without any
 * hardware or rotator-driver coupling.
 */
class PassGeometry {
public:
    static PassGeometry fromSamples(const std::vector<PassSample>& inputSamples);

    const std::vector<PassSample>& getSamples() const { return samples_; }
    std::size_t getSampleCount() const { return samples_.size(); }
    const PassSample& getStartSample() const { return samples_.front(); }
    const PassSample& getEndSample() const { return samples_.back(); }

    double getUnwrappedAzimuthDeg(std::size_t index) const;
    double getMinUnwrappedAzimuthDeg() const { return minUnwrappedAzimuthDeg_; }
    double getMaxUnwrappedAzimuthDeg() const { return maxUnwrappedAzimuthDeg_; }
    double getAzimuthSpanDeg() const { return maxUnwrappedAzimuthDeg_ - minUnwrappedAzimuthDeg_; }

    bool crossesNorth() const { return crossesNorth_; }
    bool crossesSouth() const { return crossesSouth_; }
    bool crossesAzimuth(double stopDeg) const;

    double getMaxElevationDeg() const { return maxElevationDeg_; }
    int64_t getTcaMillis() const { return tcaMillis_; }
    double getMaxAzimuthRateDegPerSec() const { return maxAzimuthRateDegPerSec_; }
    int64_t getMaxAzimuthRateTimeMillis() const { return maxAzimuthRateTimeMillis_; }
    double getMaxElevationRateDegPerSec() const { return maxElevationRateDegPerSec_; }

private:
    std::vector<PassSample> samples_;
    std::vector<double> unwrappedAzimuthDeg_;
    double minUnwrappedAzimuthDeg_{0.0};
    double maxUnwrappedAzimuthDeg_{0.0};
    bool crossesNorth_{false};
    bool crossesSouth_{false};
    double maxElevationDeg_{0.0};
    int64_t tcaMillis_{0};
    double maxAzimuthRateDegPerSec_{0.0};
    int64_t maxAzimuthRateTimeMillis_{0};
    double maxElevationRateDegPerSec_{0.0};
};

} // namespace predict4cpp
