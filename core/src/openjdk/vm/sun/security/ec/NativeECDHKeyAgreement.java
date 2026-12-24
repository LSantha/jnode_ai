/*
 * JNode native replacement for sun.security.ec.ECDHKeyAgreement.
 */
package sun.security.ec;

import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;


class NativeECDHKeyAgreement {

    private static byte[] deriveKey(byte[] s, byte[] w, byte[] encodedParams)
            throws GeneralSecurityException {
        ECParameterSpec params = EcMath.getParams(encodedParams);
        BigInteger d = new BigInteger(1, s);
        ECPoint q = EcMath.decodePoint(w, params);
        ECPoint shared = EcMath.multiply(d, q, params);
        if (shared == null) {
            throw new GeneralSecurityException("ECDH shared point is infinity");
        }
        int fieldSize = params.getCurve().getField().getFieldSize();
        return EcMath.toFixedUnsigned(shared.getAffineX(), (fieldSize + 7) >> 3);
    }
}
