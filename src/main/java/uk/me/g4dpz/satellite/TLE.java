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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * TLE representation to aid SGP4/SDP4 calculations.
 * 
 * <p>This class parses and validates Two Line Element (TLE) data format used for satellite orbital elements.
 * TLE format is the standard way to distribute satellite orbital parameters for tracking calculations.</p>
 * 
 * <h2>TLE Format:</h2>
 * <pre>
 * Line 0: Satellite Name
 * Line 1: [Catalog Number] [Classification] [International Designator] [Epoch] [1st Derivative of Mean Motion] 
 *         [2nd Derivative of Mean Motion] [BSTAR drag term] [Ephemeris type] [Element number] [Checksum]
 * Line 2: [Catalog Number] [Inclination] [Right Ascension of Ascending Node] [Eccentricity] 
 *         [Argument of Perigee] [Mean Anomaly] [Mean Motion] [Revolution number] [Checksum]
 * </pre>
 * 
 * <h2>Usage Example:</h2>
 * <pre>
 * String[] tleData = {
 *     "ISS (ZARYA)",
 *     "1 25544U 98067A   21001.00000000  .00002182  00000-0  40864-4 0  9990", 
 *     "2 25544  51.6461 339.2364 0002829  16.4851 343.6542 15.48919103123456"
 * };
 * 
 * TLE tle = new TLE(tleData);
 * System.out.println("Satellite: " + tle.getName());
 * System.out.println("Inclination: " + tle.getIncl() + " degrees");
 * System.out.println("Mean Motion: " + tle.getMeanmo() + " rev/day");
 * </pre>
 */
public class TLE implements Serializable {

    private static final long serialVersionUID = 716922882884628016L;

    private static final int THREELINES = 3;
    private static final double DEG2RAD = 1.745329251994330E-2;
    private static final double TWO_PI = Math.PI * 2.0;
    private static final double MINS_PERDAY = 1.44E3;
    private static final double XKE = 7.43669161E-2;
    private static final double TWO_THIRDS = 2.0 / 3.0;
    private static final double CK2 = 5.413079E-4;
    
    /** TLE field position constants for optimized parsing */
    private static final int CATNUM_START = 2, CATNUM_END = 7;
    private static final int SETNUM_START = 64, SETNUM_END = 68;
    private static final int YEAR_START = 18, YEAR_END = 20;
    private static final int EPOCH_START = 20, EPOCH_END = 32;
    private static final int DRAG_START = 33, DRAG_END = 43;
    private static final int NDDOT_START = 44, NDDOT_END = 50;
    private static final int NDDOT_EXP_START = 51, NDDOT_EXP_END = 52;
    private static final int BSTAR_START = 53, BSTAR_END = 59;
    private static final int BSTAR_EXP_START = 60, BSTAR_EXP_END = 61;
    
    private static final int INCL_START = 8, INCL_END = 16;
    private static final int RAAN_START = 17, RAAN_END = 25;
    private static final int ECCN_START = 26, ECCN_END = 33;
    private static final int ARGPER_START = 34, ARGPER_END = 42;
    private static final int MEANAN_START = 43, MEANAN_END = 51;
    private static final int MEANMO_START = 52, MEANMO_END = 63;
    private static final int ORBITNUM_START = 63, ORBITNUM_END = 68;
    
    /** Pre-calculated common multipliers */
    private static final double ECCN_MULTIPLIER = 1.0e-07;
    private static final double NDDOT_MULTIPLIER = 1.0e-5;
    private static final double BSTAR_MULTIPLIER = 1.0e-5;
    private static final double[] POW10 = {
        1.0e0, 1.0e1, 1.0e2, 1.0e3, 1.0e4, 1.0e5, 1.0e6, 1.0e7,
        1.0e8, 1.0e9, 1.0e10, 1.0e11, 1.0e12, 1.0e13, 1.0e14, 1.0e15
    };
    private static final long MAX_EXACT_DOUBLE_INT = (1L << 53) - 1L;

    private int catnum;
    private String name;
    private int setnum;
    private int year;
    private double refepoch;
    private double incl;
    private double raan;
    private double eccn;
    private double argper;
    private double meanan;
    private double meanmo;
    private double drag;
    private double nddot6;
    private double bstar;
    private int orbitnum;
    private double epoch;
    private double xndt2o;
    private double xincl;
    private double xnodeo;
    private double eo;
    private double omegao;
    private double xmo;
    private double xno;
    private boolean deepspace;
    private java.util.Date createddate;

    // Constructors

    /**
     * Copy constructor.
     *
     * @param tle
     */
    public TLE(final TLE tle) {
        this.catnum = tle.catnum;
        this.name = tle.name;
        this.setnum = tle.setnum;
        this.year = tle.year;
        this.refepoch = tle.refepoch;
        this.incl = tle.incl;
        this.raan = tle.raan;
        this.eccn = tle.eccn;
        this.argper = tle.argper;
        this.meanan = tle.meanan;
        this.meanmo = tle.meanmo;
        this.drag = tle.drag;
        this.nddot6 = tle.nddot6;
        this.bstar = tle.bstar;
        this.orbitnum = tle.orbitnum;
        this.epoch = tle.epoch;
        this.xndt2o = tle.xndt2o;
        this.xincl = tle.xincl;
        this.xnodeo = tle.xnodeo;
        this.eo = tle.eo;
        this.omegao = tle.omegao;
        this.xmo = tle.xmo;
        this.xno = tle.xno;
        this.deepspace = tle.deepspace;
        this.createddate = tle.createddate;
    }

    /**
     * Constructor that creates a TLE from a three-line string array.
     *
     * @param tle the three line elements (name, line 1, line 2)
     * @throws IllegalArgumentException if the TLE format is invalid
     */
    public TLE(final String[] tle) throws IllegalArgumentException {
        this(tle, false);
    }

    /**
     * Constructor.
     *
     * @param tle the three line elements
     * @throws IllegalArgumentException here was something wrong with the TLE
     */
    public TLE(final String[] tle, final boolean nilStart) throws IllegalArgumentException {

        if (null == tle) {
            throw new IllegalArgumentException("TLE was null");
        }

        if (tle.length != THREELINES) {
            throw new IllegalArgumentException("TLE had " + tle.length
                    + " elements");
        }

        int lineCount = 0;

        for (final String line : tle) {

            testArguments(lineCount, line);

            lineCount++;
        }

        final String rawName = nilStart ? tle[0].substring(2) : tle[0];
        final String line1 = tle[1];
        final String line2 = tle[2];

        catnum = parseIntField(line1, CATNUM_START, CATNUM_END);
        name = rawName.trim();
        setnum = parseIntField(line1, SETNUM_START, SETNUM_END);
        year = parseIntField(line1, YEAR_START, YEAR_END);
        refepoch = parseDoubleField(line1, EPOCH_START, EPOCH_END);
        incl = parseDoubleField(line2, INCL_START, INCL_END);
        raan = parseDoubleField(line2, RAAN_START, RAAN_END);
        eccn = ECCN_MULTIPLIER * parseDoubleField(line2, ECCN_START, ECCN_END);
        argper = parseDoubleField(line2, ARGPER_START, ARGPER_END);
        meanan = parseDoubleField(line2, MEANAN_START, MEANAN_END);
        meanmo = parseDoubleField(line2, MEANMO_START, MEANMO_END);
        drag = parseDoubleField(line1, DRAG_START, DRAG_END);

        double tempnum = NDDOT_MULTIPLIER * parseDoubleField(line1, NDDOT_START, NDDOT_END);
        nddot6 = tempnum / parsePow10Digit(line1, NDDOT_EXP_START, NDDOT_EXP_END);

        tempnum = BSTAR_MULTIPLIER * parseDoubleField(line1, BSTAR_START, BSTAR_END);
        bstar = tempnum / parsePow10Digit(line1, BSTAR_EXP_START, BSTAR_EXP_END);

        orbitnum = parseIntField(line2, ORBITNUM_START, ORBITNUM_END);

        /* reassign the values to those which get used in calculations */
        epoch = (1000.0 * year) + refepoch;

        xndt2o = drag;
        xincl = incl * DEG2RAD;
        xnodeo = raan * DEG2RAD;
        eo = eccn;
        omegao = argper * DEG2RAD;
        xmo = meanan * DEG2RAD;
        xno = meanmo;

        /* Preprocess tle set */

        preProcessTLESet();
    }

    private static int parseIntField(final String s, final int start, final int end) {
        int i = start;
        int j = end;
        while (i < j && s.charAt(i) <= ' ') {
            i++;
        }
        while (j > i && s.charAt(j - 1) <= ' ') {
            j--;
        }
        if (i >= j) {
            return Integer.parseInt(s.substring(start, end).trim());
        }
        boolean negative = false;
        final char first = s.charAt(i);
        if (first == '-') {
            negative = true;
            i++;
        }
        else if (first == '+') {
            i++;
        }
        if (i >= j || j - i > 9) {
            return Integer.parseInt(s.substring(start, end).trim());
        }
        int result = 0;
        for (int k = i; k < j; k++) {
            final int d = s.charAt(k) - '0';
            if (d < 0 || d > 9) {
                return Integer.parseInt(s.substring(start, end).trim());
            }
            result = result * 10 + d;
        }
        return negative ? -result : result;
    }

    private static double parseDoubleField(final String s, final int start, final int end) {
        int i = start;
        int j = end;
        while (i < j && s.charAt(i) <= ' ') {
            i++;
        }
        while (j > i && s.charAt(j - 1) <= ' ') {
            j--;
        }
        if (i >= j) {
            return Double.parseDouble(s.substring(start, end));
        }
        boolean negative = false;
        final char first = s.charAt(i);
        if (first == '-') {
            negative = true;
            i++;
        }
        else if (first == '+') {
            i++;
        }
        long mantissa = 0L;
        int fracDigits = 0;
        boolean seenDot = false;
        boolean seenDigit = false;
        for (int k = i; k < j; k++) {
            final char c = s.charAt(k);
            if (c >= '0' && c <= '9') {
                seenDigit = true;
                final int d = c - '0';
                if (mantissa > (MAX_EXACT_DOUBLE_INT - d) / 10L) {
                    return Double.parseDouble(s.substring(start, end));
                }
                mantissa = mantissa * 10L + d;
                if (seenDot) {
                    fracDigits++;
                }
            }
            else if (c == '.' && !seenDot) {
                seenDot = true;
            }
            else {
                return Double.parseDouble(s.substring(start, end));
            }
        }
        if (!seenDigit || fracDigits >= POW10.length) {
            return Double.parseDouble(s.substring(start, end));
        }
        final double value = fracDigits == 0 ? (double)mantissa : (double)mantissa / POW10[fracDigits];
        return negative ? -value : value;
    }

    private static double parsePow10Digit(final String s, final int start, final int end) {
        if (end - start == 1) {
            final char c = s.charAt(start);
            if (c >= '0' && c <= '9') {
                return POW10[c - '0'];
            }
        }
        return Math.pow(10.0, Double.parseDouble(s.substring(start, end)));
    }

    /**
     *
     */
    private void preProcessTLESet() {
        double temp;
        temp = TWO_PI / MINS_PERDAY / MINS_PERDAY;
        xno = xno * temp * MINS_PERDAY;
        xndt2o *= temp;

        double dd1 = XKE / xno;
        final double cbrtDd1 = Math.cbrt(dd1);
        final double a1 = cbrtDd1 * cbrtDd1;
        final double r1 = Math.cos(xincl);
        dd1 = 1.0 - eo * eo;
        temp = CK2 * 1.5f * (r1 * r1 * 3.0 - 1.0)
                / (dd1 * Math.sqrt(dd1));
        final double del1 = temp / (a1 * a1);
        final double ao = a1
                * (1.0 - del1
                        * (TWO_THIRDS * .5 + del1
                                * (del1 * 1.654320987654321 + 1.0)));
        final double delo = temp / (ao * ao);
        final double xnodp = xno / (delo + 1.0);

        /* Select a deep-space/near-earth ephemeris */

        deepspace = TWO_PI / xnodp / MINS_PERDAY >= 0.15625;
    }

    /**
     * @param lineCount the current line
     * @param line the line under test
     * @throws IllegalArgumentException there was a problem with the data
     */
    private void testArguments(final int lineCount, final String line)
            throws IllegalArgumentException {
        if (null == line) {
            throw new IllegalArgumentException(
                    createIllegalArgumentMessage(lineCount, "was null"));
        }

        if (0 == line.length()) {
            throw new IllegalArgumentException(
                    createIllegalArgumentMessage(lineCount, "was zero length"));
        }
    }

    /**
     * Default constructor cannot be invoked.
     */
    @SuppressWarnings("unused")
    private TLE() {
    }

    /**
     * @return the catalog number
     */
    public int getCatnum() {
        return this.catnum;
    }

    /**
     * @return the name
     */
    public String getName() {
        return this.name;
    }

    /**
     * @return the element set number
     */
    public int getSetnum() {
        return this.setnum;
    }

    /**
     * @return the year part of the date of the elements
     */
    public int getYear() {
        return this.year;
    }

    /**
     * @return the reference epoch of the elements
     */
    public double getRefepoch() {
        return this.refepoch;
    }

    /**
     * Gets the orbital inclination angle.
     *
     * @return the inclination of the satellite orbit in degrees (0-180°)
     */
    public double getIncl() {
        return this.incl;
    }

    /**
     * Gets the Right Ascension of the Ascending Node.
     *
     * @return the Right Ascension of the Ascending Node of the orbit in degrees (0-360°)
     */
    public double getRaan() {
        return this.raan;
    }

    /**
     * Gets the orbital eccentricity.
     *
     * @return the eccentricity of the orbit (0.0 for circular, less than 1.0 for elliptical)
     */
    public double getEccn() {
        return this.eccn;
    }

    /**
     * Gets the argument of perigee.
     *
     * @return the argument of perigee of the orbit in degrees (0-360°)
     */
    public double getArgper() {
        return this.argper;
    }

    /**
     * Gets the mean anomaly at epoch.
     *
     * @return the mean anomaly of the orbit at epoch time in degrees (0-360°)
     */
    public double getMeanan() {
        return this.meanan;
    }

    /**
     * Gets the mean motion (orbital frequency).
     *
     * @return the mean motion of the satellite in revolutions per day
     */
    public double getMeanmo() {
        return this.meanmo;
    }

    /**
     * Gets the atmospheric drag coefficient.
     *
     * @return the first derivative of mean motion (drag factor) in revolutions per day squared
     */
    public double getDrag() {
        return this.drag;
    }

    /**
     * Gets the second derivative of mean motion.
     *
     * @return the second derivative of mean motion divided by 6, used for long-term orbital predictions
     */
    public double getNddot6() {
        return this.nddot6;
    }

    /**
     * Gets the BSTAR drag coefficient.
     *
     * @return the BSTAR drag term used in SGP4/SDP4 atmospheric drag modeling
     */
    public double getBstar() {
        return this.bstar;
    }

    /**
     * Gets the orbit number at epoch.
     *
     * @return the orbit/revolution number at the TLE epoch time
     */
    public int getOrbitnum() {
        return this.orbitnum;
    }

    /**
     * Determines if this satellite requires deep space orbital calculations.
     *
     * @return true if this is a deep space satellite (orbital period > 225 minutes), false for LEO
     */
    public boolean isDeepspace() {
        return deepspace;
    }

    /**
     * @return Eo
     */
    public double getEo() {
        return eo;
    }

    /**
     * @return Epoch
     */
    public double getEpoch() {
        return epoch;
    }

    /**
     * @return Omegao
     */
    public double getOmegao() {
        return omegao;
    }

    /**
     * @return Xincl
     */
    public double getXincl() {
        return xincl;
    }

    /**
     * @return Xmo
     */
    public double getXmo() {
        return xmo;
    }

    /**
     * @return Xndt2o
     */
    public double getXndt2o() {
        return xndt2o;
    }

    /**
     * @return Xno
     */
    public double getXno() {
        return xno;
    }

    /**
     * @return Xnodeo
     */
    public double getXnodeo() {
        return xnodeo;
    }

    /**
     * @return the createddate
     */
    public Date getCreateddate() {
        return new Date(createddate.getTime());
    }

    /**
     * @param createddate the createddate to set
     */
    public void setCreateddate(final Date createddate) {
        this.createddate = new Date(createddate.getTime());
    }

    /**
     * @param lineCount the line count
     * @param problem the problem
     * @return the description
     */
    private String createIllegalArgumentMessage(final int lineCount, final String problem) {
        // Use StringBuilder for better performance in string concatenation
        return new StringBuilder("TLE line[")
            .append(lineCount)
            .append("] ")
            .append(problem)
            .toString();
    }

    /**
     * Imports satellites from an input stream containing TLE data.
     * Reads three-line groups (name, line 1, line 2) and creates TLE objects.
     *
     * @param fileIS the input stream containing TLE data
     * @return list of TLE objects parsed from the stream
     * @throws IOException if there's an error reading the stream
     */
    public static List<TLE> importSat(final InputStream fileIS) throws IOException {

        final List<TLE> importedSats = new ArrayList<TLE>();

        final BufferedReader buf = new BufferedReader(new InputStreamReader(fileIS, "UTF-8"));
        String readString;

        int j = 0;

        final String[] lines = new String[3];

        while ((readString = buf.readLine()) != null) {

            switch (j) {
                case 0:
                case 1:
                    lines[j] = readString;
                    j++;
                    break;
                case 2:
                    lines[j] = readString;
                    j = 0;
                    importedSats.add(new TLE(lines));
                    break;
                default:
                    break;
            }
        }

        return importedSats;
    }

    @Override
    public String toString() {
        return name;
    }

}
