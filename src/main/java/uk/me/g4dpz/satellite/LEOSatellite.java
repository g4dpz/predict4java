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
 *
 * @author Dave Johnson, G4DPZ
 *
 */
public class LEOSatellite extends AbstractSatellite {

    private static final long serialVersionUID = 1206152575764077691L;
    private double aodp;
    private double aycof;
    private double c1;
    private double c4;
    private double c5;
    private double cosio;
    private double d2;
    private double d3;
    private double d4;
    private double delmo;
    private double omgcof;
    private double eta;
    private double omgdot;
    private double sinio;
    private double xnodp;
    private double sinmo;
    private double t2cof;
    private double t3cof;
    private double t4cof;
    private double t5cof;
    private double x1mth2;
    private double x3thm1;
    private double x7thm1;
    private double xmcof;
    private double xmdot;
    private double xnodcf;
    private double xnodot;
    private double xlcof;

    private boolean sgp4Init;
    private boolean sgp4Simple;

    /**
     * Creates a Low Earth Orbit Satellite.
     *
     * @param tle the three line elements
     */
    public LEOSatellite(final TLE tle) {
        super(tle);
        sgp4Init();
    }

    @Override
    protected void calculateSGP4(final double tsince) {

        /* Initialization */
        if (!sgp4Init) {
            sgp4Init();
        }

        final TLE tle = getTLE();

        /* Update for secular gravity and atmospheric drag. */
        final double xmdf = tle.getXmo() + xmdot * tsince;
        final double omgadf = tle.getOmegao() + omgdot * tsince;
        final double xnoddf = tle.getXnodeo() + xnodot * tsince;
        double omega = omgadf;
        double xmp = xmdf;
        final double tsq = tsince * tsince;
        final double xnode = xnoddf + xnodcf * tsq;
        final double bstar = tle.getBstar();
        double tempa = 1.0 - c1 * tsince;
        double tempe = bstar * c4 * tsince;
        double templ = t2cof * tsq;

        if (!sgp4Simple) {
            final double delomg = omgcof * tsince;
            final double onePlusEtaCos = 1.0 + eta * Math.cos(xmdf);
            final double delm = xmcof * (onePlusEtaCos * onePlusEtaCos * onePlusEtaCos - delmo);
            final double temp0 = delomg + delm;
            xmp = xmdf + temp0;
            omega = omgadf - temp0;
            final double tcube = tsq * tsince;
            final double tfour = tsince * tcube;
            tempa = tempa - d2 * tsq - d3 * tcube - d4 * tfour;
            tempe = tempe + bstar * c5 * (Math.sin(xmp) - sinmo);
            templ = templ + t3cof * tcube + tfour * (t4cof + tsince * t5cof);
        }

        final double a = aodp * tempa * tempa;
        final double eo = tle.getEo();
        final double e = eo - tempe;
        final double xl = xmp + omega + xnode + xnodp * templ;
        final double betaSq = 1.0 - e * e;
        final double sqrtA = Math.sqrt(a);
        final double xn = XKE / (a * sqrtA);

        /* Long period periodics */
        final double axn = e * Math.cos(omega);
        final double invABetaSq = 1.0 / (a * betaSq);
        final double xll = invABetaSq * xlcof * axn;
        final double aynl = invABetaSq * aycof;
        final double xlt = xl + xll;
        final double ayn = e * Math.sin(omega) + aynl;

        /* Solve Kepler's Equation without heap-allocating a scratch array */
        final double capu = AbstractSatellite.mod2PI(xlt - xnode);
        double currentEpw = capu;
        double sinEpw;
        double cosEpw;
        double t3;
        double t4;
        double t5;
        double t6;
        boolean converged = false;
        int i = 0;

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

        calculatePositionAndVelocity(t5 + t6, t3 - t4, sinEpw, cosEpw, xnode, a, sqrtA, xn, axn, ayn, tle.getXincl());

        calculatePhase(xlt, xnode, omgadf);
    }

    private void calculatePositionAndVelocity(final double ecose, final double esine,
            final double sinEpw, final double cosEpw, final double xnode, final double a,
            final double sqrtA, final double xn, final double axn, final double ayn,
            final double xincl) {
        final double elsq = axn * axn + ayn * ayn;
        final double oneMinusElsq = 1.0 - elsq;
        final double pl = a * oneMinusElsq;
        final double r = a * (1.0 - ecose);
        final double invR = 1.0 / r;
        final double betal = Math.sqrt(oneMinusElsq);
        final double rdot = XKE * sqrtA * esine * invR;
        final double rfdot = XKE * sqrtA * betal * invR;
        final double aOverR = a * invR;
        final double invOnePlusBetal = 1.0 / (1.0 + betal);
        final double esineFactor = esine * invOnePlusBetal;
        final double cosu = aOverR * (cosEpw - axn + ayn * esineFactor);
        final double sinu = aOverR * (sinEpw - ayn - axn * esineFactor);
        final double u = Math.atan2(sinu, cosu);
        final double sin2u = 2.0 * sinu * cosu;
        final double cos2u = 2.0 * cosu * cosu - 1.0;
        final double invPl = 1.0 / pl;
        final double temp1 = CK2 * invPl;
        final double temp2 = temp1 * invPl;

        /* Update for short periodics */
        final double rk = r * (1.0 - 1.5 * temp2 * betal * x3thm1) + 0.5 * temp1
                * x1mth2 * cos2u;
        final double uk = u - 0.25 * temp2 * x7thm1 * sin2u;
        final double xnodek = xnode + 1.5 * temp2 * cosio * sin2u;
        final double xinck = xincl + 1.5 * temp2
                * cosio * sinio * cos2u;
        final double rdotk = rdot - xn * temp1 * x1mth2 * sin2u;
        final double rfdotk = rfdot + xn * temp1
                * (x1mth2 * cos2u + 1.5 * x3thm1);

        super.calculatePositionAndVelocity(rk, uk, xnodek, xinck, rdotk, rfdotk);
    }

    /**
     *
     */
    private void sgp4Init() {

        /* Recover original mean motion (xnodp) and */
        /* semimajor axis (aodp) from input elements. */

        final TLE tle = getTLE();
        final double xno = tle.getXno();
        final double xincl = tle.getXincl();
        final double cbrtA1 = Math.cbrt(XKE / xno);
        final double a1 = cbrtA1 * cbrtA1;
        cosio = Math.cos(xincl);
        final double theta2 = cosio * cosio;
        x3thm1 = 3.0 * theta2 - 1.0;
        final double eo = tle.getEo();
        final double eosq = eo * eo;
        final double betao2 = 1.0 - eosq;
        final double betao = Math.sqrt(betao2);
        final double del1 = 1.5 * CK2 * x3thm1 / (a1 * a1 * betao * betao2);
        final double ao = a1
                * (1.0 - del1
                        * (0.5 * TWO_THIRDS + del1
                                * (1.0 + 134.0 / 81.0 * del1)));
        final double delo = 1.5 * CK2 * x3thm1 / (ao * ao * betao * betao2);
        xnodp = xno / (1.0 + delo);
        aodp = ao / (1.0 - delo);

        /* For perigee less than 220 kilometers, the "simple" */
        /* flag is set and the equations are truncated to linear */
        /* variation in sqrt a and quadratic variation in mean */
        /* anomaly. Also, the c3 term, the delta omega term, and */
        /* the delta m term are dropped. */

        sgp4Simple = (aodp * (1.0 - eo)) < (220 / EARTH_RADIUS_KM + 1.0);

        /* For perigees below 156 km, the */
        /* values of S and QOMS2T are altered. */
        setPerigee((aodp * (1.0 - eo) - 1.0) * EARTH_RADIUS_KM);

        checkPerigee();

        final double pinvsq = 1.0 / (aodp * aodp * betao2 * betao2);
        final double tsi = 1.0 / (aodp - getS4());
        eta = aodp * eo * tsi;
        final double etasq = eta * eta;
        final double eeta = eo * eta;
        final double psisq = Math.abs(1.0 - etasq);
        final double tsi2 = tsi * tsi;
        final double coef = getQoms24() * tsi2 * tsi2;
        final double coef1 = coef / (psisq * psisq * psisq * Math.sqrt(psisq));
        final double bstar = tle.getBstar();
        final double c2 = coef1
                * xnodp
                * (aodp * (1.0 + 1.5 * etasq + eeta * (4.0 + etasq)) + 0.75
                        * CK2 * tsi / psisq * x3thm1
                        * (8.0 + 3.0 * etasq * (8.0 + etasq)));
        c1 = bstar * c2;
        sinio = Math.sin(xincl);
        final double a3ovk2 = -J3_HARMONIC / CK2;
        final double c3 = coef * tsi * a3ovk2 * xnodp * sinio
                / eo;
        x1mth2 = 1.0 - theta2;

        final double omegao = tle.getOmegao();

        c4 = 2
                * xnodp
                * coef1
                * aodp
                * betao2
                * (eta * (2.0 + 0.5 * etasq) + eo
                        * (0.5 + 2 * etasq) - 2
                        * CK2
                        * tsi
                        / (aodp * psisq)
                        * (-3
                                * x3thm1
                                * (1.0 - 2 * eeta + etasq
                                        * (1.5 - 0.5 * eeta)) + 0.75
                                * x1mth2
                                * (2.0 * etasq - eeta * (1.0 + etasq))
                                * Math.cos(2.0 * omegao
                                        )));

        c5 = 2.0 * coef1 * aodp * betao2
                * (1.0 + 2.75 * (etasq + eeta) + eeta * etasq);

        final double theta4 = theta2 * theta2;
        final double temp1 = 3.0 * CK2 * pinvsq * xnodp;
        final double temp2 = temp1 * CK2 * pinvsq;
        final double temp3 = 1.25 * CK4 * pinvsq * pinvsq * xnodp;
        xmdot = xnodp + 0.5 * temp1 * betao * x3thm1 + 0.0625 * temp2
                * betao * (13.0 - 78.0 * theta2 + 137.0 * theta4);
        final double x1m5th = 1.0 - 5.0 * theta2;
        omgdot = -0.5 * temp1 * x1m5th + 0.0625 * temp2
                * (7.0 - 114.0 * theta2 + 395.0 * theta4) + temp3
                * (3.0 - 36.0 * theta2 + 49.0 * theta4);
        final double xhdot1 = -temp1 * cosio;
        xnodot = xhdot1
                + (0.5 * temp2 * (4.0 - 19.0 * theta2) + 2.0 * temp3
                        * (3.0 - 7.0 * theta2)) * cosio;
        omgcof = bstar * c3
                * Math.cos(omegao);
        xmcof = -TWO_THIRDS * coef * bstar / eeta;
        xnodcf = 3.5 * betao2 * xhdot1 * c1;
        t2cof = 1.5 * c1;
        xlcof = 0.125 * a3ovk2 * sinio * (3.0 + 5 * cosio) / (1.0 + cosio);
        aycof = 0.25 * a3ovk2 * sinio;
        final double xmo = tle.getXmo();
        final double onePlusEtaCosMo = 1.0 + eta * Math.cos(xmo);
        delmo = onePlusEtaCosMo * onePlusEtaCosMo * onePlusEtaCosMo;
        sinmo = Math.sin(xmo);
        x7thm1 = 7.0 * theta2 - 1;

        if (!sgp4Simple) {
            final double c1sq = c1 * c1;
            d2 = 4.0 * aodp * tsi * c1sq;
            final double temp = d2 * tsi * c1 / 3.0;
            d3 = (17 * aodp + getS4()) * temp;
            d4 = 0.5 * temp * aodp * tsi * (221 * aodp + 31 * getS4()) * c1;
            t3cof = d2 + 2 * c1sq;
            t4cof = 0.25 * (3.0 * d3 + c1 * (12 * d2 + 10 * c1sq));
            t5cof = 0.2 * (3.0 * d4 + 12 * c1 * d3 + 6 * d2 * d2 + 15 * c1sq
                    * (2.0 * d2 + c1sq));
        }

        sgp4Init = true;
    }
}
