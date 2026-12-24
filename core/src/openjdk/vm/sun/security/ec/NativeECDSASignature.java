/*
 * JNode native replacement for sun.security.ec.ECDSASignature.
 */
package sun.security.ec;

import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;

class NativeECDSASignature {

    private static boolean verifySignedDigest(byte[] signature, byte[] digest,
            byte[] w, byte[] encodedParams) throws GeneralSecurityException {
        ECParameterSpec params = EcMath.getParams(encodedParams);
        BigInteger n = params.getOrder();
        if ((signature.length & 1) != 0 || signature.length == 0) {
            return false;
        }
        int half = signature.length >> 1;
        byte[] rb = new byte[half];
        byte[] sb = new byte[half];
        System.arraycopy(signature, 0, rb, 0, half);
        System.arraycopy(signature, half, sb, 0, half);
        BigInteger r = new BigInteger(1, rb);
        BigInteger s = new BigInteger(1, sb);
        if (r.signum() <= 0 || r.compareTo(n) >= 0 ||
                s.signum() <= 0 || s.compareTo(n) >= 0) {
            return false;
        }
        BigInteger e = EcMath.digestToInt(digest, n);
        BigInteger wv = s.modInverse(n);
        BigInteger u1 = e.multiply(wv).mod(n);
        BigInteger u2 = r.multiply(wv).mod(n);
        ECPoint q = EcMath.decodePoint(w, params);
        ECPoint x = EcMath.multiply(u1, params.getGenerator(), params);
        ECPoint y = EcMath.multiply(u2, q, params);
        ECPoint sum = EcMath.add(x, y, params);
        if (sum == null) {
            return false;
        }
        return sum.getAffineX().mod(n).equals(r);
    }

    private static byte[] signDigest(byte[] digest, byte[] s,
            byte[] encodedParams, byte[] seed) throws GeneralSecurityException {
        ECParameterSpec params = EcMath.getParams(encodedParams);
        BigInteger n = params.getOrder();
        BigInteger d = new BigInteger(1, s);
        BigInteger e = EcMath.digestToInt(digest, n);
        BigInteger r;
        BigInteger sigS;
        while (true) {
            BigInteger k = EcMath.randomScalar(n, seed);
            ECPoint point = EcMath.multiply(k, params.getGenerator(), params);
            if (point == null) continue;
            r = point.getAffineX().mod(n);
            if (r.signum() == 0) continue;
            sigS = k.modInverse(n).multiply(e.add(d.multiply(r))).mod(n);
            if (sigS.signum() != 0) break;
        }
        int len = (n.bitLength() + 7) >> 3;
        byte[] out = new byte[len * 2];
        System.arraycopy(EcMath.toFixedUnsigned(r, len), 0, out, 0, len);
        System.arraycopy(EcMath.toFixedUnsigned(sigS, len), 0, out, len, len);
        return out;
    }
}
