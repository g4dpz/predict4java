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

/**
 * The location of the Satellite Grund Station.
 *
 * @author Dave Johnson, G4DPZ
 */
public class GroundStationPosition {
    private static final double DEG2RAD = 1.745329251994330E-2;
    private static final double EARTH_RADIUS_KM = 6.378137E3;
    private static final double FLATTENING_FACTOR = 3.35281066474748E-3;
    private static final double ONE_MINUS_FLATTENING_SQ =
            (1.0 - FLATTENING_FACTOR) * (1.0 - FLATTENING_FACTOR);

    private double latitude;
    private double longitude;
    private double heightAMSL;
    private double theta;
    private final int[] horizonElevations = new int[36];
    private String name;

    // Precomputed geodetic constants derived from immutable latitude, longitude, and heightAMSL
    private final double sinLat;
    private final double cosLat;
    private final double longitudeRad;
    private final double achcp;
    private final double obsPosZ;

    /**
     * @param latitude the latitue of the ground station in degrees, North: positive
     * @param longitude the longitude of the ground station in degrees, East: positive
     * @param heightAMSL the height of te ground station above mean sea level, in metres
     */
    public GroundStationPosition(final double latitude, final double longitude,
            final double heightAMSL) {
        this(latitude, longitude, heightAMSL, "");
    }

    /**
     * @param latitude the latitue of the ground station in degrees, North: positive
     * @param longitude the longitude of the ground station in degrees, East: positive
     * @param heightAMSL the height of te ground station above mean sea level, in metres
     */
    public GroundStationPosition(final double latitude, final double longitude,
            final double heightAMSL, final String name) {
        this.latitude = latitude;
        this.longitude = longitude;
        this.heightAMSL = heightAMSL;
        this.name = name;

        final double latRad = DEG2RAD * latitude;
        this.sinLat = Math.sin(latRad);
        this.cosLat = Math.cos(latRad);
        this.longitudeRad = DEG2RAD * longitude;
        final double sinLatSq = this.sinLat * this.sinLat;
        final double c = 1.0 / Math.sqrt(1.0 + FLATTENING_FACTOR * (FLATTENING_FACTOR - 2.0) * sinLatSq);
        final double sq = ONE_MINUS_FLATTENING_SQ * c;
        final double heightKm = heightAMSL / 1000.0;
        this.achcp = (EARTH_RADIUS_KM * c + heightKm) * this.cosLat;
        this.obsPosZ = (EARTH_RADIUS_KM * sq + heightKm) * this.sinLat;
    }

    /**
     * Default constructor.
     */
    public GroundStationPosition() {
        this.sinLat = 0.0;
        this.cosLat = 1.0;
        this.longitudeRad = 0.0;
        this.achcp = EARTH_RADIUS_KM;
        this.obsPosZ = 0.0;
    }

    /**
     * @return latitude
     */
    public double getLatitude() {
        return latitude;
    }

    /**
     * @return longitude
     */
    public double getLongitude() {
        return longitude;
    }

    /**
     * @return elevation
     */
    public double getHeightAMSL() {
        return heightAMSL;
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
     * @return a copy of the horizonElevations array
     */
    public final int[] getHorizonElevations() {
        return horizonElevations.clone();
    }

    /**
     * Gets the horizon elevation for a single 10-degree azimuth sector without cloning the array.
     *
     * @param sector sector index in the range [0, 35]
     * @return the horizon elevation in degrees for the sector
     */
    public final int getHorizonElevation(final int sector) {
        return horizonElevations[sector];
    }

    final double getSinLat() {
        return sinLat;
    }

    final double getCosLat() {
        return cosLat;
    }

    final double getLongitudeRad() {
        return longitudeRad;
    }

    final double getAchcp() {
        return achcp;
    }

    final double getObsPosZ() {
        return obsPosZ;
    }

    /**
     * The horizonElevations to set.
     *
     * @throws IllegalArgumentException the input arguments were incorrect
     */
    public final void setHorizonElevations(final int[] theHorizonElevations)
            throws IllegalArgumentException {

        if (36 != theHorizonElevations.length) {
            throw new IllegalArgumentException(
                    "Expected 36 Horizon Elevations, got: " + theHorizonElevations.length);
        }

        System.arraycopy(theHorizonElevations, 0, this.horizonElevations, 0, theHorizonElevations.length);
    }

    /**
     * Gets the name of the ground station.
     *
     * @return the ground station name
     */
    public String getName() {
        // TODO Auto-generated method stub
        return name;
    }

}
