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

import java.text.NumberFormat;
import java.util.Date;

/**
 *
 * @author Dave Johnson, G4DPZ
 *
 */
public class SatPos {
    private static final String NL = "\n";
    private static final String DEG_CR = " deg.\n";

    /* WGS 84 Earth radius km */
    private static final double EARTH_RADIUS = 6.378137E3;
    private static final double R0 = 6378.16;
    private static final double TWO_PI = Math.PI * 2.0;
    private static final double RAD_TO_DEG = 360.0 / TWO_PI;
    private static final double DEG_STEP_RAD = TWO_PI / 360.0;

    // the internal representation will be in radians
    private double azimuth;
    private double elevation;
    private double latitude;
    private double longitude;

    private Date time;
    private double range;
    private double rangeRate;
    private double phase;
    private double altitude;
    private double theta;

    private double eclipseDepth;
    private boolean eclipsed;

    private boolean aboveHorizon;


    /**
     * Default constructor.
     */
    public SatPos() {

    }

    /**
     * Constructs a Satellite Position.
     *
     * @param azimuth the Azimuth
     * @param elevation the Elevation
     * @param theTime the Time
     */
    public SatPos(final double azimuth, final double elevation, final Date theTime) {
        this.azimuth = azimuth;
        this.elevation = elevation;
        this.time = new Date();
        this.time.setTime(theTime.getTime());
    }

    /**
     * @return the azimuth
     */
    public double getAzimuth() {
        return azimuth;
    }

    /**
     * @return the elevation
     */
    public double getElevation() {
        return elevation;
    }

    /**
     * @return time for the SatPos
     */
    public Date getTime() {
        return new Date(time.getTime());
    }

    /**
     * @return the range
     */
    public final double getRange() {
        return range;
    }

    /**
     * @param range the range to set
     */
    public final void setRange(final double range) {
        this.range = range;
    }

    /**
     * @return the rangeRate
     */
    public final double getRangeRate() {
        return rangeRate;
    }

    /**
     * @param rangeRate the rangeRate to set
     */
    public final void setRangeRate(final double rangeRate) {
        this.rangeRate = rangeRate;
    }

    /**
     * @return the phase
     */
    public final double getPhase() {
        return phase;
    }

    /**
     * @param phase the phase to set
     */
    public final void setPhase(final double phase) {
        this.phase = phase;
    }

    /**
     * @return the latitude
     */
    public final double getLatitude() {
        return latitude;
    }

    /**
     * @param latitude the latitude to set
     */
    public final void setLatitude(final double latitude) {
        this.latitude = latitude;
    }

    /**
     * @return the longitude
     */
    public final double getLongitude() {
        return longitude;
    }

    /**
     * @param longitude the longitude to set
     */
    public final void setLongitude(final double longitude) {
        this.longitude = longitude;
    }

    /**
     * @return the altitude
     */
    public final double getAltitude() {
        return altitude;
    }

    /**
     * @param altitude the altitude to set
     */
    public final void setAltitude(final double altitude) {
        this.altitude = altitude;
    }

    /**
     * @return the theta
     */
    public final double getTheta() {
        return theta;
    }

    /**
     * @param theta the theta to set
     */
    public final void setTheta(final double theta) {
        this.theta = theta;
    }

    /**
     * @param azimuth the azimuth to set
     */
    public final void setAzimuth(final double azimuth) {
        this.azimuth = azimuth;
    }

    /**
     * @param elevation the elevation to set
     */
    public final void setElevation(final double elevation) {
        this.elevation = elevation;
    }

    /**
     * @param time the time to set
     */
    public final void setTime(final Date time) {
        this.time = new Date(time.getTime());
    }

    /**
     * @return the aboveHorizon
     */
    public final boolean isAboveHorizon() {
        return aboveHorizon;
    }

    /**
     * @param aboveHorizon the aboveHorizon to set
     */
    public final void setAboveHorizon(final boolean aboveHorizon) {
        this.aboveHorizon = aboveHorizon;
    }

    /**
     * @return the eclipseDepth
     */
    protected final double getEclipseDepth() {
        return eclipseDepth;
    }

    /**
     * @param eclipseDepth the eclipseDepth to set
     */
    protected final void setEclipseDepth(final double eclipseDepth) {
        this.eclipseDepth = eclipseDepth;
    }

    /**
     * @return the eclipsed
     */
    protected final boolean isEclipsed() {
        return eclipsed;
    }

    /**
     * @param eclipsed the eclipsed to set
     */
    protected final void setEclipsed(final boolean eclipsed) {
        this.eclipsed = eclipsed;
    }

    /**
     * @return a pretty printed version of the Satellite Position
     */
    @Override
    public String toString() {
        return "Azimuth:    " + azimuth / (Math.PI * 2.0) * 360 + DEG_CR
                + "Elevation:  " + elevation / (Math.PI * 2.0) * 360 + DEG_CR
                + "Latitude:   " + latitude / (Math.PI * 2.0) * 360 + DEG_CR
                + "Longitude:  " + longitude / (Math.PI * 2.0) * 360 + DEG_CR

                + "Date:       " + time + NL
                + "Range:        " + range + " km.\n"
                + "Range rate:   " + rangeRate + " m/S.\n"
                + "Phase:        " + phase + " /(256)\n"
                + "Altitude:     " + altitude + " km\n"
                + "Theta:        " + theta + " rad/sec\n"
                + "Eclipsed:     " + eclipsed + NL
                + "Eclipse depth:" + eclipseDepth + " radians\n";
    }

    /**
     * Returns a short string representation of the satellite position.
     * Includes elevation, azimuth, latitude, longitude, and range with formatted numbers.
     *
     * @return formatted string with key position parameters
     */
    public String toShortString() {
        final NumberFormat numberFormat = NumberFormat.getNumberInstance();
        final StringBuilder sb = new StringBuilder(128);

        numberFormat.setMaximumFractionDigits(0);
        sb.append("Elevation: ").append(numberFormat.format(elevation * RAD_TO_DEG)).append(DEG_CR)
                .append("Azimuth: ").append(numberFormat.format(azimuth * RAD_TO_DEG)).append(DEG_CR);

        numberFormat.setMaximumFractionDigits(2);
        sb.append("Latitude: ").append(numberFormat.format(latitude * RAD_TO_DEG)).append(DEG_CR)
                .append("Longitude: ").append(numberFormat.format(longitude * RAD_TO_DEG)).append(DEG_CR);

        numberFormat.setMaximumFractionDigits(0);
        sb.append("Range: ").append(numberFormat.format(range)).append(" Km");

        return sb.toString();
    }

    /**
     * Copies all position data from another SatPos object to this one.
     *
     * @param other the SatPos object to copy from
     */
    public void copy(final SatPos other) {

        aboveHorizon = other.aboveHorizon;
        altitude = other.altitude;
        azimuth = other.azimuth;
        elevation = other.elevation;
        latitude = other.latitude;
        longitude = other.longitude;
        phase = other.phase;
        range = other.range;
        rangeRate = other.rangeRate;
        theta = other.theta;
        time = other.time;
        eclipseDepth = other.eclipseDepth;
        eclipsed = other.eclipsed;
    }

    /*
     * Gets the range circle as an array of integers representing pairs of latitude and longitude.
     */
    /**
     * Calculates the range circle (footprint) of the satellite on Earth's surface.
     * Returns an array of latitude/longitude points forming a circle at the satellite's range.
     *
     * @return 2D array of [latitude, longitude] points in radians defining the range circle
     */
    public final double[][] getRangeCircle() {

        return calculateRangeCirclePoints(this);

    }

    private static double normalizeLongitudeRad(double rangelong) {
        while (rangelong < 0.0) {
            rangelong += TWO_PI;
        }
        while (rangelong > TWO_PI) {
            rangelong -= TWO_PI;
        }
        return rangelong;
    }

    /**
     * Calculates the footprint range circle points for the satellite.
     * Internal helper method that computes latitude/longitude pairs forming the satellite's 
     * visibility circle on Earth's surface.
     *
     * @param pos the satellite position containing altitude and coordinates
     * @return 2D array of [latitude, longitude] pairs in degrees defining the range circle
     */
    private static double[][] calculateRangeCirclePoints(final SatPos pos) {

        final int dia = (int)(12756.33 * Math.acos(EARTH_RADIUS / (EARTH_RADIUS + pos.altitude)));

        final double latitude = pos.latitude;
        final double longitude = pos.longitude;
        final double beta = (0.5 * dia) / R0;
        final double[][] result = new double[360][2];

        final double sinLat = Math.sin(latitude);
        final double cosLat = Math.cos(latitude);
        final double sinBeta = Math.sin(beta);
        final double cosBeta = Math.cos(beta);
        final double sinLatCosBeta = sinLat * cosBeta;
        final double sinBetaCosLat = sinBeta * cosLat;
        final boolean overPole = beta > ((Math.PI / 2.0) - latitude);
        final double normalizedLonDeg = normalizeLongitudeRad(longitude) * RAD_TO_DEG;
        final double overPoleLonDeg = normalizeLongitudeRad(longitude + Math.PI) * RAD_TO_DEG;

        // Azimuth 0 deg (cos(0) = 1)
        {
            final double rangelat0 = Math.asin(sinLatCosBeta + sinBetaCosLat);
            final double rangelong0Deg;
            if (overPole) {
                rangelong0Deg = overPoleLonDeg;
            }
            else {
                final double ratio = (cosBeta - sinLat * Math.sin(rangelat0)) / (cosLat * Math.cos(rangelat0));
                if (Math.abs(ratio) > 1.0) {
                    rangelong0Deg = normalizedLonDeg;
                }
                else {
                    rangelong0Deg = normalizeLongitudeRad(longitude - Math.acos(ratio)) * RAD_TO_DEG;
                }
            }
            result[0][0] = rangelat0 * RAD_TO_DEG;
            result[0][1] = rangelong0Deg;
        }

        // Azimuth 180 deg (cos(pi) = -1)
        {
            final double rangelat180 = Math.asin(sinLatCosBeta - sinBetaCosLat);
            final double rangelong180Deg;
            if (overPole) {
                rangelong180Deg = overPoleLonDeg;
            }
            else {
                final double ratio = (cosBeta - sinLat * Math.sin(rangelat180)) / (cosLat * Math.cos(rangelat180));
                if (Math.abs(ratio) > 1.0) {
                    rangelong180Deg = normalizedLonDeg;
                }
                else {
                    rangelong180Deg = normalizeLongitudeRad(longitude - Math.acos(ratio)) * RAD_TO_DEG;
                }
            }
            result[180][0] = rangelat180 * RAD_TO_DEG;
            result[180][1] = rangelong180Deg;
        }

        // Symmetric azimuth pairs (azi and 360 - azi share cos(azimuth), rangelat, and |deltaLon|)
        for (int azi = 1; azi < 180; azi++) {
            final double cosAzi = Math.cos(azi * DEG_STEP_RAD);
            final double rangelat = Math.asin(sinLatCosBeta + cosAzi * sinBetaCosLat);
            final double rangelatDeg = rangelat * RAD_TO_DEG;
            final double ratio = (cosBeta - sinLat * Math.sin(rangelat)) / (cosLat * Math.cos(rangelat));

            final int symAzi = 360 - azi;
            result[azi][0] = rangelatDeg;
            result[symAzi][0] = rangelatDeg;

            if (Math.abs(ratio) > 1.0) {
                result[azi][1] = normalizedLonDeg;
                result[symAzi][1] = normalizedLonDeg;
            }
            else {
                final double deltaLon = Math.acos(ratio);
                result[azi][1] = normalizeLongitudeRad(longitude - deltaLon) * RAD_TO_DEG;
                result[symAzi][1] = normalizeLongitudeRad(longitude + deltaLon) * RAD_TO_DEG;
            }
        }

        return result;
    }

}
