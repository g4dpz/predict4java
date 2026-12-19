#include "predict4cpp/PassGeometry.hpp"

#include <cmath>
#include <stdexcept>

namespace predict4cpp {

double normalizeAzimuthDeg(double deg) {
    double normalized = std::fmod(deg, 360.0);
    if (normalized < 0.0) {
        normalized += 360.0;
    }
    return normalized;
}

double shortestAzimuthDeltaDeg(double fromDeg, double toDeg) {
    double diff = std::fmod(toDeg - fromDeg, 360.0);
    if (diff > 180.0) {
        diff -= 360.0;
    } else if (diff <= -180.0) {
        diff += 360.0;
    }
    return diff;
}

bool crossesAzimuthDeg(double fromDeg, double toDeg, double stopDeg) {
    const double relFrom = normalizeAzimuthDeg(fromDeg - stopDeg);
    const double relTo = normalizeAzimuthDeg(toDeg - stopDeg);
    const double delta = shortestAzimuthDeltaDeg(relFrom, relTo);
    const double unwrappedEnd = relFrom + delta;
    return (delta > 0.0 && unwrappedEnd >= 360.0) || (delta < 0.0 && unwrappedEnd < 0.0);
}

PassSample::PassSample(int64_t timeMs, double azDeg, double elDeg)
    : timeMillis(timeMs)
    , azimuthDeg(0.0)
    , elevationDeg(elDeg)
{
    if (!std::isfinite(azDeg) || !std::isfinite(elDeg)) {
        throw std::invalid_argument("Azimuth and elevation must be finite");
    }
    azimuthDeg = normalizeAzimuthDeg(azDeg);
}

bool PassSample::operator==(const PassSample& other) const {
    return timeMillis == other.timeMillis
        && azimuthDeg == other.azimuthDeg
        && elevationDeg == other.elevationDeg;
}

PassGeometry PassGeometry::fromSamples(const std::vector<PassSample>& inputSamples) {
    if (inputSamples.empty()) {
        throw std::invalid_argument("Pass samples must be non-empty");
    }

    PassGeometry g;
    g.samples_.reserve(inputSamples.size());
    for (std::size_t i = 0; i < inputSamples.size(); ++i) {
        const PassSample& sample = inputSamples[i];
        if (!std::isfinite(sample.azimuthDeg) || !std::isfinite(sample.elevationDeg)) {
            throw std::invalid_argument("Azimuth and elevation must be finite");
        }
        const PassSample normalized(sample.timeMillis, sample.azimuthDeg, sample.elevationDeg);
        if (i > 0) {
            const PassSample& prev = g.samples_.back();
            if (normalized.timeMillis < prev.timeMillis) {
                throw std::invalid_argument("Pass samples must be ordered by non-decreasing timestamp");
            }
            if (normalized.timeMillis == prev.timeMillis && normalized != prev) {
                throw std::invalid_argument("Conflicting pass samples at identical timestamp");
            }
        }
        g.samples_.push_back(normalized);
    }

    const std::size_t count = g.samples_.size();
    g.unwrappedAzimuthDeg_.resize(count);
    const PassSample& first = g.samples_.front();
    g.unwrappedAzimuthDeg_[0] = first.azimuthDeg;
    g.minUnwrappedAzimuthDeg_ = first.azimuthDeg;
    g.maxUnwrappedAzimuthDeg_ = first.azimuthDeg;
    g.maxElevationDeg_ = first.elevationDeg;
    g.tcaMillis_ = first.timeMillis;
    g.maxAzimuthRateTimeMillis_ = first.timeMillis;

    for (std::size_t i = 1; i < count; ++i) {
        const PassSample& prev = g.samples_[i - 1];
        const PassSample& curr = g.samples_[i];

        const double deltaAz = shortestAzimuthDeltaDeg(prev.azimuthDeg, curr.azimuthDeg);
        g.unwrappedAzimuthDeg_[i] = g.unwrappedAzimuthDeg_[i - 1] + deltaAz;

        if (g.unwrappedAzimuthDeg_[i] < g.minUnwrappedAzimuthDeg_) {
            g.minUnwrappedAzimuthDeg_ = g.unwrappedAzimuthDeg_[i];
        }
        if (g.unwrappedAzimuthDeg_[i] > g.maxUnwrappedAzimuthDeg_) {
            g.maxUnwrappedAzimuthDeg_ = g.unwrappedAzimuthDeg_[i];
        }

        if (!g.crossesNorth_ && crossesAzimuthDeg(prev.azimuthDeg, curr.azimuthDeg, 0.0)) {
            g.crossesNorth_ = true;
        }
        if (!g.crossesSouth_ && crossesAzimuthDeg(prev.azimuthDeg, curr.azimuthDeg, 180.0)) {
            g.crossesSouth_ = true;
        }

        if (curr.elevationDeg > g.maxElevationDeg_) {
            g.maxElevationDeg_ = curr.elevationDeg;
            g.tcaMillis_ = curr.timeMillis;
        }

        const double dtSec = static_cast<double>(curr.timeMillis - prev.timeMillis) / 1000.0;
        if (dtSec > 0.0) {
            const double azRate = std::abs(deltaAz) / dtSec;
            if (azRate > g.maxAzimuthRateDegPerSec_) {
                g.maxAzimuthRateDegPerSec_ = azRate;
                g.maxAzimuthRateTimeMillis_ = curr.timeMillis;
            }
            const double elRate = std::abs(curr.elevationDeg - prev.elevationDeg) / dtSec;
            if (elRate > g.maxElevationRateDegPerSec_) {
                g.maxElevationRateDegPerSec_ = elRate;
            }
        }
    }

    return g;
}

double PassGeometry::getUnwrappedAzimuthDeg(std::size_t index) const {
    return unwrappedAzimuthDeg_.at(index);
}

bool PassGeometry::crossesAzimuth(double stopDeg) const {
    if (!std::isfinite(stopDeg)) {
        throw std::invalid_argument("Stop azimuth must be finite");
    }
    const double normalizedStop = normalizeAzimuthDeg(stopDeg);
    for (std::size_t i = 1; i < samples_.size(); ++i) {
        if (crossesAzimuthDeg(samples_[i - 1].azimuthDeg, samples_[i].azimuthDeg, normalizedStop)) {
            return true;
        }
    }
    return false;
}

} // namespace predict4cpp
