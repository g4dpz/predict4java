#include "predict4cpp/GroundStationPosition.hpp"
#include "predict4cpp/LEOSatellite.hpp"
#include "predict4cpp/PassGeometry.hpp"
#include "predict4cpp/PassPredictor.hpp"
#include "predict4cpp/RotatorPassPlanner.hpp"
#include "predict4cpp/TLE.hpp"

#include <array>
#include <chrono>
#include <cmath>
#include <iostream>
#include <limits>
#include <stdexcept>
#include <vector>

using namespace predict4cpp;

namespace {

constexpr double kPi = 3.14159265358979323846;

int checks = 0;
int failures = 0;

#define CHECK(expr)                                                             \
    do {                                                                        \
        ++checks;                                                               \
        if (!(expr)) {                                                          \
            ++failures;                                                         \
            std::cerr << "FAIL line " << __LINE__ << ": " #expr << "\n";        \
        }                                                                       \
    } while (0)

#define CHECK_NEAR(actual, expected, tol)                                       \
    do {                                                                        \
        ++checks;                                                               \
        const double _a = (actual);                                             \
        const double _e = (expected);                                           \
        if (std::abs(_a - _e) > (tol)) {                                        \
            ++failures;                                                         \
            std::cerr << "FAIL line " << __LINE__ << ": " #actual " = " << _a   \
                      << ", expected " << _e << " (+/- " << (tol) << ")\n";     \
        }                                                                       \
    } while (0)

const std::array<std::string, 3> kIssTle = {
    "ISS (ZARYA)",
    "1 25544U 98067A   26046.00000000  .00016717  00000-0  29980-3 0  9992",
    "2 25544  51.6400 200.0000 0005000  45.0000 315.0000 15.50000000000001"
};

PassPredictor::TimePoint epoch() {
    // 2026-02-15T00:00:00Z
    return std::chrono::system_clock::time_point(std::chrono::seconds(1771113600));
}

void testCrossingsAndGeometry() {
    CHECK(crossesAzimuthDeg(340.0, 20.0, 0.0));
    CHECK(crossesAzimuthDeg(20.0, 340.0, 0.0));
    CHECK(!crossesAzimuthDeg(340.0, 20.0, 180.0));
    CHECK(crossesAzimuthDeg(175.0, 185.0, 180.0));
    CHECK(crossesAzimuthDeg(85.0, 95.0, 90.0));

    const PassGeometry geom = PassGeometry::fromSamples({
        PassSample(0, 350.0, 5.0),
        PassSample(1000, 10.0, 40.0),
        PassSample(2000, 90.0, 85.0),
        PassSample(3000, 175.0, 40.0),
        PassSample(4000, 195.0, 5.0)
    });
    CHECK(geom.crossesNorth());
    CHECK(geom.crossesSouth());
    CHECK(geom.crossesAzimuth(90.0));
    CHECK(!geom.crossesAzimuth(270.0));
    CHECK_NEAR(geom.getMaxElevationDeg(), 85.0, 1e-9);
    CHECK(geom.getTcaMillis() == 2000);
    CHECK_NEAR(geom.getAzimuthSpanDeg(), 205.0, 1e-9);
    CHECK_NEAR(geom.getMaxAzimuthRateDegPerSec(), 85.0, 1e-9);
    CHECK_NEAR(geom.getMaxElevationRateDegPerSec(), 45.0, 1e-9);

    // Conflicting equal-timestamp samples rejected, identical duplicates accepted
    bool threw = false;
    try {
        (void)PassGeometry::fromSamples({
            PassSample(0, 10.0, 10.0),
            PassSample(0, 100.0, 10.0)
        });
    } catch (const std::invalid_argument&) {
        threw = true;
    }
    CHECK(threw);

    const PassGeometry dup = PassGeometry::fromSamples({
        PassSample(0, 10.0, 10.0),
        PassSample(0, 10.0, 10.0),
        PassSample(1000, 20.0, 20.0)
    });
    CHECK_NEAR(dup.getAzimuthSpanDeg(), 10.0, 1e-9);
}

void testShortNorthGrazeAndDeepCrossing() {
    const PassGeometry graze = PassGeometry::fromSamples({
        PassSample(0, 5.0, 5.0),
        PassSample(10000, 1.0, 20.0),
        PassSample(20000, 359.2, 35.0),
        PassSample(30000, 1.0, 20.0),
        PassSample(40000, 5.0, 5.0)
    });
    RotatorCapabilities caps;
    caps.maxAzimuthDeg = 360.0;
    caps.maxElevationDeg = 90.0;
    caps.overshootAbsorptionDeg = 1.0;

    const RotatorPassPlan grazePlan = RotatorPassPlanner::plan(graze, caps);
    CHECK(grazePlan.getBranch() == RotatorPassBranch::NormalPrimary);
    CHECK(grazePlan.getUnwindCount() == 0);
    CHECK(grazePlan.getAbsorbedOvershootPoints() == 1);
    CHECK_NEAR(grazePlan.getPlannedCommands()[2].commandAzimuthDeg, 0.0, 1e-6);
    CHECK(grazePlan.mapLive(359.2, 35.0).overshootClamped);
    CHECK_NEAR(grazePlan.mapLive(350.0, 35.0).commandAzimuthDeg, 350.0, 1e-6);
    CHECK(!grazePlan.mapLive(350.0, 35.0).overshootClamped);

    // Deep north crossing on 360 deg mount: interpolated stop-crossing split at t = 15 s
    const PassGeometry deep = PassGeometry::fromSamples({
        PassSample(0, 20.0, 2.0),
        PassSample(10000, 10.0, 25.0),
        PassSample(20000, 350.0, 45.0),
        PassSample(30000, 330.0, 25.0),
        PassSample(40000, 320.0, 8.0)
    });
    const RotatorPassPlan deepPlan = RotatorPassPlanner::plan(deep, caps);
    CHECK(deepPlan.getUnwindCount() == 1);
    CHECK(deepPlan.hasUnwindSplit());
    CHECK(deepPlan.getUnwindTimeMillis() == 15000);
    CHECK_NEAR(deepPlan.mapLive(14000, 2.0, 35.0).commandAzimuthDeg, 2.0, 1e-6);
    CHECK_NEAR(deepPlan.mapLive(16000, 358.0, 35.0).commandAzimuthDeg, 358.0, 1e-6);
}

void test450OverlapFlipOvershootAndWidePass() {
    // AOS 80 descending through north -> 440 .. 340
    const PassGeometry aos80 = PassGeometry::fromSamples({
        PassSample(0, 80.0, 5.0),
        PassSample(30000, 50.0, 25.0),
        PassSample(60000, 40.0, 45.0),
        PassSample(90000, 0.0, 30.0),
        PassSample(120000, 340.0, 5.0)
    });
    RotatorCapabilities caps450;
    caps450.maxAzimuthDeg = 450.0;
    const RotatorPassPlan p80 = RotatorPassPlanner::plan(aos80, caps450);
    CHECK(p80.getBranch() == RotatorPassBranch::NormalExtended);
    CHECK(p80.getUnwindCount() == 0);
    CHECK_NEAR(p80.getPlannedCommands()[0].commandAzimuthDeg, 440.0, 1e-6);

    // Dual-stop 350 -> 0 -> 100 on 450/180: flips when allowed, unwinds at lowest el when off
    const PassGeometry dual = PassGeometry::fromSamples({
        PassSample(0, 350.0, 5.0),
        PassSample(10000, 0.0, 10.0),
        PassSample(20000, 45.0, 60.0),
        PassSample(30000, 90.0, 30.0),
        PassSample(40000, 100.0, 5.0)
    });
    RotatorCapabilities flipOn = caps450;
    flipOn.maxElevationDeg = 180.0;
    flipOn.allowFlip = true;
    const RotatorPassPlan flipped = RotatorPassPlanner::plan(dual, flipOn);
    CHECK(flipped.getBranch() == RotatorPassBranch::FlippedPrimary);
    CHECK(flipped.getUnwindCount() == 0);
    CHECK_NEAR(flipped.getPlannedCommands()[0].commandAzimuthDeg, 170.0, 1e-6);

    RotatorCapabilities flipOff = flipOn;
    flipOff.allowFlip = false;
    const RotatorPassPlan noFlip = RotatorPassPlanner::plan(dual, flipOff);
    CHECK(!usesFlippedElevation(noFlip.getBranch()));
    CHECK(noFlip.getUnwindCount() == 1);
    CHECK(noFlip.getUnwindTimeMillis() == 10000);
    for (const auto& cmd : noFlip.getPlannedCommands()) {
        CHECK(cmd.commandElevationDeg <= 90.0 + 1e-9);
    }

    // 450 deg overshoot at 91 deg clamps to 450 deg in plan & mapLive
    const PassGeometry over91 = PassGeometry::fromSamples({
        PassSample(0, 350.0, 5.0),
        PassSample(30000, 0.0, 25.0),
        PassSample(60000, 45.0, 45.0),
        PassSample(90000, 90.0, 25.0),
        PassSample(120000, 91.0, 5.0)
    });
    const RotatorPassPlan p91 = RotatorPassPlanner::plan(over91, caps450);
    CHECK(p91.getUnwindCount() == 0);
    CHECK_NEAR(p91.mapLive(91.0, 5.0).commandAzimuthDeg, 450.0, 1e-6);
    CHECK(p91.mapLive(91.0, 5.0).overshootClamped);

    // Wide 360 deg overlap [90, 180, 270, 0, 90]: timestamped mapLive returns 90 then 450
    const PassGeometry wide = PassGeometry::fromSamples({
        PassSample(0, 90.0, 5.0),
        PassSample(100000, 180.0, 35.0),
        PassSample(200000, 270.0, 60.0),
        PassSample(300000, 0.0, 35.0),
        PassSample(400000, 90.0, 5.0)
    });
    RotatorCapabilities capsWide = caps450;
    capsWide.startAzimuthDeg = 90.0;
    const RotatorPassPlan pWide = RotatorPassPlanner::plan(wide, capsWide);
    CHECK(pWide.getBranch() == RotatorPassBranch::NormalExtended);
    CHECK_NEAR(pWide.mapLive(0, 90.0, 5.0).commandAzimuthDeg, 90.0, 1e-6);
    CHECK_NEAR(pWide.mapLive(400000, 90.0, 5.0).commandAzimuthDeg, 450.0, 1e-6);
}

void testSlewLossAndZenithOverTheTop() {
    // Partial-interval catch-up: 350 -> 1 unwind (349 deg) in 1 s, then 116 s stationary at 1 deg
    const PassGeometry catchUp = PassGeometry::fromSamples({
        PassSample(0, 350.0, 10.0),
        PassSample(1000, 1.0, 10.0),
        PassSample(117000, 1.0, 10.0)
    });
    RotatorCapabilities caps;
    caps.overshootAbsorptionDeg = 0.0;
    const RotatorPassPlan catchPlan = RotatorPassPlanner::plan(catchUp, caps);
    CHECK(catchPlan.getUnwindCount() == 1);
    CHECK_NEAR(catchPlan.getEstimatedSignalLossSec(), 349.0 / 3.0, 1e-3);

    // Synthetic zenith keyhole pass (88.5 deg maxEl)
    std::vector<PassSample> samples;
    const double offsetRad = 1.5 * kPi / 180.0;
    for (int s = 0; s <= 400; ++s) {
        const double u = (s - 200.0) / 200.0;
        const double alongRad = u * (88.0 * kPi / 180.0);
        const double east = std::sin(offsetRad);
        const double north = std::cos(offsetRad) * std::sin(alongRad);
        const double up = std::cos(offsetRad) * std::cos(alongRad);
        const double azDeg = normalizeAzimuthDeg(std::atan2(east, north) * 180.0 / kPi);
        const double elDeg = std::asin(std::max(-1.0, std::min(1.0, up))) * 180.0 / kPi;
        samples.emplace_back(static_cast<int64_t>(s) * 1000, azDeg, elDeg);
    }
    const PassGeometry zenith = PassGeometry::fromSamples(samples);

    RotatorCapabilities ott;
    ott.maxAzimuthDeg = 360.0;
    ott.maxElevationDeg = 180.0;
    ott.allowFlip = true;
    ott.allowOverTheTop = true;
    ott.keyholeThresholdDeg = 80.0;
    ott.maxOverTheTopPointingErrorDeg = 5.0;
    ott.startAzimuthDeg = 180.0;

    const RotatorPassPlan ottPlan = RotatorPassPlanner::plan(zenith, ott);
    CHECK(ottPlan.getBranch() == RotatorPassBranch::OverTheTopNormalToFlipped);
    CHECK(ottPlan.getUnwindCount() == 0);
    CHECK_NEAR(ottPlan.getEstimatedSignalLossSec(), 0.0, 1e-6);
    CHECK_NEAR(ottPlan.getTotalAzimuthTravelDeg(), 0.0, 1e-6);
    CHECK(ottPlan.getMaxPointingErrorDeg() <= 2.0);
    CHECK_NEAR(ottPlan.mapLive(180.0, -2.0).commandElevationDeg, 0.0, 1e-6);
    CHECK_NEAR(ottPlan.mapLive(0.0, -2.0).commandElevationDeg, 180.0, 1e-6);
}

void testRealSgp4AnalyzeAndZenithSubdivision() {
    const TLE tle(kIssTle);
    const GroundStationPosition birmingham(52.4670, -2.0220, 200.0);
    PassPredictor predictor(tle, birmingham);
    const SatPassTime pass = predictor.nextSatPass(epoch());
    const PassGeometry geom = predictor.analyzePass(pass);
    CHECK(geom.getSampleCount() > 400);

    RotatorCapabilities caps450;
    caps450.maxAzimuthDeg = 450.0;
    const RotatorPassPlan plan = RotatorPassPlanner::plan(geom, caps450);
    CHECK(plan.getPlannedCommands().size() == geom.getSampleCount());
    CHECK(plan.getUnwindCount() == 0);

    // Overhead station for > 88 deg zenith pass -> adaptive 5 Hz subdivision triggers
    LEOSatellite sat(tle);
    const auto overheadTime = epoch() + std::chrono::seconds(600);
    const SatPos subSat = sat.getPosition(overheadTime, birmingham);
    const GroundStationPosition zenithQth(
        subSat.getLatitude() * 180.0 / kPi,
        subSat.getLongitude() * 180.0 / kPi,
        0.0);
    PassPredictor zenithPred(tle, zenithQth);
    const auto passes = zenithPred.getPassesInWindow(
        overheadTime - std::chrono::minutes(15),
        overheadTime + std::chrono::minutes(15),
        true);
    CHECK(!passes.empty());
    CHECK(passes[0].getMaxEl() > 88.0);
    const PassGeometry zenithGeom = zenithPred.analyzePass(passes[0]);
    const auto durSec = std::chrono::duration_cast<std::chrono::seconds>(
        passes[0].getEndTime() - passes[0].getStartTime()).count();
    CHECK(static_cast<long long>(zenithGeom.getSampleCount()) > durSec + 1);
}

} // namespace

int main() {
    testCrossingsAndGeometry();
    testShortNorthGrazeAndDeepCrossing();
    test450OverlapFlipOvershootAndWidePass();
    testSlewLossAndZenithOverTheTop();
    testRealSgp4AnalyzeAndZenithSubdivision();

    std::cout << checks << " checks, " << failures << " failed\n";
    return failures == 0 ? 0 : 1;
}
