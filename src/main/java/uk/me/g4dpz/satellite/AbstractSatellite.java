/**
    predict4java: An SDP4 / SGP4 library for satellite orbit predictions

    Copyright (C)  2004-2026  David A. B. Johnson, G4DPZ.

    This class is a Java port of one of the core elements of
    the Predict program, Copyright John A. Magliacane,
    KD2BD 1991-2003: http://www.qsl.net/kd2bd/predict.html

    Dr. T.S. Kelso is the author of the SGP4/SDP4 orbital models,
    originally written in Fortran and Pascal, and released into the
    public domain through his website (http://www.celestrak.com/).
    Neoklis Kyriazis, 5B4AZ, later re-wrote Dr. Kelso's code in C,
    and released it under the GNU GPL in 2002.
    PREDICT's core is based on 5B4AZ's code translation efforts.

    Author: David A. B. Johnson, G4DPZ <dave@g4dpz.me.uk>

    Comments, questions and bugreports should be submitted via
    http://sourceforge.net/projects/websat/
    More details can be found at the project home page:

    http://websat.sourceforge.net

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
package uk.me.g4dpz.satellite;

import java.io.Serializable;
import java.util.Date;
import java.util.TimeZone;

abstract class AbstractSatellite implements Satellite, Serializable {

    private static final long serialVersionUID = 1156988980297227860L;
    
    private static final double DEG2RAD = 1.745329251994330E-2;

    static final double TWO_PI = Math.PI * 2.0;
    private static final double RAD2DEG = 360.0 / TWO_PI;
    static final double EPSILON = 1.0E-12;
    protected static final double TWO_THIRDS = 2.0 / 3.0;
    protected static final double EARTH_RADIUS_KM = 6.378137E3;
    protected static final double XKE = 7.43669161E-2;
    protected static final double CK2 = 5.413079E-4;
    /** J3 Harmonic (WGS '72). */
    protected static final double J3_HARMONIC = -2.53881E-6;

    private static final double MINS_PER_DAY = 1.44E3;
    private static final double PI_OVER_TWO = Math.PI / 2.0;
    private static final double SECS_PER_DAY = 8.6400E4;
    private static final double MILLIS_PER_DAY = 8.6400E7;
    /** Unix timestamp in milliseconds for 1979-12-31 00:00:00.000 UTC (SGP4 daynum 0). */
    private static final long SGP4_EPOCH_MILLIS = 315446400000L;
    private static final double FLATTENING_FACTOR = 3.35281066474748E-3;
    private static final double E2 = FLATTENING_FACTOR * (2.0 - FLATTENING_FACTOR);
    private static final double VEL_SCALE = EARTH_RADIUS_KM * MINS_PER_DAY / SECS_PER_DAY;

    protected static final double CK4 = 6.209887E-7;
    protected static final double EARTH_GRAVITATIONAL_CONSTANT = 3.986008E5;
    protected static final double S = 1.012229;
    protected static final double QOMS2T = 1.880279E-09;
    protected static final double EARTH_ROTATIONS_PER_SIDERIAL_DAY = 1.00273790934;
    protected static final double EARTH_ROTATIONS_RADIANS_PER_SIDERIAL_DAY = EARTH_ROTATIONS_PER_SIDERIAL_DAY * TWO_PI;
    protected static final double RHO = 1.5696615E-1;
    protected static final double MFACTOR = 7.292115E-5;
    protected static final double SOLAR_RADIUS_KM = 6.96000E5;
    protected static final double ASTRONOMICAL_UNIT = 1.49597870691E8;

    protected static final double SPEED_OF_LIGHT = 2.99792458E8;

    protected static final double PERIGEE_156_KM = 156.0;

    /** WGS 84 Earth radius km. */
    protected static final double EARTH_RADIUS = 6.378137E3;

    /** Solar radius - km (IAU 76). */
    protected static final double SOLAR_RADIUS = 6.96000E5;

    private double s4;
    private double qoms24;
    private double perigee;

    private final TLE tle;

    private double eclipseDepth;

    /** Position vector of the satellite. Used to store the position for later calculations. */
    private final Vector4 position = new Vector4();
    /** Velocity vector of the satellite. Used to store the velocity for later calculations. */
    private final Vector4 velocity = new Vector4();
    /** Date/time at which the position and velocity were calculated. */
    private double julUTC;
    /** Satellite position. Used to store the SatPos for later calculations. */
    private SatPos satPos;

    /** The time at which we do all the calculations. */
    static final TimeZone TZ = TimeZone.getTimeZone("UTC");

    private final double julEpoch;
    
    // Reusable objects to reduce allocations
    private final Vector4 obsPos = new Vector4();
    private final Vector4 obsVel = new Vector4();
    private final Vector4 range = new Vector4();
    private final Vector4 rgvel = new Vector4();
    private final Vector4 squintVector = new Vector4();

    public AbstractSatellite(final TLE tle) {
        this.tle = tle;
        julEpoch = AbstractSatellite.juliandDateOfEpoch(tle.getEpoch());
    }

    protected void calculateSGP4(final double tsince) {
    }

    protected void calculateSDP4(final double tsince) {
    }

    @Override
    public final TLE getTLE() {
        return tle;
    }

    /**
     * Calculates the Julian Day of the Year.
     *
     * The function Julian_Date_of_Year calculates the Julian Date of Day 0.0 of {year}. This
     * function is used to calculate the Julian Date of any date by using Julian_Date_of_Year, DOY,
     * and Fraction_of_Day.
     *
     * Astronomical Formulae for Calculators, Jean Meeus, pages 23-25. Calculate Julian Date of 0.0
     * Jan aYear
     *
     * @param theYear the year
     * @return the Julian day number
     */
    protected static double julianDateOfYear(final double theYear) {

        final double aYear = theYear - 1;
        long i = (long)Math.floor(aYear / 100);
        final long a = i;
        i = a / 4;
        final long b = 2 - a + i;
        i = (long)Math.floor(365.25 * aYear);
        i += (long)(30.6001 * 14);

        return i + 1720994.5 + b;
    }

    /**
     * The function Julian_Date_of_Epoch returns the Julian Date of an epoch specified in the format
     * used in the NORAD two-line element sets. It has been modified to support dates beyond the
     * year 1999 assuming that two-digit years in the range 00-56 correspond to 2000-2056. Until the
     * two-line element set format is changed, it is only valid for dates through 2056 December 31.
     *
     * @param epoch the Epoch
     * @return The Julian date of the Epoch
     */
    private static double juliandDateOfEpoch(final double epoch) {

        /* Modification to support Y2K */
        /* Valid 1957 through 2056 */
        double year = Math.floor(epoch * 1E-3);
        final double day = (epoch * 1E-3 - year) * 1000.0;

        if (year < 57) {
            year = year + 2000;
        }
        else {
            year = year + 1900;
        }

        return AbstractSatellite.julianDateOfYear(year) + day;
    }

    /**
     * Return the number of days since 31Dec79 00:00:00 UTC (daynum 0) for a Unix timestamp in ms.
     *
     * @param timeMillis Unix epoch time in milliseconds
     * @return the number of days offset
     */
    private static double calcCurrentDaynum(final long timeMillis) {
        return (timeMillis - SGP4_EPOCH_MILLIS) / MILLIS_PER_DAY;
    }

    /**
     * Returns the square of a double.
     *
     * @param arg the value for which to get the double
     * @return the arg squared
     */
    protected static double sqr(final double arg) {

        return arg * arg;
    }

    /**
     * Calculates scalar magnitude of a vector4 argument.
     *
     * @param v the vector were measuring
     *
     */
    protected static void magnitude(final Vector4 v) {
        final double x = v.getX();
        final double y = v.getY();
        final double z = v.getZ();
        v.setW(Math.sqrt(x * x + y * y + z * z));
    }

    /**
     * Multiplies the vector v1 by the scalar k.
     *
     * @param k the multiplier
     * @param v the vector
     */
    private static void scaleVector(final double k, final Vector4 v) {
        v.multiply(k);
        AbstractSatellite.magnitude(v);
    }

    /**
     * Gets the modulus of a double value.
     *
     * @param arg1 the value to be tested
     * @param arg2 the divisor
     * @return the remainder
     */
    private static double modulus(final double arg1, final double arg2) {
        /* Returns arg1 mod arg2 */

        double returnValue = arg1;

        final int i = (int)Math.floor(returnValue / arg2);
        returnValue -= i * arg2;

        if (returnValue < 0.0) {
            returnValue += arg2;
        }

        return returnValue;
    }

    private static double frac(final double arg) {
        /* Returns fractional part of double argument */
        return arg - Math.floor(arg);
    }

    private static double thetaGJD(final double theJD) {
        /* Reference: The 1992 Astronomical Almanac, page B6. */

        final double ut = AbstractSatellite.frac(theJD + 0.5);
        final double aJD = theJD - ut;
        final double tu = (aJD - 2451545.0) / 36525.0;
        double gmst = 24110.54841 + tu
                * (8640184.812866 + tu * (0.093104 - tu * 6.2E-6));
        gmst = AbstractSatellite.modulus(gmst + SECS_PER_DAY * EARTH_ROTATIONS_PER_SIDERIAL_DAY * ut, SECS_PER_DAY);

        return TWO_PI * gmst / SECS_PER_DAY;
    }

    /**
     * Calculates the dot product of two vectors.
     *
     * @param v1 vector 1
     * @param v2 vector 2
     * @return the dot product
     */
    private static double dot(final Vector4 v1, final Vector4 v2) {
        return v1.getX() * v2.getX() + v1.getY() * v2.getY() + v1.getZ() * v2.getZ();
    }

    /**
     * Calculates the modulus of 2 * PI.
     *
     * @param testValue the value under test
     * @return the modulus
     */
    protected static double mod2PI(final double testValue) {
        /* Returns mod 2PI of argument */

        double retVal = testValue;
        final int i = (int)(retVal / TWO_PI);
        retVal -= i * TWO_PI;

        if (retVal < 0.0) {
            retVal += TWO_PI;
        }

        return retVal;
    }

    /**
     * Calculate the geodetic position of an object given its ECI position pos and GMST. It is
     * intended to be used to determine the ground track of a satellite. The calculations assume the
     * earth to be an oblate spheroid as defined in WGS '72.
     *
     * Reference: The 1992 Astronomical Almanac, page K12.
     *
     * @param gmst Greenwich Mean Sidereal Time in radians
     * @param positionVector the position
     * @param satellitePosition the satellite position
     */
    private void calculateLatLonAltFromGmst(final double gmst,
            final Vector4 positionVector, final SatPos satellitePosition) {

        final double posX = positionVector.getX();
        final double posY = positionVector.getY();
        final double posZ = positionVector.getZ();

        final double theta = Math.atan2(posY, posX);
        satellitePosition.setTheta(theta);
        satellitePosition.setLongitude(AbstractSatellite.mod2PI(theta - gmst));
        final double r = Math.sqrt(posX * posX + posY * posY);
        double lat = Math.atan2(posZ, r);

        double phi;
        double c;
        int i = 0;
        boolean converged;

        do {
            phi = lat;
            final double sinPhi = Math.sin(phi);
            c = 1.0 / Math.sqrt(1.0 - E2 * sinPhi * sinPhi);
            lat = Math.atan2(posZ + EARTH_RADIUS_KM * c * E2 * sinPhi, r);

            converged = Math.abs(lat - phi) < EPSILON;

        }
        while (i++ < 10 && !converged);

        satellitePosition.setAltitude(r / Math.cos(lat) - EARTH_RADIUS_KM * c);

        if (lat > PI_OVER_TWO) {
            lat -= TWO_PI;
        }
        satellitePosition.setLatitude(lat);
    }

    /**
     * Converts the satellite'S position and velocity vectors from normalized values to km and
     * km/sec.
     *
     * @param pos the position
     * @param vel the velocity
     */
    private static void convertSatState(final Vector4 pos, final Vector4 vel) {
        /* Converts the satellite'S position and velocity */
        /* vectors from normalized values to km and km/sec */
        AbstractSatellite.scaleVector(EARTH_RADIUS_KM, pos);
        vel.multiply(VEL_SCALE);
    }

    /**
     * Get the position of the satellite.
     *
     * @param gsPos the ground station position
     * @param date the date
     */
    @Override
    public synchronized SatPos getPosition(final GroundStationPosition gsPos, final Date date) {

        /* This is the stuff we need to do repetitively while tracking. */
        satPos = new SatPos();

        julUTC = AbstractSatellite.calcCurrentDaynum(date.getTime()) + 2444238.5;

        /* Convert satellite'S epoch time to Julian */
        /* and calculate time since epoch in minutes */

        final double tsince = (julUTC - julEpoch) * MINS_PER_DAY;

        if (tle.isDeepspace()) {
            calculateSDP4(tsince);
        }
        else {
            calculateSGP4(tsince);
        }

        /* Scale position and velocity vectors to km and km/sec */
        AbstractSatellite.convertSatState(position, velocity);

        final double gmst = AbstractSatellite.thetaGJD(julUTC);

        // /** All angles in rads. Distance in km. Velocity in km/S **/
        // /* Calculate satellite Azi, Ele, Range and Range-rate */
        calculateObsFromGmst(gmst, position, velocity, gsPos, squintVector);
        /* Calculate satellite Lat North, Lon East and Alt. */

        calculateLatLonAltFromGmst(gmst, position, satPos);

        satPos.setTime(date);

        satPos.setEclipsed(isEclipsed());
        satPos.setEclipseDepth(eclipseDepth);

        return satPos;
    }

    /**
     * Fast elevation-only calculation for pass search loops (skips lat/lon/alt, eclipse, velocity,
     * azimuth, and SatPos/Date allocations).
     *
     * @param gsPos the ground station position
     * @param timeMillis Unix timestamp in milliseconds
     * @return topocentric elevation in radians
     */
    synchronized double getElevation(final GroundStationPosition gsPos, final long timeMillis) {
        satPos = null;
        julUTC = AbstractSatellite.calcCurrentDaynum(timeMillis) + 2444238.5;
        final double tsince = (julUTC - julEpoch) * MINS_PER_DAY;

        if (tle.isDeepspace()) {
            calculateSDP4(tsince);
        }
        else {
            calculateSGP4(tsince);
        }

        final double posX = position.getX() * EARTH_RADIUS_KM;
        final double posY = position.getY() * EARTH_RADIUS_KM;
        final double posZ = position.getZ() * EARTH_RADIUS_KM;

        final double gmst = AbstractSatellite.thetaGJD(julUTC);
        final double theta = AbstractSatellite.mod2PI(gmst + gsPos.getLongitudeRad());
        final double cosTheta = Math.cos(theta);
        final double sinTheta = Math.sin(theta);

        final double achcp = gsPos.getAchcp();
        final double rx = posX - achcp * cosTheta;
        final double ry = posY - achcp * sinTheta;
        final double rz = posZ - gsPos.getObsPosZ();

        final double rangeMag = Math.sqrt(rx * rx + ry * ry + rz * rz);
        final double sinLat = gsPos.getSinLat();
        final double cosLat = gsPos.getCosLat();
        final double topZ = cosLat * cosTheta * rx + cosLat * sinTheta * ry + sinLat * rz;
        return Math.asin(topZ / rangeMag);
    }

    /**
     * Fast azimuth and elevation calculation for pass search loops (skips lat/lon/alt, eclipse,
     * velocity, and SatPos/Date allocations).
     *
     * @param gsPos the ground station position
     * @param timeMillis Unix timestamp in milliseconds
     * @param outAzEl 2-element output array receiving [azimuthRad, elevationRad]
     */
    synchronized void getAzimuthElevation(final GroundStationPosition gsPos, final long timeMillis,
            final double[] outAzEl) {
        satPos = null;
        julUTC = AbstractSatellite.calcCurrentDaynum(timeMillis) + 2444238.5;
        final double tsince = (julUTC - julEpoch) * MINS_PER_DAY;

        if (tle.isDeepspace()) {
            calculateSDP4(tsince);
        }
        else {
            calculateSGP4(tsince);
        }

        final double posX = position.getX() * EARTH_RADIUS_KM;
        final double posY = position.getY() * EARTH_RADIUS_KM;
        final double posZ = position.getZ() * EARTH_RADIUS_KM;

        final double gmst = AbstractSatellite.thetaGJD(julUTC);
        final double theta = AbstractSatellite.mod2PI(gmst + gsPos.getLongitudeRad());
        final double cosTheta = Math.cos(theta);
        final double sinTheta = Math.sin(theta);

        final double achcp = gsPos.getAchcp();
        final double rx = posX - achcp * cosTheta;
        final double ry = posY - achcp * sinTheta;
        final double rz = posZ - gsPos.getObsPosZ();

        final double rangeMag = Math.sqrt(rx * rx + ry * ry + rz * rz);
        final double sinLat = gsPos.getSinLat();
        final double cosLat = gsPos.getCosLat();
        final double topS = sinLat * cosTheta * rx + sinLat * sinTheta * ry - cosLat * rz;
        final double topE = -sinTheta * rx + cosTheta * ry;
        final double topZ = cosLat * cosTheta * rx + cosLat * sinTheta * ry + sinLat * rz;

        double azim = Math.atan(-topE / topS);
        if (topS > 0.0) {
            azim += Math.PI;
        }
        if (azim < 0.0) {
            azim += TWO_PI;
        }

        outAzEl[0] = azim;
        outAzEl[1] = Math.asin(topZ / rangeMag);
    }

    /**
     * Fast range-rate calculation for Doppler frequency corrections (skips lat/lon/alt, eclipse,
     * azimuth/elevation trig, and SatPos/Date allocations).
     *
     * @param gsPos the ground station position
     * @param timeMillis Unix timestamp in milliseconds
     * @return range rate in km/s
     */
    synchronized double getRangeRate(final GroundStationPosition gsPos, final long timeMillis) {
        satPos = null;
        julUTC = AbstractSatellite.calcCurrentDaynum(timeMillis) + 2444238.5;
        final double tsince = (julUTC - julEpoch) * MINS_PER_DAY;

        if (tle.isDeepspace()) {
            calculateSDP4(tsince);
        }
        else {
            calculateSGP4(tsince);
        }

        final double posX = position.getX() * EARTH_RADIUS_KM;
        final double posY = position.getY() * EARTH_RADIUS_KM;
        final double posZ = position.getZ() * EARTH_RADIUS_KM;

        final double velX = velocity.getX() * VEL_SCALE;
        final double velY = velocity.getY() * VEL_SCALE;
        final double velZ = velocity.getZ() * VEL_SCALE;

        final double gmst = AbstractSatellite.thetaGJD(julUTC);
        final double theta = AbstractSatellite.mod2PI(gmst + gsPos.getLongitudeRad());
        final double cosTheta = Math.cos(theta);
        final double sinTheta = Math.sin(theta);

        final double achcp = gsPos.getAchcp();
        final double obsX = achcp * cosTheta;
        final double obsY = achcp * sinTheta;
        final double obsZ = gsPos.getObsPosZ();

        final double rx = posX - obsX;
        final double ry = posY - obsY;
        final double rz = posZ - obsZ;
        final double rangeMag = Math.sqrt(rx * rx + ry * ry + rz * rz);

        final double rgvelX = velX - (-MFACTOR * obsY);
        final double rgvelY = velY - (MFACTOR * obsX);
        final double rgvelZ = velZ;

        return (rx * rgvelX + ry * rgvelY + rz * rgvelZ) / rangeMag;
    }

    /**
     * Get the position of the satellite.
     *
     * @param gsPos the ground station position
     * @param date the date
     */
    @Override
    @Deprecated
    public synchronized void getPosition(final GroundStationPosition gsPos,
            final SatPos satellitePosition, final Date date) {

        satellitePosition.copy(getPosition(gsPos, date));
    }

    /**
     * The procedures Calculate_Obs and Calculate_RADec calculate the topocentric coordinates of the
     * object with ECI position, {pos}, and velocity, {vel}, from location {geodetic} at {time}. The
     * {obs_set} returned for Calculate_Obs consists of azimuth, elevation, range, and range rate
     * (in that order) with units of radians, radians, kilometers, and kilometers/second,
     * respectively.
     *
     * @param gmst Greenwich Mean Sidereal Time in radians
     * @param positionVector the position vector
     * @param velocityVector the velocity vector
     * @param gsPos the ground station position
     * @param squintVector the squint vector
     */
    private void calculateObsFromGmst(final double gmst,
            final Vector4 positionVector, final Vector4 velocityVector, final GroundStationPosition gsPos,
            final Vector4 squintVector) {

        final double theta = AbstractSatellite.mod2PI(gmst + gsPos.getLongitudeRad());
        gsPos.setTheta(theta);

        final double cosTheta = Math.cos(theta);
        final double sinTheta = Math.sin(theta);
        final double achcp = gsPos.getAchcp();

        final double obsX = achcp * cosTheta;
        final double obsY = achcp * sinTheta;
        final double obsZ = gsPos.getObsPosZ();
        obsPos.setXYZ(obsX, obsY, obsZ);

        final double obsVelX = -MFACTOR * obsY;
        final double obsVelY = MFACTOR * obsX;
        obsVel.setXYZ(obsVelX, obsVelY, 0.0);

        final double rx = positionVector.getX() - obsX;
        final double ry = positionVector.getY() - obsY;
        final double rz = positionVector.getZ() - obsZ;
        range.setXYZ(rx, ry, rz);

        /* Save these values globally for calculating squint angles later... */
        squintVector.setXYZ(rx, ry, rz);

        final double rgvelX = velocityVector.getX() - obsVelX;
        final double rgvelY = velocityVector.getY() - obsVelY;
        final double rgvelZ = velocityVector.getZ();
        rgvel.setXYZ(rgvelX, rgvelY, rgvelZ);

        final double rangeMag = Math.sqrt(rx * rx + ry * ry + rz * rz);
        range.setW(rangeMag);

        final double sinLat = gsPos.getSinLat();
        final double cosLat = gsPos.getCosLat();
        final double topS = sinLat * cosTheta * rx + sinLat * sinTheta * ry - cosLat * rz;
        final double topE = -sinTheta * rx + cosTheta * ry;
        final double topZ = cosLat * cosTheta * rx + cosLat * sinTheta * ry + sinLat * rz;
        double azim = Math.atan(-topE / topS);

        if (topS > 0.0) {
            azim = azim + Math.PI;
        }

        if (azim < 0.0) {
            azim = azim + TWO_PI;
        }

        final double elev = Math.asin(topZ / rangeMag);
        satPos.setAzimuth(azim);
        satPos.setElevation(elev);
        satPos.setRange(rangeMag);
        satPos.setRangeRate((rx * rgvelX + ry * rgvelY + rz * rgvelZ) / rangeMag);

        final int sector = (int)(azim * (RAD2DEG / 10.0));
        
        double elevationDeg = elev * RAD2DEG;
        
        if (elevationDeg > 0.0 && elevationDeg > 90.0) {
            elevationDeg = 180.0 - elevationDeg;
        }

        satPos.setAboveHorizon(elevationDeg - gsPos.getHorizonElevation(sector) > EPSILON);
    }

    /**
     * This function returns true if the satellite can ever rise above the horizon of the ground
     * station.
     *
     * @param qth the ground station position
     * @return boolean whether or not the satellite will be seen
     */
    @Override
    public boolean willBeSeen(final GroundStationPosition qth) {

        if (tle.getMeanmo() < 1e-8) {
            return false;
        }
        else {
            double lin = tle.getIncl();

            if (lin >= 90.0) {
                lin = 180.0 - lin;
            }

            final double cbrtPeriod = Math.cbrt(1440.0 / tle.getMeanmo());
            final double sma = 331.25 * cbrtPeriod * cbrtPeriod;
            final double apogee = sma * (1.0 + tle.getEccn()) - EARTH_RADIUS_KM;

            return Math.acos(EARTH_RADIUS_KM
                    / (apogee + EARTH_RADIUS_KM)) + lin * DEG2RAD > Math
                    .abs(qth.getLatitude() * DEG2RAD);
        }

    }

    /**
     * @return the s4
     */
    protected double getS4() {
        return s4;
    }

    /**
     * @return the qoms24
     */
    protected double getQoms24() {
        return qoms24;
    }

    /**
     * Checks and adjusts the calculation if the perigee is less tan 156KM.
     */
    protected void checkPerigee() {
        s4 = S;
        qoms24 = QOMS2T;

        if (perigee < PERIGEE_156_KM) {
            if (perigee <= 98.0) {
                s4 = 20.0;
            }
            else {
                s4 = perigee - 78.0;
            }

            final double t = (120.0 - s4) / EARTH_RADIUS_KM;
            final double t2 = t * t;
            qoms24 = t2 * t2;
            s4 = s4 / EARTH_RADIUS_KM + 1.0;
        }
    }

    /**
     * @param perigee the perigee to set
     */
    protected void setPerigee(final double perigee) {
        this.perigee = perigee;
    }

    static class Vector4 implements Serializable {

        /** Serialized id. */
        private static final long serialVersionUID = -8804649332186066551L;

        /** The w part of the vector. ` */
        private double w;
        /** The x part of the vector. ` */
        private double x;
        /** The y part of the vector. ` */
        private double y;
        /** The z part of the vector. ` */
        private double z;

        /** Default constructor. */
        Vector4() {
            this.w = 0.0;
            this.x = 0.0;
            this.y = 0.0;
            this.z = 0.0;
        }

        /**
         * @param w the w value
         * @param x the x value
         * @param y the y value
         * @param z the z value
         */
        Vector4(final double w, final double x, final double y, final double z) {
            this.w = w;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        /**
         * Gets the string representation of the object.
         *
         * @return the string representation of the object
         */
        @Override
        public final String toString() {
            return "w: " + w + ", x: " + x + ", y: " + y + ", z: " + z;
        }

        /**
         * @return the w
         */
        public final double getW() {
            return w;
        }

        /**
         * @param w the w to set
         */
        public final void setW(final double w) {
            this.w = w;
        }

        /**
         * @return the x
         */
        public final double getX() {
            return x;
        }

        /**
         * @param x the x to set
         */
        public final void setX(final double x) {
            this.x = x;
        }

        /**
         * @return the y
         */
        public final double getY() {
            return y;
        }

        /**
         * @param y the y to set
         */
        public final void setY(final double y) {
            this.y = y;
        }

        /**
         * @return the z
         */
        public final double getZ() {
            return z;
        }

        /**
         * @param z the z to set
         */
        public final void setZ(final double z) {
            this.z = z;
        }

        public final void multiply(final double multiplier) {
            this.x *= multiplier;
            this.y *= multiplier;
            this.z *= multiplier;
        }

        public final void setXYZ(final double xValue, final double yValue, final double zValue) {
            this.x = xValue;
            this.y = yValue;
            this.z = zValue;
        }

        public Vector4 subtract(final Vector4 vector) {
            return new Vector4(
                    this.w - vector.w,
                    this.x - vector.x,
                    this.y - vector.y,
                    this.z - vector.z);
        }

        public static Vector4 scalarMultiply(final Vector4 vector, final double multiplier) {

            return new Vector4(
                    vector.w * Math.abs(multiplier),
                    vector.x * multiplier,
                    vector.y * multiplier,
                    vector.z * multiplier);
        }

        /**
         * Calculates the angle between vectors v1 and v2.
         */
        public static double angle(final Vector4 v1, final Vector4 v2) {
            AbstractSatellite.magnitude(v1);
            AbstractSatellite.magnitude(v2);
            return Math.acos(AbstractSatellite.dot(v1, v2) / (v1.w * v2.w));
        }

        /**
         * Subtracts vector v2 from v1.
         */
        public static Vector4 subtract(final Vector4 v1, final Vector4 v2) {

            final Vector4 v3 = new Vector4();
            v3.x = v1.x - v2.x;
            v3.y = v1.y - v2.y;
            v3.z = v1.z - v2.z;
            AbstractSatellite.magnitude(v3);
            return v3;
        }
    }

    /**
     * Solves Keplers' Equation.
     *
     * @param temp an array of temporary values we pass around as part of the orbit calculation.
     * @param axn
     * @param ayn
     * @param capu
     */
    protected static void converge(final double[] temp, final double axn,
            final double ayn, final double capu) {

        boolean converged = false;
        int i = 0;
        double currentEpw = temp[2];
        double sinEpw;
        double cosEpw;
        double t3;
        double t4;
        double t5;
        double t6;

        do {
            sinEpw = Math.sin(currentEpw);
            cosEpw = Math.cos(currentEpw);
            t3 = axn * sinEpw;
            t4 = ayn * cosEpw;
            t5 = axn * cosEpw;
            t6 = ayn * sinEpw;
            final double epw = (capu - t4 + t3 - currentEpw)
                    / (1.0 - t5 - t6) + currentEpw;

            if (Math.abs(epw - currentEpw) <= EPSILON) {
                converged = true;
            }
            else {
                currentEpw = epw;
            }

        }
        while (i++ < 10 && !converged);

        temp[2] = currentEpw;
        temp[3] = t3;
        temp[4] = t4;
        temp[5] = t5;
        temp[6] = t6;
        temp[7] = sinEpw;
        temp[8] = cosEpw;
    }

    /**
     * Calculates the position and velocity vectors of the satellite. When observations for many
     * ground stations have to be made for one satellite, this method can be used together with the
     * calculateSatPosForGroundStation(..) method. This gives a performance improvement relative to
     * using the all-in-one method getPosition(..).
     *
     * @param date The date for the calculation the position and velocity vectors of the satellite.
     */
    @Override
    public synchronized void calculateSatelliteVectors(final Date date) {
        // Re-initialize, object can contain data from previous calculations
        satPos = new SatPos();

        // Date/time for which the satellite position and velocity are calculated
        julUTC = AbstractSatellite.calcCurrentDaynum(date.getTime()) + 2444238.5;

        // Calculate time since epoch in minutes

        final double tsince = (julUTC - julEpoch) * MINS_PER_DAY;

        // Calculations of satellite position, no ground stations involved here yet
        if (tle.isDeepspace()) {
            calculateSDP4(tsince);
        }
        else {
            calculateSGP4(tsince);
        }

        // Scale position and velocity vectors to km and km/s
        AbstractSatellite.convertSatState(position, velocity);

        satPos.setEclipsed(isEclipsed());
        satPos.setEclipseDepth(eclipseDepth);

        satPos.setTime(date);
    }

    /**
     * Calculates the ground track (sub satellite point) of the satellite, for the already
     * determined position of the satellite.
     *
     * @return satPos The SatPos object in which the ground track of the satellite is stored.
     */
    @Override
    public synchronized SatPos calculateSatelliteGroundTrack() {
        calculateLatLonAltFromGmst(AbstractSatellite.thetaGJD(julUTC), position, this.satPos);

        return this.satPos;
    }

    /**
     * Calculates the position of the satellite from the perspective of a ground station. The
     * position and velocity of the satellite must have been determined before (by
     * calculateSatelliteVectors(..)). The ground track (sub satellite point) is not calculated,
     * this should be done by calculateSatelliteGroundTrack(..).
     *
     * @param gsPos The position of the ground station to perform the calculations for.
     * @return satPos The SatPos object where the position of the satellite is stored, as seen from
     *         a ground station.
     */
    @Override
    public synchronized SatPos calculateSatPosForGroundStation(final GroundStationPosition gsPos) {
        // All angles in rads. Distance in km. Velocity in km/s
        // Calculate satellite Azi, Ele, Range and Range-rate
        calculateObsFromGmst(AbstractSatellite.thetaGJD(julUTC), position, velocity, gsPos, squintVector);

        return this.satPos;
    }

    protected SatPos getSatPos() {
        return satPos;
    }

    /**
     * Determines if the satellite is in sunlight.
     */
    private boolean isEclipsed() {

        final double mjd = julUTC - 2415020.0;
        final double year = 1900.0 + mjd / 365.25;
        final double solTime = (mjd + deltaEt(year) / SECS_PER_DAY) / 36525.0;
        final double solTimeSq = solTime * solTime;

        final double m = radians(
                AbstractSatellite.modulus(358.47583 + AbstractSatellite.modulus(35999.04975 * solTime, 360.0)
                        - (0.000150 + 0.0000033 * solTime) * solTimeSq, 360.0)
                );
        final double l = radians(
                AbstractSatellite.modulus(279.69668 + AbstractSatellite.modulus(36000.76892 * solTime, 360.0)
                        + 0.0003025 * solTimeSq, 360.0)
                );
        final double e = 0.01675104 - (0.0000418 + 0.000000126 * solTime) * solTime;
        final double c = radians(
                (1.919460
                        - (0.004789 + 0.000014 * solTime) * solTime) * Math.sin(m)
                        + (0.020094 - 0.000100 * solTime) * Math.sin(2.0 * m)
                        + 0.000293 * Math.sin(3.0 * m)
                );
        final double o = radians(AbstractSatellite.modulus(259.18 - 1934.142 * solTime, 360.0));
        final double lsa = AbstractSatellite.modulus(l + c - radians(0.00569 - 0.00479 * Math.sin(o)), TWO_PI);
        final double nu = AbstractSatellite.modulus(m + c, TWO_PI);
        final double r = ASTRONOMICAL_UNIT * (1.0000002 * (1.0 - e * e) / (1.0 + e * Math.cos(nu)));
        final double eps =
                radians(
                    23.452294
                            - (0.0130125 + (0.00000164 - 0.000000503 * solTime) * solTime) * solTime
                            + 0.00256 * Math.cos(o)
                    );

        final double rSinLsa = r * Math.sin(lsa);
        final double sunX = r * Math.cos(lsa);
        final double sunY = rSinLsa * Math.cos(eps);
        final double sunZ = rSinLsa * Math.sin(eps);

        /* Calculates satellite's eclipse status and depth */
        final double posX = position.getX();
        final double posY = position.getY();
        final double posZ = position.getZ();
        final double posW = position.getW();

        final double sdEarth = Math.asin(EARTH_RADIUS / posW);
        final double rx = sunX - posX;
        final double ry = sunY - posY;
        final double rz = sunZ - posZ;
        final double rhoW = Math.sqrt(rx * rx + ry * ry + rz * rz);
        final double sdSun = Math.asin(SOLAR_RADIUS / rhoW);

        // earth = -position, so dot(sunVector, earth) = -dot(sunVector, position)
        final double cosDelta = -(sunX * posX + sunY * posY + sunZ * posZ) / (r * posW);
        final double delta = Math.acos(Math.max(-1.0, Math.min(1.0, cosDelta)));
        eclipseDepth = sdEarth - sdSun - delta;

        return sdEarth >= sdSun && eclipseDepth >= 0;
    }

    /**
     * The function Delta_ET has been added to allow calculations on the position of the sun. It
     * provides the difference between UT (approximately the same as UTC) and ET (now referred to as
     * TDT) This function is based on a least squares fit of data from 1950 to 1991 and will need to
     * be updated periodically.
     *
     * Values determined using data from 1950-1991 in the 1990 Astronomical Almanac. See
     * DELTA_ET.WQ1 for details.
     */
    private double deltaEt(final double year) {

        return 26.465 + 0.747622 * (year - 1950) + 1.886913 * Math.sin(TWO_PI * (year - 1975) / 33);
    }

    /**
     * Returns angle in radians from argument in degrees.
     */
    private double radians(final double degrees) {
        return degrees * DEG2RAD;
    }

    protected void calculatePhase(final double xlt, final double xnode, final double omgadf) {
        if (satPos == null) {
            return;
        }
        /* Phase in radians */
        double phaseValue = xlt - xnode - omgadf + TWO_PI;

        if (phaseValue < 0.0) {
            phaseValue += TWO_PI;
        }

        satPos.setPhase(AbstractSatellite.mod2PI(phaseValue));
    }

    protected void calculatePositionAndVelocity(final double rk,
            final double uk, final double xnodek, final double xinck, final double rdotk, final double rfdotk) {
        /* Orientation vectors */
        final double sinuk = Math.sin(uk);
        final double cosuk = Math.cos(uk);
        final double sinik = Math.sin(xinck);
        final double cosik = Math.cos(xinck);
        final double sinnok = Math.sin(xnodek);
        final double cosnok = Math.cos(xnodek);
        final double xmx = -sinnok * cosik;
        final double xmy = cosnok * cosik;
        final double ux = xmx * sinuk + cosnok * cosuk;
        final double uy = xmy * sinuk + sinnok * cosuk;
        final double uz = sinik * sinuk;
        final double vx = xmx * cosuk - cosnok * sinuk;
        final double vy = xmy * cosuk - sinnok * sinuk;
        final double vz = sinik * cosuk;

        /* Position and velocity */
        position.setXYZ(rk * ux, rk * uy, rk * uz);
        velocity.setX(rdotk * ux + rfdotk * vx);
        velocity.setY(rdotk * uy + rfdotk * vy);
        velocity.setZ(rdotk * uz + rfdotk * vz);
    }

    protected static double invert(final double value) {
        return 1.0 / value;
    }

    /**
     * @return the eclipseDepth
     */
    public final double getEclipseDepth() {
        return eclipseDepth;
    }
}
