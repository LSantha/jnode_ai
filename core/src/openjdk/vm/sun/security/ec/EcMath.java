/*
 * JNode implementation of the elliptic-curve arithmetic used by the SunEC
 * native replacements.  Uses BigInteger and affine coordinates; this is not
 * a performance-critical path (TLS handshakes only).
 */
package sun.security.ec;

import java.io.IOException;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.security.spec.ECFieldFp;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.util.Enumeration;

import sun.security.util.ECUtil;

final class EcMath {
    private EcMath() { }

    static ECParameterSpec getParams(byte[] encodedParams)
            throws GeneralSecurityException {
        try {
            ECParameterSpec params = ECUtil.getECParameterSpec(null, encodedParams);
            if (params == null) {
                throw new GeneralSecurityException("Unsupported EC parameters");
            }
            return params;
        } catch (IOException e) {
            throw new GeneralSecurityException("Invalid EC parameters", e);
        }
    }

    static ECPoint decodePoint(byte[] w, ECParameterSpec params)
            throws GeneralSecurityException {
        try {
            return ECUtil.decodePoint(w, params.getCurve());
        } catch (IOException e) {
            throw new GeneralSecurityException("Invalid EC point", e);
        }
    }

    private static BigInteger p(ECParameterSpec params) {
        return ((ECFieldFp) params.getCurve().getField()).getP();
    }

    static ECPoint add(ECPoint a, ECPoint b, ECParameterSpec params) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        BigInteger p = p(params);
        BigInteger x1 = a.getAffineX();
        BigInteger y1 = a.getAffineY();
        BigInteger x2 = b.getAffineX();
        BigInteger y2 = b.getAffineY();
        BigInteger lambda;
        if (x1.equals(x2)) {
            if (!y1.equals(y2) || y1.signum() == 0) {
                return null;
            }
            BigInteger num = x1.multiply(x1).multiply(BigInteger.valueOf(3))
                    .add(params.getCurve().getA()).mod(p);
            BigInteger den = y1.shiftLeft(1).mod(p);
            lambda = num.multiply(den.modInverse(p)).mod(p);
        } else {
            BigInteger num = y2.subtract(y1).mod(p);
            BigInteger den = x2.subtract(x1).mod(p);
            lambda = num.multiply(den.modInverse(p)).mod(p);
        }
        BigInteger x3 = lambda.multiply(lambda).subtract(x1).subtract(x2).mod(p);
        BigInteger y3 = lambda.multiply(x1.subtract(x3)).subtract(y1).mod(p);
        return new ECPoint(x3, y3);
    }

    static ECPoint multiply(BigInteger k, ECPoint point,
                            ECParameterSpec params) {
        if (k.signum() == 0 || point == null) {
            return null;
        }
        ECPoint result = null;
        ECPoint addend = point;
        int bits = k.bitLength();
        for (int i = 0; i < bits; i++) {
            if (k.testBit(i)) {
                result = add(result, addend, params);
            }
            addend = add(addend, addend, params);
        }
        return result;
    }

    static byte[] toFixedUnsigned(BigInteger v, int len) {
        byte[] src = v.toByteArray();
        int off = 0;
        while (off < src.length - 1 && src[off] == 0) {
            off++;
        }
        int n = src.length - off;
        byte[] out = new byte[len];
        if (n >= len) {
            System.arraycopy(src, src.length - len, out, 0, len);
        } else {
            System.arraycopy(src, off, out, len - n, n);
        }
        return out;
    }

    static BigInteger randomScalar(BigInteger n, byte[] seed) {
        SecureRandom rnd = new SecureRandom();
        if (seed != null) {
            rnd.setSeed(seed);
        }
        while (true) {
            BigInteger k = new BigInteger(n.bitLength(), rnd);
            if (k.signum() > 0 && k.compareTo(n) < 0) {
                return k;
            }
        }
    }

    static BigInteger digestToInt(byte[] digest, BigInteger n) {
        BigInteger e = new BigInteger(1, digest);
        int nbits = n.bitLength();
        if (e.bitLength() > nbits) {
            e = e.shiftRight(e.bitLength() - nbits);
        }
        return e;
    }


}
